package org.aeronavis.app

import java.io.InputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.aeronavis.storage.transfer.RegionTransfer
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import org.aeronavis.regions.AllIndiaCatalog
import org.aeronavis.regions.IndiaPackService
import org.aeronavis.regions.IndiaRegionEntry
import org.aeronavis.regions.RegionLifecycleManager
import org.aeronavis.regions.RegionStorageSnapshot

/** The trust anchor comes from the build, never the downloaded manifest. */
class IndiaPublisher(private val spki: String) : RegionTransfer.SignatureVerifier {
    private val key by lazy {
        KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(spki)))
    }

    override fun verify(keyId: String, manifest: ByteArray, signature: String): Boolean {
        if (spki.isBlank()) return false
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(key.encoded)
            .joinToString("") { "%02x".format(it) }
        if (keyId != fingerprint) return false
        return Signature.getInstance("SHA256withRSA").run {
            initVerify(key)
            update(manifest)
            verify(Base64.getDecoder().decode(signature))
        }
    }
}

sealed class RegionSelectionState {
    data object Idle : RegionSelectionState()

    data class Loading(val regionId: String, val name: String, val version: String) : RegionSelectionState()

    data class Ready(val region: LoadedIndiaRegion) : RegionSelectionState()

    data class Unavailable(val regionId: String, val name: String, val reason: String) : RegionSelectionState()

    data class Failed(val regionId: String, val name: String, val reason: String) : RegionSelectionState()
}

/**
 * Coordinates All-India catalog lookup, local installed-pack verification, and
 * gated debug downloads outside `MainActivity`. Never falls back to synthetic fixtures
 * and discards stale completions when the user selects a newer region.
 */
class IndiaRegionController(
    private val catalogProvider: () -> List<IndiaRegionEntry> = AllIndiaCatalog::load,
    private val allowNetworkDownload: Boolean = false,
    private val allowStarterFixture: Boolean = false,
    private val verifier: RegionTransfer.SignatureVerifier = IndiaPublisher(""),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val requestSeq = AtomicLong(0L)
    private val _state = MutableStateFlow<RegionSelectionState>(RegionSelectionState.Idle)
    val state: StateFlow<RegionSelectionState> = _state.asStateFlow()

    val catalog: List<IndiaRegionEntry> by lazy(catalogProvider)

    fun search(query: String, limit: Int = 5): List<IndiaRegionEntry> =
        AllIndiaCatalog.search(query, catalog).take(limit)

    fun inspectRegionStatus(entry: IndiaRegionEntry, filesDir: Path): RegionStorageSnapshot =
        RegionLifecycleManager.inspectStatus(filesDir, entry)

    fun deleteRegion(entry: IndiaRegionEntry, filesDir: Path): Boolean {
        val deleted = RegionLifecycleManager.deleteInstalledPack(filesDir, entry)
        val current = _state.value
        if (deleted && current is RegionSelectionState.Ready && current.region.viewport.regionId == entry.regionId) {
            _state.value = RegionSelectionState.Idle
        }
        return deleted
    }

    fun cancelSelection() {
        requestSeq.incrementAndGet()
        if (_state.value is RegionSelectionState.Loading) {
            _state.value = RegionSelectionState.Idle
        }
    }

    suspend fun selectRegion(
        entry: IndiaRegionEntry,
        filesDir: Path,
        streamOpener: ((String) -> InputStream)? = null
    ) = resolve(entry, filesDir, streamOpener, localImport = false)

    suspend fun importRegion(entry: IndiaRegionEntry, filesDir: Path, open: () -> InputStream) =
        resolve(entry, filesDir, { open() }, localImport = true)

    private suspend fun resolve(
        entry: IndiaRegionEntry, filesDir: Path, streamOpener: ((String) -> InputStream)?, localImport: Boolean
    ): RegionSelectionState {
        val ticket = requestSeq.incrementAndGet()
        _state.value = RegionSelectionState.Loading(entry.regionId, entry.name, entry.version)

        val next = try {
            withContext(ioDispatcher) {
                val installed = if (localImport) null else IndiaPackService.loadInstalledRegion(
                    entry, filesDir, allowStarterFixture, verifier
                )
                val pack = when {
                    installed != null -> installed
                    !localImport && !allowNetworkDownload -> return@withContext RegionSelectionState.Unavailable(
                        entry.regionId, entry.name,
                        "No verified pack installed for ${entry.name}. Network downloads are disabled."
                    )
                    else -> IndiaPackService.installSigned(entry, filesDir, verifier, streamOpener) {
                        !isActive || requestSeq.get() != ticket
                    }
                }
                RegionSelectionState.Ready(IndiaRegionRouterBridge.toRouter(pack, allowStarterFixture, entry.sha256))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            val detail = "Check the signed pack, catalog version and available storage."
            RegionSelectionState.Failed(
                regionId = entry.regionId,
                name = entry.name,
                reason = "Could not load ${entry.name}: $detail"
            )
        }

        // Reject stale completions if a newer selection started while this work ran.
        if (requestSeq.get() == ticket) {
            _state.value = next
        }
        return next
    }
}
