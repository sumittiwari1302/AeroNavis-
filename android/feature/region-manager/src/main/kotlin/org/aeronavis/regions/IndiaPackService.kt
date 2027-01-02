package org.aeronavis.regions

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.aeronavis.storage.transfer.ArchiveSource
import org.aeronavis.storage.transfer.PackVerifier
import org.aeronavis.storage.transfer.RegionTransfer
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

data class MapLibreRegionViewport(
    val regionId: String,
    val name: String,
    val centerLat: Double,
    val centerLon: Double,
    val bbox: BoundingBox,
    val mbtilesPath: Path?,
    val installedVersion: String
)

data class RegionGraphEdge(
    val from: String,
    val to: String,
    val distanceM: Double,
    val isOneWay: Boolean = false,
    val carAllowed: Boolean = true,
    val instruction: String? = null,
    val reverseInstruction: String? = null,
    val roadClass: String? = null
)

data class Junction(val label: String, val lat: Double, val lon: Double, val listings: List<String> = emptyList())

data class RegionGraphData(
    val nodes: Set<String>,
    val edges: List<RegionGraphEdge>,
    val bannedTurns: Set<Pair<String, String>> = emptySet(),
    val junctions: Map<String, Junction> = emptyMap(),
    val attribution: String = ""
)

data class LoadedRegionPack(
    val viewport: MapLibreRegionViewport,
    val graph: RegionGraphData,
    val isStarterFixture: Boolean
)

/**
 * Manages verified on-demand pack downloads, safe bounded ZIP extraction,
 * atomic version activation, and validated graph loading into app `filesDir`.
 */
object IndiaPackService {
    private const val OFFLINE_DIR = "offline-regions"
    private const val GRAPH_FILE = "graph.json"
    private const val MBTILES_FILE = "tiles.mbtiles"
    private const val ARCHIVE_FILE = "pack.zip"
    private const val ATTRIBUTION_FILE = "ATTRIBUTION.txt"
    private const val MANIFEST_FILE = "manifest.json"
    private const val MAX_JSON_BYTES = 64L * 1024L * 1024L

    private val ALLOWED_ARCHIVE_ENTRIES = setOf(
        GRAPH_FILE,
        MBTILES_FILE,
        ATTRIBUTION_FILE,
        MANIFEST_FILE,
        "manifest.sig"
    )

    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")
    private val SAFE_SEGMENT = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$")

    fun regionDir(filesDir: Path, entry: IndiaRegionEntry): Path {
        require(SAFE_SEGMENT.matches(entry.regionId)) { "Invalid region ID" }
        require(SAFE_SEGMENT.matches(entry.version)) { "Invalid region version" }
        return filesDir.resolve(OFFLINE_DIR).resolve(entry.regionId).resolve(entry.version)
    }

