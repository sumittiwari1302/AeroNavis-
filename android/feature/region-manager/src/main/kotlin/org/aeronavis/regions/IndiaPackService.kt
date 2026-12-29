package org.aeronavis.regions

import com.google.gson.JsonParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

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
    val isOneWay: Boolean = false
)

data class RegionGraphData(
    val nodes: Set<String>,
    val edges: List<RegionGraphEdge>
)

data class LoadedRegionPack(
    val viewport: MapLibreRegionViewport,
    val graph: RegionGraphData,
    val isStarterFixture: Boolean
)

/**
 * Manages on-demand pack downloads into app `filesDir` and loads
 * MapLibre viewport metadata + parsed graph data without depending on `:core:maps:router`.
 */
object IndiaPackService {
    private const val OFFLINE_DIR = "offline-regions"
    private const val GRAPH_FILE = "graph.json"
    private const val MBTILES_FILE = "tiles.mbtiles"
    private const val ARCHIVE_FILE = "pack.zip"

    fun regionDir(filesDir: Path, entry: IndiaRegionEntry): Path =
        filesDir.resolve(OFFLINE_DIR).resolve(entry.regionId).resolve(entry.version)

    fun downloadPackToFilesDir(
        entry: IndiaRegionEntry,
        filesDir: Path,
        expectedSha256: String = entry.sha256,
        streamOpener: (String) -> InputStream = { url ->
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                requestMethod = "GET"
            }
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Pack download failed with HTTP ${conn.responseCode} for ${entry.regionId}")
            }
            conn.inputStream
        }
    ): Path {
        val targetDir = regionDir(filesDir, entry)
        Files.createDirectories(targetDir)
        val tempFile = targetDir.resolve("$ARCHIVE_FILE.part")
        val finalFile = targetDir.resolve(ARCHIVE_FILE)

        val digest = MessageDigest.getInstance("SHA-256")
        streamOpener(entry.downloadUrl).use { input ->
            Files.newOutputStream(tempFile).use { output ->
                val buf = ByteArray(8192)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                    output.write(buf, 0, read)
                }
            }
        }

        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
            Files.deleteIfExists(tempFile)
            throw SecurityException("SHA-256 mismatch for ${entry.regionId}: expected $expectedSha256, got $actualSha")
        }

        Files.move(tempFile, finalFile, REPLACE_EXISTING)
        return finalFile
    }

    /**
     * Installs a tiny synthetic starter graph in `filesDir` for offline smoke testing
     * without bundling large `.mbtiles` or routing graph binaries.
     */
    fun installStarterSmokeFixture(entry: IndiaRegionEntry, filesDir: Path): LoadedRegionPack {
        val dir = regionDir(filesDir, entry)
        Files.createDirectories(dir)
        val graphFile = dir.resolve(GRAPH_FILE)
        val starterJson = """
            {
              "region_id": "${entry.regionId}",
              "version": "${entry.version}",
              "starter_fixture": true,
              "nodes": ["start", "mid", "end"],
              "edges": [
                {"from": "start", "to": "mid", "distance_m": 450.0, "one_way": false},
                {"from": "mid", "to": "end", "distance_m": 550.0, "one_way": false}
              ]
            }
        """.trimIndent()
        Files.writeString(graphFile, starterJson)
        return requireNotNull(loadInstalledRegion(entry, filesDir))
    }

    fun loadInstalledRegion(entry: IndiaRegionEntry, filesDir: Path): LoadedRegionPack? {
        val dir = regionDir(filesDir, entry)
        val graphFile = dir.resolve(GRAPH_FILE)
        if (!Files.isRegularFile(graphFile)) return null

        val root = Files.newBufferedReader(graphFile).use { JsonParser.parseReader(it).asJsonObject }
        val nodes = root.getAsJsonArray("nodes").map { it.asString }.toSet()
        val edges = root.getAsJsonArray("edges").map { elem ->
            val e = elem.asJsonObject
            RegionGraphEdge(
                from = e.get("from").asString,
                to = e.get("to").asString,
                distanceM = e.get("distance_m").asDouble,
                isOneWay = e.get("one_way")?.asBoolean ?: false
            )
        }
        val mbtiles = dir.resolve(MBTILES_FILE).takeIf { Files.isRegularFile(it) }
        val isStarter = root.get("starter_fixture")?.asBoolean ?: false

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
            graph = RegionGraphData(nodes = nodes, edges = edges),
            isStarterFixture = isStarter
        )
    }
}
