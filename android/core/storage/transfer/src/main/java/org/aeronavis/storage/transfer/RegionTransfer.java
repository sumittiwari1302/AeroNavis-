package org.aeronavis.storage.transfer;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;

/** Blocking worker. Call on a background executor with an app-private, dedicated root. */
public final class RegionTransfer {
    public record Request(String region, String version, long archiveBytes, long expansionLimit,
                          long installedSequence) {
        public Request {
            if (!region.matches("[A-Za-z0-9_-]{1,100}") || !version.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
                    || archiveBytes <= 0 || expansionLimit <= 0 || installedSequence < 0
                    || expansionLimit > Long.MAX_VALUE - PackVerifier.OVERHEAD - archiveBytes)
                throw new IllegalArgumentException("Invalid transfer request");
        }
    }

    public enum Code { CANCELLED, BUSY, SPACE, STORAGE, INTERRUPTED, RESPONSE, ARCHIVE,
                       SIGNATURE, INCOMPATIBLE, RELEASE, SIZE, DIGEST }
    public static final class Failure extends Exception {
        public final Code code;
        public Failure(Code code) { super(code.name()); this.code = code; }
    }
    public record Progress(long received, long expected) {}
    public record Staged(Path directory, long releaseSequence) {}

    @FunctionalInterface
    public interface SignatureVerifier {
        boolean verify(String keyId, byte[] manifest, String signature);
    }

    private final Path root;
    private final SignatureVerifier verifier;
    private final LongSupplier available;

    public RegionTransfer(Path root, SignatureVerifier verifier) {
        this(root, verifier, () -> root.toFile().getUsableSpace());
    }

    RegionTransfer(Path root, SignatureVerifier verifier, LongSupplier available) {
        this.root = root;
        this.verifier = verifier;
        this.available = available;
    }

    public Staged stage(Request request, ArchiveSource source, BooleanSupplier cancelled,
                        Consumer<Progress> progress) throws Failure {
        return stage(request, source, cancelled, progress, null);
    }

    public Staged stageIndia(Request request, ArchiveSource source, BooleanSupplier cancelled,
                             String archiveDigest) throws Failure {
        if (archiveDigest == null || !archiveDigest.matches("[0-9a-f]{64}")) throw new Failure(Code.DIGEST);
        return stage(request, source, cancelled, ignored -> {}, archiveDigest);
    }