    /**
     * Streams a pack archive over HTTPS into a destination file while enforcing
     * available storage, an upper byte bound, cancellation, progress callbacks,
     * and SHA-256 verification before exposing [destination].
     */
    fun downloadPackToFile(
        entry: IndiaRegionEntry,
        destination: Path,
        expectedSha256: String = entry.sha256,
        maxArchiveBytes: Long = entry.archiveBytes,
        streamOpener: (String) -> InputStream = ::openHttpsStream,
        onProgress: ((bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
        checkAvailableStorage: Boolean = true
    ): Path {
        require(entry.downloadUrl.startsWith("https://")) {
            "Pack download URL must use HTTPS for ${entry.regionId}"
        }
        require(SHA256_HEX.matches(expectedSha256)) {
            "Expected SHA-256 must be a 64-character hex digest for ${entry.regionId}"
        }
        require(maxArchiveBytes > 0) {
            "Maximum archive size must be positive for ${entry.regionId}"
        }

        val parent = destination.parent
        if (parent != null) Files.createDirectories(parent)
        if (checkAvailableStorage) {
            val storageAnchor = parent ?: destination.toAbsolutePath().parent
            if (storageAnchor != null) {
                val usable = Files.getFileStore(storageAnchor).usableSpace
                if (usable < maxArchiveBytes) {
                    throw IOException("Insufficient storage for ${entry.regionId}: need $maxArchiveBytes bytes, have $usable bytes")
                }
            }
        }
        val tempFile = destination.resolveSibling("${destination.fileName}.part-${UUID.randomUUID()}")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalRead = 0L
        try {
            streamOpener(entry.downloadUrl).use { input ->
                Files.newOutputStream(tempFile).use { output ->
                    val buf = ByteArray(8192)
                    while (true) {
                        if (isCancelled()) {
                            throw java.util.concurrent.CancellationException("Download cancelled for ${entry.regionId}")
                        }
                        val read = input.read(buf)
                        if (read < 0) break
                        if (read == 0) continue
                        totalRead += read
                        if (totalRead > maxArchiveBytes) {
                            throw SecurityException("Pack archive exceeded maximum allowed size ($maxArchiveBytes bytes) for ${entry.regionId}")
                        }
                        digest.update(buf, 0, read)
                        output.write(buf, 0, read)
                        onProgress?.invoke(totalRead, maxArchiveBytes)
                    }
                }
            }
            if (totalRead == 0L) {
                throw IllegalStateException("Downloaded pack archive was empty for ${entry.regionId}")
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
                throw SecurityException("SHA-256 mismatch for ${entry.regionId}: expected $expectedSha256, got $actualSha")
            }
            moveReplacing(tempFile, destination)
            return destination
        } catch (err: Throwable) {
            Files.deleteIfExists(tempFile)
            throw err
        }
    }

    /**
     * Downloads a pack archive to `offline-regions/<regionId>/<version>/pack.zip`
     * with HTTPS, size-bound, and SHA-256 checks. Prefer [downloadAndInstallRegion]
     * so archives are extracted and atomically activated without disturbing any active version.
     */
    fun downloadPackToFilesDir(
        entry: IndiaRegionEntry,
        filesDir: Path,
        expectedSha256: String = entry.sha256,
        maxArchiveBytes: Long = entry.archiveBytes,
        streamOpener: (String) -> InputStream = ::openHttpsStream
    ): Path {
        val targetDir = regionDir(filesDir, entry)
        Files.createDirectories(targetDir)
        return downloadPackToFile(
            entry = entry,
            destination = targetDir.resolve(ARCHIVE_FILE),
            expectedSha256 = expectedSha256,
            maxArchiveBytes = maxArchiveBytes,
            streamOpener = streamOpener
        )
    }

    /**
     * Downloads, SHA-256 verifies, safely extracts, validates, and atomically activates
     * a region archive without modifying any previously installed version on failure.
     */
    fun downloadAndInstallRegion(
        entry: IndiaRegionEntry,
        filesDir: Path,
        expectedSha256: String = entry.sha256,
        maxArchiveBytes: Long = entry.archiveBytes,
        maxExpandedBytes: Long = entry.expandedBytes,
        verifier: RegionTransfer.SignatureVerifier? = null,
        streamOpener: (String) -> InputStream = ::openHttpsStream,
        onProgress: ((bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
        isCancelled: () -> Boolean = { false }
    ): LoadedRegionPack {
        val targetDir = regionDir(filesDir, entry)
        val regionParent = targetDir.parent
        Files.createDirectories(regionParent)
        val usable = Files.getFileStore(regionParent).usableSpace
        if (usable < maxArchiveBytes + maxExpandedBytes) {
            throw IOException("Insufficient storage to install ${entry.regionId}")
        }
        val tempArchive = regionParent.resolve(".download-${UUID.randomUUID()}.zip")
        try {
            downloadPackToFile(
                entry = entry,
                destination = tempArchive,
                expectedSha256 = expectedSha256,
                maxArchiveBytes = maxArchiveBytes,
                streamOpener = streamOpener,
                onProgress = onProgress,
                isCancelled = isCancelled,
                checkAvailableStorage = false
            )
            return extractAndActivateArchive(
                entry = entry,
                archivePath = tempArchive,
                filesDir = filesDir,
                allowStarterFixture = false,
                maxExpandedBytes = maxExpandedBytes,
                verifier = verifier
            )
        } finally {
            Files.deleteIfExists(tempArchive)
        }
    }

    /**
     * Safely extracts an allowlisted region ZIP into a sibling staging directory,
     * validates `graph.json` (and rejects synthetic starter fixtures by default),
     * then atomically replaces the active region version directory while rolling back
     * if activation fails.
     */
    @Synchronized
    fun extractAndActivateArchive(
        entry: IndiaRegionEntry,
        archivePath: Path,
        filesDir: Path,
        allowStarterFixture: Boolean = false,
        maxExpandedBytes: Long = entry.expandedBytes,
        verifier: RegionTransfer.SignatureVerifier? = null
    ): LoadedRegionPack {
        require(Files.isRegularFile(archivePath, NOFOLLOW_LINKS)) {
            "Archive file does not exist or is not a regular file"
        }
        require(maxExpandedBytes > 0) {
            "Maximum expanded size must be positive for ${entry.regionId}"
        }

        val targetDir = regionDir(filesDir, entry)
        val regionParent = targetDir.parent
        Files.createDirectories(regionParent)
        val stagingDir = regionParent.resolve(".staging-${UUID.randomUUID()}")
        val backupDir = recover(targetDir)
        try {
            extractArchiveBounded(archivePath, stagingDir, maxExpandedBytes)
            val validated = parseAndValidateRegionPack(entry, stagingDir, allowStarterFixture, verifier)
            return activate(stagingDir, targetDir, backupDir, validated)
        } finally {
            deleteRecursively(stagingDir)
        }
    }

    @Synchronized
    fun installSigned(entry: IndiaRegionEntry, filesDir: Path, verifier: RegionTransfer.SignatureVerifier,
                      opener: ((String) -> InputStream)?, cancelled: () -> Boolean): LoadedRegionPack {
        val request = RegionTransfer.Request(entry.regionId, entry.version, entry.archiveBytes, entry.expandedBytes, 0)
        val source = if (opener != null) ArchiveSource.local { opener(entry.downloadUrl) }
            else ArchiveSource.https(URI(entry.downloadUrl).toURL())
        val target = regionDir(filesDir, entry)
        Files.createDirectories(target.parent)
        val backup = recover(target)
        val transfer = RegionTransfer(filesDir.resolve("india-staging"), verifier)
        val staged = transfer.stageIndia(request, source, cancelled, entry.sha256)
        val directory = staged.directory()
        try {
            require(staged.releaseSequence() == entry.sequence)
            val pack = parseAndValidateRegionPack(entry, directory, false, verifier)
            check(!cancelled())
            return activate(directory, target, backup, pack)
        } finally {
            deleteRecursively(directory)
        }
    }

    private fun activate(stagingDir: Path, targetDir: Path, backupDir: Path,
                         validated: LoadedRegionPack): LoadedRegionPack {
        val previous = Files.exists(targetDir, NOFOLLOW_LINKS)
        if (previous) Files.move(targetDir, backupDir, ATOMIC_MOVE)
        try {
            Files.move(stagingDir, targetDir, ATOMIC_MOVE)
        } catch (err: IOException) {
            if (previous) Files.move(backupDir, targetDir, ATOMIC_MOVE)
            throw err
        }
        if (previous) deleteRecursively(backupDir)
        return validated.copy(viewport = validated.viewport.copy(
            mbtilesPath = validated.viewport.mbtilesPath?.let { targetDir.resolve(MBTILES_FILE) }
        ))
    }

    // A process may die between either rename and cleanup. With a single app process,
    // the service monitor serializes reopen and activation for this private directory.
    private fun recover(target: Path): Path {
        val backup = target.resolveSibling(".backup-" + target.fileName)
        if (Files.exists(backup, NOFOLLOW_LINKS)) {
            check(Files.isDirectory(backup, NOFOLLOW_LINKS)) { "Invalid backup" }
            if (!Files.exists(target, NOFOLLOW_LINKS)) {
                Files.move(backup, target, ATOMIC_MOVE)
            } else {
                deleteRecursively(backup)
                check(!Files.exists(backup, NOFOLLOW_LINKS)) { "Cannot retire previous region" }
            }
        }
        return backup
    }

    /**
     * Loads and validates an already-installed region pack from `filesDir`.
     * Returns `null` if no `graph.json` is installed. Rejects malformed graphs and,
     * by default, rejects synthetic `starter_fixture` packs.
     */
    @Synchronized
    fun loadInstalledRegion(
        entry: IndiaRegionEntry,
        filesDir: Path,
        allowStarterFixture: Boolean = false,
        verifier: RegionTransfer.SignatureVerifier? = null
    ): LoadedRegionPack? {
        val dir = regionDir(filesDir, entry)
        recover(dir)
        val graphFile = dir.resolve(GRAPH_FILE)
        if (!Files.isRegularFile(graphFile, NOFOLLOW_LINKS)) return null
        return parseAndValidateRegionPack(entry, dir, allowStarterFixture, verifier)
    }

    private fun extractArchiveBounded(archivePath: Path, stagingDir: Path, maxExpandedBytes: Long) {
        Files.createDirectories(stagingDir)
        val normalizedRoot = stagingDir.toAbsolutePath().normalize()
        val seenEntries = HashSet<String>()
        var expandedBytes = 0L

        ZipFile(archivePath.toFile()).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val zipEntry = entries.nextElement()
                val rawName = zipEntry.name
                if (zipEntry.isDirectory) {
                    throw SecurityException("Unexpected directory entry in region pack: $rawName")
                }
                if (rawName.contains('\\') || rawName.startsWith("/") || rawName.contains("..")) {
                    throw SecurityException("Unsafe archive entry path: $rawName")
                }
                if (!seenEntries.add(rawName)) {
                    throw SecurityException("Duplicate archive entry: $rawName")
                }
                if (rawName !in ALLOWED_ARCHIVE_ENTRIES) {
                    throw SecurityException("Unexpected file in region pack: $rawName")
                }
                val destination = normalizedRoot.resolve(rawName).normalize()
                if (destination.parent != normalizedRoot) {
                    throw SecurityException("Archive entry escapes staging directory: $rawName")
                }
                zip.getInputStream(zipEntry).use { input ->
                    Files.newOutputStream(destination).use { output ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            if (read == 0) continue
                            expandedBytes += read
                            if (expandedBytes > maxExpandedBytes) {
                                throw SecurityException("Extracted pack exceeded maximum allowed size ($maxExpandedBytes bytes)")
                            }
                            output.write(buf, 0, read)
                        }
                    }
                }
            }
        }

        if (GRAPH_FILE !in seenEntries) {
            throw IllegalArgumentException("Region pack archive is missing required $GRAPH_FILE")
        }
    }

    private fun parseAndValidateRegionPack(
        entry: IndiaRegionEntry,
        dir: Path,
        allowStarterFixture: Boolean,
        verifier: RegionTransfer.SignatureVerifier?
    ): LoadedRegionPack {
        require(Files.isDirectory(dir, NOFOLLOW_LINKS))
        if (verifier != null) {
            val request = RegionTransfer.Request(entry.regionId, entry.version, entry.archiveBytes, entry.expandedBytes, 0)
            PackVerifier.verifyIndiaDirectory(dir, request, verifier, entry.sequence)
            require(Files.size(dir.resolve(ATTRIBUTION_FILE)) in 1..262144)
            require(entry.bbox.isValid())
        } else if (Files.exists(dir.resolve(MANIFEST_FILE)) || Files.exists(dir.resolve("manifest.sig"))) {
            throw SecurityException("Signed pack requires a trusted publisher")
        }
        val graphFile = dir.resolve(GRAPH_FILE)
        require(Files.isRegularFile(graphFile, NOFOLLOW_LINKS)) {
            "Missing $GRAPH_FILE for ${entry.regionId}"
        }
        val graphSize = Files.size(graphFile)
        require(graphSize in 1..MAX_JSON_BYTES) {
            "Invalid $GRAPH_FILE size ($graphSize bytes) for ${entry.regionId}"
        }

        val root = Files.newBufferedReader(graphFile, Charsets.UTF_8).use { reader ->
            val parsed = JsonParser.parseReader(reader)
            require(parsed != null && parsed.isJsonObject) { "Invalid $GRAPH_FILE root object" }
            parsed.asJsonObject
        }

        val isStarter = root.optionalBoolean("starter_fixture") ?: false
        if (isStarter && !allowStarterFixture) {
            throw SecurityException("Synthetic starter fixture is not allowed in production for ${entry.regionId}")
        }

        val declaredRegion = root.optionalString("region_id")
        if (declaredRegion != entry.regionId) {
            throw IllegalArgumentException("Pack region_id '$declaredRegion' does not match '${entry.regionId}'")
        }
        val declaredVersion = root.optionalString("version")
        if (declaredVersion != entry.version) {
            throw IllegalArgumentException("Pack version '$declaredVersion' does not match '${entry.version}'")
        }

        val nodesArray = root.requireArray("nodes")
        val nodes = LinkedHashSet<String>(nodesArray.size())
        for (elem in nodesArray) {
            val nodeId = elem.requireNonBlankString("node")
            require(nodes.add(nodeId) && "->" !in nodeId) { "Invalid or duplicate node" }
        }
        require(nodes.isNotEmpty()) { "Region graph has no nodes for ${entry.regionId}" }

        val signed = verifier != null
        fun String.displayText() = trim().also { text ->
            require(text.length in 1..180 && text.none { it.isISOControl() })
        }
        val junctions = if (!signed) emptyMap() else {
            val locations = root.getAsJsonObject("junctions")
            require(locations.keySet() == nodes)
            nodes.associateWith { id ->
                val point = locations[id].asJsonObject
                fun coordinate(key: String): Double {
                    val value = point[key].asJsonPrimitive
                    require(value.isNumber)
                    return value.asDouble
                }
                val lat = coordinate("lat")
                val lon = coordinate("lon")
                require(lat in entry.bbox.minLat..entry.bbox.maxLat && lon in entry.bbox.minLon..entry.bbox.maxLon)
                val listings = point.get("listings")?.asJsonArray?.also { require(it.size() <= 64) }
                    ?.map { it.requireNonBlankString("listing").displayText() }.orEmpty()
                Junction(point["label"].requireNonBlankString("label").displayText(), lat, lon, listings)
            }
        }
        val edgesArray = root.requireArray("edges")
        val edges = ArrayList<RegionGraphEdge>(edgesArray.size())
        for (elem in edgesArray) {
            require(elem.isJsonObject) { "Each edge must be a JSON object" }
            val obj = elem.asJsonObject
            val from = obj.get("from").requireNonBlankString("edge.from")
            val to = obj.get("to").requireNonBlankString("edge.to")
            require(from in nodes && to in nodes) {
                "Edge references unknown node ($from -> $to) in ${entry.regionId}"
            }
            val distanceElem = obj.get("distance_m")
            require(distanceElem != null && distanceElem.isJsonPrimitive && distanceElem.asJsonPrimitive.isNumber) {
                "Edge distance_m must be numeric in ${entry.regionId}"
            }
            val distanceM = distanceElem.asDouble
            require(distanceM.isFinite() && distanceM >= 0.0) {
                "Edge distance_m must be finite and non-negative in ${entry.regionId}"
            }
            val isOneWay = obj.optionalBoolean("one_way") ?: false
            val carAllowed = obj.optionalBoolean("car_allowed") ?: true
            if (signed) {
                require(obj.optionalBoolean("one_way") != null && obj.optionalBoolean("car_allowed") != null && from != to && distanceM > 0)
            }
            fun cue(key: String) = obj[key].requireNonBlankString(key).displayText()
            edges.add(
                RegionGraphEdge(
                    from = from,
                    to = to,
                    distanceM = distanceM,
                    isOneWay = isOneWay,
                    carAllowed = carAllowed,
                    instruction = if (signed && carAllowed) cue("instruction") else null,
                    reverseInstruction = if (signed && carAllowed && !isOneWay) cue("reverse_instruction") else null,
                    roadClass = if (signed && obj.has("road_class")) cue("road_class") else null
                )
            )
        }
        require(edges.isNotEmpty() && (!signed || edges.any { it.carAllowed })) { "Region graph has no edges for ${entry.regionId}" }

        val bannedTurns = LinkedHashSet<Pair<String, String>>()
        val turnsElem = root.get("forbidden_turns")
        if (turnsElem != null && !turnsElem.isJsonNull) {
            require(turnsElem.isJsonArray) { "forbidden_turns must be an array in ${entry.regionId}" }
            for (turn in turnsElem.asJsonArray) {
                require(turn.isJsonArray && turn.asJsonArray.size() == 3) {
                    "Each forbidden_turns entry must be a 3-node array in ${entry.regionId}"
                }
                val triple = turn.asJsonArray
                val prev = triple[0].requireNonBlankString("forbidden_turns[0]")
                val via = triple[1].requireNonBlankString("forbidden_turns[1]")
                val next = triple[2].requireNonBlankString("forbidden_turns[2]")
                require(prev in nodes && via in nodes && next in nodes) {
                    "forbidden_turns references unknown node in ${entry.regionId}"
                }
                bannedTurns.add("$prev->$via" to "$via->$next")
            }
        }

        val mbtilesCandidate = dir.resolve(MBTILES_FILE)
        val mbtiles = if (Files.isRegularFile(mbtilesCandidate, NOFOLLOW_LINKS)) {
            require(Files.size(mbtilesCandidate) > 0L) {
                "Installed $MBTILES_FILE is empty for ${entry.regionId}"
            }
            if (verifier != null) {
                val header = ByteArray(16)
                java.io.DataInputStream(Files.newInputStream(mbtilesCandidate)).use { it.readFully(header) }
                require(header.contentEquals("SQLite format 3\u0000".toByteArray())) { "Invalid SQLite header" }
                validateTiles(mbtilesCandidate)
            }
            mbtilesCandidate
        } else {
            null
        }

        val viewport = MapLibreRegionViewport(
            regionId = entry.regionId,
            name = entry.name,
            centerLat = entry.bbox.centerLat,
            centerLon = entry.bbox.centerLon,
            bbox = entry.bbox,
            mbtilesPath = mbtiles,
            installedVersion = entry.version
        )
        return LoadedRegionPack(
            viewport = viewport,
            graph = RegionGraphData(nodes = nodes, edges = edges, bannedTurns = bannedTurns,
                junctions = junctions, attribution = if (signed) dir.resolve("ATTRIBUTION.txt").toFile().readText().trim().also {
                    require(it.isNotBlank())
                } else ""),
            isStarterFixture = isStarter
        )
    }

    // Open only after authenticating all assets. This establishes structural
    // usability, not geographic coverage or successful MapLibre rendering.
    internal fun validateTiles(path: Path) {
        val readOnly = 0x00000001 // SQLITE_OPEN_READONLY
        BundledSQLiteDriver().open(path.toString(), readOnly).use { db ->
            db.prepare("PRAGMA quick_check(1)").use { stmt ->
                require(stmt.step() && stmt.getText(0) == "ok") { "Damaged tile database" }
            }
            db.prepare("SELECT value FROM metadata WHERE name = 'format'").use { stmt ->
                require(stmt.step() && stmt.getText(0) == "pbf" && !stmt.step()) { "Expected vector tiles" }
            }
            db.prepare("""
                SELECT 1 FROM tiles GROUP BY zoom_level, tile_column, tile_row
                HAVING count(*) > 1 LIMIT 1
            """.trimIndent()).use { stmt ->
                require(!stmt.step()) { "Duplicate tile coordinate" }
            }
            db.prepare("""
                SELECT zoom_level, tile_column, tile_row,
                    CASE WHEN typeof(tile_data) = 'blob' AND length(tile_data) BETWEEN 1 AND 4194304
                         AND typeof(zoom_level) = 'integer' AND typeof(tile_column) = 'integer'
                         AND typeof(tile_row) = 'integer' THEN tile_data END
                FROM tiles
            """.trimIndent()).use { stmt ->
                require(stmt.step()) { "No vector tile data" }
                do {
                    require(!stmt.isNull(3)) { "Invalid tile type or size" }
                    val z = stmt.getLong(0)
                    require(z in 0L..30L)
                    val side = 1L shl z.toInt()
                    require(stmt.getLong(1) in 0 until side && stmt.getLong(2) in 0 until side)
                    validateVectorTile(stmt.getBlob(3))
                } while (stmt.step())
            }
        }
    }

    private fun openHttpsStream(url: String): InputStream {
        require(url.startsWith("https://")) { "Only HTTPS pack downloads are allowed" }
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "GET"
            instanceFollowRedirects = false
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            throw IllegalStateException("Pack download failed with HTTP $code")
        }
        return conn.inputStream
    }

