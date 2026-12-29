package com.example.stratum

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * Reliable byte-oriented newline-delimited JSON-RPC framer for TCP/TLS Stratum streams.
 *
 * Correctly handles:
 * - Partial network reads spanning multiple `read()` calls
 * - Multiple JSON-RPC messages delivered in a single read packet
 * - Both `\n` and `\r\n` line endings
 * - Optional leading UTF-8 BOM (`\uFEFF`)
 * - Strict maximum line length cap to guard against oversized/malicious pool payloads
 */
class StratumLineFramer(
    private val inputStream: InputStream,
    private val maxLineLengthBytes: Int = StratumProtocolParser.MAX_LINE_LENGTH_BYTES,
    chunkSize: Int = 4096
) {
    private val chunk = ByteArray(chunkSize)
    private var chunkPos = 0
    private var chunkLen = 0
    private var eofReached = false
    private val lineBuffer = ByteArrayOutputStream(512)

    /**
     * Reads the next complete newline-delimited UTF-8 line without trailing `\r` or `\n`.
     * Returns `null` when EOF is reached and no buffered trailing line remains.
     */
    fun readLine(): String? {
        lineBuffer.reset()
        while (true) {
            if (chunkPos >= chunkLen) {
                if (eofReached) {
                    return if (lineBuffer.size() == 0) null else decodeLine()
                }
                val read = inputStream.read(chunk)
                if (read == -1) {
                    eofReached = true
                    return if (lineBuffer.size() == 0) null else decodeLine()
                }
                chunkPos = 0
                chunkLen = read
            }

            while (chunkPos < chunkLen) {
                val b = chunk[chunkPos++].toInt() and 0xFF
                if (b == '\n'.code) {
                    return decodeLine()
                }
                if (b != '\r'.code) {
                    if (lineBuffer.size() >= maxLineLengthBytes) {
                        throw IllegalStateException(
                            "Pool sent oversized message (>${maxLineLengthBytes / 1024} KB); closing socket."
                        )
                    }
                    lineBuffer.write(b)
                }
            }
        }
    }

    private fun decodeLine(): String {
        val text = lineBuffer.toString(StandardCharsets.UTF_8.name())
        return if (text.startsWith('\uFEFF')) text.substring(1) else text
    }
}
