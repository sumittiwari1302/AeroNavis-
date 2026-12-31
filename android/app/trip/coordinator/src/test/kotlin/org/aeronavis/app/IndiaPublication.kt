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
        require(args.size == 3 || args.size == 5)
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
            verify(entry, archive, publisher, args.drop(3))
            println("Verified " + entry.regionId + " " + entry.version)
        }
    }

    suspend fun verify(entry: IndiaRegionEntry, archive: Path, verifier: RegionTransfer.SignatureVerifier,
                       endpoints: List<String> = emptyList()) {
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
            if (endpoints.isNotEmpty()) {
                val (start, end) = endpoints
                val route = checkNotNull(region.preview(start, end)) { "No route between requested junctions" }.route
                check(route.geometryNodes.first() == start && route.geometryNodes.last() == end)
                check(route.totalDistanceM.isFinite() && route.totalDistanceM > 0)
                val eta = checkNotNull(region.estimatedMinutes(route))
                val listings = region.places.values.flatMap { it.listings }
                if (listings.isNotEmpty()) check(region.lookup(listings.first()).isNotEmpty())
                val point = region.places.getValue(start)
                val tile = requireNotNull(region.viewport.mbtilesPath)
                val side = 1 shl 16
                val x = ((point.lon + 180) / 360 * side).toInt()
                val y = ((1 - kotlin.math.asinh(kotlin.math.tan(Math.toRadians(point.lat))) / Math.PI) / 2 * side).toInt()
                org.aeronavis.regions.OfflineTiles(tile).use { reader ->
                    check(requireNotNull(reader.read(16, x, y)).isNotEmpty())
                }
                println("Searchable listings ${listings.size} · estimated minutes $eta")
                println("Lab route ${region.places.getValue(start).label} to ${region.places.getValue(end).label}" +
                    " · ${route.maneuvers.size} edges · ${route.totalDistanceM} m")
            }
        } finally {
            check(scratch.toFile().deleteRecursively()) { "Could not clear temporary publication directory" }
        }
    }
}