    private fun moveReplacing(source: Path, target: Path) {
        try {
            Files.move(source, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, REPLACE_EXISTING)
        }
    }

    private fun deleteRecursively(path: Path) {
        if (!Files.exists(path, NOFOLLOW_LINKS)) return
        try {
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                Files.newDirectoryStream(path).use { children ->
                    for (child in children) deleteRecursively(child)
                }
            }
            Files.deleteIfExists(path)
        } catch (_: IOException) {
            // Best-effort cleanup of staging/backup artifacts.
        }
    }

    private fun JsonObject.optionalString(key: String): String? {
        val elem = get(key) ?: return null
        if (elem.isJsonNull) return null
        require(elem.isJsonPrimitive && elem.asJsonPrimitive.isString) { "$key must be a string" }
        return elem.asString
    }

    private fun JsonObject.optionalBoolean(key: String): Boolean? {
        val elem = get(key) ?: return null
        if (elem.isJsonNull) return null
        require(elem.isJsonPrimitive && elem.asJsonPrimitive.isBoolean) { "$key must be a boolean" }
        return elem.asBoolean
    }

    private fun JsonObject.requireArray(key: String): JsonArray {
        val elem = get(key)
        require(elem != null && elem.isJsonArray) { "$key must be a JSON array" }
        return elem.asJsonArray
    }

    private fun JsonElement?.requireNonBlankString(label: String): String {
        require(this != null && isJsonPrimitive && asJsonPrimitive.isString) { "$label must be a string" }
        val value = asString
        require(value.isNotBlank()) { "$label must not be blank" }
        return value
    }
}
