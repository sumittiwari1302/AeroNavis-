package org.aeronavis.regions

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.Closeable
import java.nio.file.Path

/** One read-only handle per visible verified map. MapLibre uses XYZ, MBTiles stores TMS. */
class OfflineTiles(private val path: Path) : Closeable {
    private var closed = false
    private val connection = lazy { BundledSQLiteDriver().open(path.toString(), 1) }

    @Synchronized fun read(z: Int, x: Int, y: Int): ByteArray? {
        if (closed || z !in 0..30) return null
        val side = 1L shl z
        if (x.toLong() !in 0 until side || y.toLong() !in 0 until side) return null
        return connection.value.prepare(
            "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?"
        ).use { statement ->
            statement.bindLong(1, z.toLong())
            statement.bindLong(2, x.toLong())
            statement.bindLong(3, side - 1 - y)
            if (!statement.step()) return null
            unpackTile(statement.getBlob(0))
        }
    }

    @Synchronized override fun close() {
        if (!closed && connection.isInitialized()) connection.value.close()
        closed = true
    }
}
