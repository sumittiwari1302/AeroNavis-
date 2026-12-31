package org.aeronavis.regions

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream

internal fun unpackTile(blob: ByteArray): ByteArray =
    if (blob.size >= 2 && blob[0] == 0x1f.toByte() && blob[1] == 0x8b.toByte()) {
        GZIPInputStream(blob.inputStream()).use { input ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val n = input.read(chunk)
                if (n == -1) break
                require(out.size() + n <= 4 * 1024 * 1024) { "Oversized decompressed tile" }
                out.write(chunk, 0, n)
            }
            out.toByteArray()
        }
    } else blob
// Check the MVT envelope and required layer metadata. Geometry decoding belongs to the renderer.
internal fun validateVectorTile(blob: ByteArray) {
    val bytes = unpackTile(blob)
    val tile = ByteBuffer.wrap(bytes)
    require(tile.hasRemaining()) { "Empty vector tile" }
    val names = mutableSetOf<String>()
    while (tile.hasRemaining()) {
        require(tile.varint() == 26) { "Expected vector layer" }
        val layer = tile.message()
        var name = false
        var version = false
        while (layer.hasRemaining()) {
            when (layer.varint()) {
                10 -> {
                    val text = Charsets.UTF_8.newDecoder().decode(layer.message()).toString()
                    require(!name && text.isNotBlank() && names.add(text))
                    name = true
                }
                18, 26, 34 -> layer.message() // feature, key, value
                40 -> require(layer.varint() > 0)
                120 -> {
                    require(!version && layer.varint() in 1..2)
                    version = true
                }
                else -> error("Unsupported vector layer field")
            }
        }
        require(name && version) { "Missing vector layer metadata" }
    }
}

private fun ByteBuffer.message(): ByteBuffer {
    val length = varint()
    require(length <= remaining()) { "Truncated vector tile" }
    val body = slice()
    body.limit(length)
    position(position() + length)
    return body
}

private fun ByteBuffer.varint(): Int {
    var value = 0
    for (shift in 0..28 step 7) {
        require(hasRemaining()) { "Truncated vector field" }
        val byte = get().toInt() and 255
        require(shift < 28 || byte <= 7) { "Oversized vector field" }
        value = value or ((byte and 127) shl shift)
        if (byte < 128) return value
    }
    error("Invalid vector field")
}
