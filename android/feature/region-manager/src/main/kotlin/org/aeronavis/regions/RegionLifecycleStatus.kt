package org.aeronavis.regions

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path

enum class RegionPackStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    INSTALLED,
    UPDATE_AVAILABLE,
    CORRUPTED,
    INCOMPATIBLE
}

data class RegionStorageSnapshot(
    val status: RegionPackStatus,
    val installedVersion: String?,
    val installedBytes: Long,
    val detail: String
)

/**
 * Classifies on-disk regional pack state (`NOT_DOWNLOADED`, `DOWNLOADING`, `INSTALLED`,
 * `UPDATE_AVAILABLE`, `CORRUPTED`, `INCOMPATIBLE`), computes storage usage, and safely deletes packs.
 */
object RegionLifecycleManager {
    private const val OFFLINE_DIR = "offline-regions"

    fun inspectStatus(
        filesDir: Path,
        entry: IndiaRegionEntry,
        isDownloading: Boolean = false,
        supportedSchemaVersion: String = "1.0.0"
    ): RegionStorageSnapshot {
        if (isDownloading) {
            return RegionStorageSnapshot(
                status = RegionPackStatus.DOWNLOADING,
                installedVersion = null,
                installedBytes = directorySizeBytes(filesDir.resolve(OFFLINE_DIR).resolve(entry.regionId)),
                detail = "Downloading ${entry.name} (${entry.version})"
            )
        }

        val regionRoot = filesDir.resolve(OFFLINE_DIR).resolve(entry.regionId)
        if (!Files.isDirectory(regionRoot)) {
            return RegionStorageSnapshot(
                status = RegionPackStatus.NOT_DOWNLOADED,
                installedVersion = null,
                installedBytes = 0L,
                detail = "Not downloaded"
            )
        }

        val targetDir = IndiaPackService.regionDir(filesDir, entry)
        val installedVersions = Files.list(regionRoot).use { stream ->
            stream.filter { Files.isDirectory(it) }.map { it.fileName.toString() }.sorted().toList()
        }

        if (installedVersions.isEmpty()) {
            return RegionStorageSnapshot(
                status = RegionPackStatus.NOT_DOWNLOADED,
                installedVersion = null,
                installedBytes = directorySizeBytes(regionRoot),
                detail = "Not downloaded"
            )
        }

        val activeVersionDir = if (Files.isDirectory(targetDir)) targetDir else regionRoot.resolve(installedVersions.last())
        val activeVersion = activeVersionDir.fileName.toString()
        val totalBytes = directorySizeBytes(regionRoot)

        val manifestFile = activeVersionDir.resolve("manifest.json")
        if (Files.isRegularFile(manifestFile)) {
            val schemaVer = runCatching {
                Files.newBufferedReader(manifestFile).use {
                    JsonParser.parseReader(it).asJsonObject.get("schema_version")?.asString
                }
            }.getOrNull()
            if (schemaVer != null && schemaVer != supportedSchemaVersion) {
                return RegionStorageSnapshot(
                    status = RegionPackStatus.INCOMPATIBLE,
                    installedVersion = activeVersion,
                    installedBytes = totalBytes,
                    detail = "Incompatible schema_version '$schemaVer' (expected '$supportedSchemaVersion')"
                )
            }
        }

        val graphFile = activeVersionDir.resolve("graph.json")
        val graphValid = Files.isRegularFile(graphFile) && runCatching {
            val obj = Files.newBufferedReader(graphFile).use { JsonParser.parseReader(it).asJsonObject }
            obj.has("nodes") && obj.has("edges")
        }.getOrDefault(false)

        if (!graphValid) {
            return RegionStorageSnapshot(
                status = RegionPackStatus.CORRUPTED,
                installedVersion = activeVersion,
                installedBytes = totalBytes,
                detail = "Missing or corrupted routing graph in $activeVersion"
            )
        }

        return if (activeVersion == entry.version) {
            RegionStorageSnapshot(
                status = RegionPackStatus.INSTALLED,
                installedVersion = activeVersion,
                installedBytes = totalBytes,
                detail = "Installed ($activeVersion)"
            )
        } else {
            RegionStorageSnapshot(
                status = RegionPackStatus.UPDATE_AVAILABLE,
                installedVersion = activeVersion,
                installedBytes = totalBytes,
                detail = "Update available: $activeVersion -> ${entry.version}"
            )
        }
    }

    fun deleteInstalledPack(filesDir: Path, entry: IndiaRegionEntry): Boolean {
        val regionRoot = filesDir.resolve(OFFLINE_DIR).resolve(entry.regionId)
        if (!Files.exists(regionRoot)) return false
        regionRoot.toFile().deleteRecursively()
        return !Files.exists(regionRoot)
    }

    private fun directorySizeBytes(dir: Path): Long {
        if (!Files.isDirectory(dir)) return 0L
        return Files.walk(dir).use { stream ->
            stream.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum()
        }
    }
}
