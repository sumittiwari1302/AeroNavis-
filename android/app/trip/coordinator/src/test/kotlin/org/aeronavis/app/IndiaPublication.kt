package org.aeronavis.app

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.aeronavis.regions.AllIndiaCatalog
import org.aeronavis.regions.IndiaRegionEntry
import org.aeronavis.storage.transfer.RegionTransfer

/** Exercise the APK catalog with actual signed distribution files, outside the install tree. */
internal object IndiaPublication {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val (apk, publicKey, directory) = args
        val catalog = ZipFile(apk).use { zip ->
            AllIndiaCatalog.load { name -> zip.getEntry(name)?.let(zip::getInputStream) }
        }
        val root = Path.of(directory)
        require(root.isAbsolute && Files.isDirectory(root))
        check(catalog.isNotEmpty() && catalog.distinctBy { it.regionId }.size == catalog.size)
        val publisher = IndiaPublisher(publicKey)
        for (entry in catalog) {
            require(entry.regionId.matches(Regex("[A-Za-z0-9_-]{1,100}")))
            require(entry.version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")))
            val archive = root.resolve(entry.regionId).resolve(entry.version).resolve("pack.zip")
            check(Files.isRegularFile(archive, NOFOLLOW_LINKS)) { "Missing archive $archive" }
            verify(entry, archive, publisher)
            println("Verified " + entry.regionId + " " + entry.version)
        }
    }

    suspend fun verify(entry: IndiaRegionEntry, archive: Path, verifier: RegionTransfer.SignatureVerifier) {
        check(Files.size(archive) == entry.archiveBytes) { "Catalog size mismatch for " + entry.regionId }
        val scratch = Files.createTempDirectory("india-publication-")
        try {
            val installer = IndiaRegionController(verifier = verifier)
            val imported = installer.importRegion(entry, scratch) { Files.newInputStream(archive) }
            check(imported is RegionSelectionState.Ready) { "Import failed for " + entry.regionId }
            val reopened = IndiaRegionController(verifier = verifier).selectRegion(entry, scratch)
            check(reopened is RegionSelectionState.Ready) { "Reopen failed for " + entry.regionId }
            val region = reopened.region
            val (from, to) = requireNotNull(region.diagram).roads.first()
            check(region.preview(from, to) != null) { "No legal smoke route in " + entry.regionId }
        } finally {
            check(scratch.toFile().deleteRecursively()) { "Could not clear temporary publication directory" }
        }
    }
}