    private Staged stage(Request request, ArchiveSource source, BooleanSupplier cancelled,
                         Consumer<Progress> progress, String archiveDigest) throws Failure {
        Path work = root.resolve(request.region()).resolve(request.version());
        try {
            Files.createDirectories(root);
            Path region = work.getParent();
            for (Path path : new Path[]{region, work}) {
                if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                    try { Files.createDirectory(path); }
                    catch (FileAlreadyExistsException concurrent) { /* Check below. */ }
                }
                if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw new Failure(Code.STORAGE);
            }
            for (String name : new String[]{"lock", "archive.part", "checkpoint", "checkpoint.tmp", "verified"}) {
                if (Files.isSymbolicLink(work.resolve(name))) throw new Failure(Code.STORAGE);
            }
            try (FileChannel channel = FileChannel.open(work.resolve("lock"), CREATE, WRITE);
                 FileLock lock = channel.tryLock()) {
                if (lock == null) throw new Failure(Code.BUSY);
                return run(work, request, source, cancelled, progress, archiveDigest);
            }
        } catch (OverlappingFileLockException busy) {
            throw new Failure(Code.BUSY);
        } catch (IOException storage) {
            throw new Failure(Code.STORAGE);
        }
    }

    private Staged run(Path work, Request req, ArchiveSource source, BooleanSupplier cancelled,
                       Consumer<Progress> progress, String archiveDigest) throws IOException, Failure {
        Path part = work.resolve("archive.part");
        Path checkpoint = work.resolve("checkpoint");
        Path unpack = work.resolve("unpack");
        Path staged = work.resolve("verified");
        // India installs are serialized through activation. A leftover stage is uncommitted.
        if (archiveDigest != null) removeTree(staged);
        else if (Files.exists(staged)) throw new Failure(Code.BUSY);
        removeTree(unpack);
        Files.deleteIfExists(work.resolve("checkpoint.tmp"));
        try {
            check(cancelled);
            long offset = 0;
            String validator = "";
            if (Files.exists(part) && Files.exists(checkpoint)) {
                try (DataInputStream in = new DataInputStream(Files.newInputStream(checkpoint))) {
                    if (in.readLong() == req.archiveBytes()) {
                        long saved = in.readLong();
                        validator = in.readUTF();
                        if (saved > 0 && saved < req.archiveBytes() && !validator.isEmpty())
                            offset = Math.min(saved, Files.size(part));
                    }
                } catch (EOFException | UTFDataFormatException ignored) {
                    // A torn record cannot authorize a range request.
                }
            }
            try (RandomAccessFile out = new RandomAccessFile(part.toFile(), "rw")) {
                out.setLength(offset);
                space(req, offset);
                try (ArchiveSource.Response response = source.open(offset, validator, req.archiveBytes())) {
                    if (response.offset() != offset && response.offset() != 0
                            || response.offset() > 0 && !validator.equals(response.validator()))
                        throw new Failure(Code.RESPONSE);
                    offset = response.offset();
                    out.setLength(offset);
                    out.seek(offset);
                    space(req, offset);
                    copy(response, out, checkpoint, req.archiveBytes(), cancelled, progress);
                }
            }
            check(cancelled);
            if (archiveDigest != null) {
                var digest = ArchiveSource.sha256();
                try (InputStream in = Files.newInputStream(part)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = in.read(buffer)) != -1;) {
                        check(cancelled);
                        digest.update(buffer, 0, n);
                    }
                }
                StringBuilder hex = new StringBuilder();
                for (byte b : digest.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
                if (!archiveDigest.contentEquals(hex)) throw new Failure(Code.DIGEST);
            }
            Files.createDirectory(unpack);
            long sequence = PackVerifier.extract(part, unpack, req, verifier, cancelled, archiveDigest != null);
            check(cancelled);
            Files.deleteIfExists(checkpoint);
            Files.delete(part);
            Files.move(unpack, staged, ATOMIC_MOVE);
            return new Staged(staged, sequence);
        } catch (Failure failure) {
            if (failure.code != Code.INTERRUPTED && failure.code != Code.SPACE) {
                Files.deleteIfExists(checkpoint);
                Files.deleteIfExists(part);
            }
            throw failure;
        } finally {
            removeTree(unpack);
        }
    }

    private void space(Request req, long offset) throws Failure {
        // Usable space already excludes the installed pack and the existing prefix.
        if (available.getAsLong() < req.archiveBytes() - offset + req.expansionLimit() + PackVerifier.OVERHEAD)
            throw new Failure(Code.SPACE);
    }

    private static void copy(ArchiveSource.Response response, RandomAccessFile out, Path checkpoint,
                             long total, BooleanSupplier cancelled, Consumer<Progress> progress)
            throws IOException, Failure {
        long received = response.offset();
        long saved = received;
        byte[] buffer = new byte[65536];
        save(out, checkpoint, total, received, response.validator());
        progress.accept(new Progress(received, total));
        while (true) {
            check(cancelled);
            int count;
            try {
                count = response.stream().read(buffer);
            } catch (IOException interrupted) {
                save(out, checkpoint, total, received, response.validator());
                throw new Failure(Code.INTERRUPTED);
            }
            if (count == -1) break;
            if (count > total - received) throw new Failure(Code.SIZE);
            out.write(buffer, 0, count);
            received += count;
            if (received - saved >= 1024 * 1024) {
                save(out, checkpoint, total, received, response.validator());
                saved = received;
                progress.accept(new Progress(received, total));
            }
        }
        save(out, checkpoint, total, received, response.validator());
        progress.accept(new Progress(received, total));
        if (received != total) throw new Failure(Code.INTERRUPTED);
    }

    private static void save(RandomAccessFile out, Path checkpoint, long total, long received,
                             String validator) throws IOException {
        out.getFD().sync();
        Path tmp = checkpoint.resolveSibling("checkpoint.tmp");
        try (FileOutputStream file = new FileOutputStream(tmp.toFile());
             DataOutputStream data = new DataOutputStream(file)) {
            data.writeLong(total);
            data.writeLong(received);
            data.writeUTF(validator);
            file.getFD().sync();
        }
        Files.move(tmp, checkpoint, ATOMIC_MOVE, REPLACE_EXISTING);
    }

    static void check(BooleanSupplier cancelled) throws Failure {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new Failure(Code.CANCELLED);
    }

    private static void removeTree(Path path) throws IOException {
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) removeTree(child);
            }
        }
        Files.deleteIfExists(path);
    }
}
