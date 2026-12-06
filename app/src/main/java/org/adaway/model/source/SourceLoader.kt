package org.adaway.model.source

import org.adaway.db.dao.HostListItemDao
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.ListType
import org.adaway.vpn.dns.NativeDns
import timber.log.Timber
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

/**
 * Streaming hosts / AdBlock / allowlist source loader powered by the Rust parser in `dnscore`.
 *
 * Streams raw UTF-8 byte chunks directly into Rust when reading from an [InputStream],
 * avoiding UTF-16 char decoding, intermediate StringBuilder copies, and GC churn on large blocklists.
 */
internal class SourceLoader(private val source: HostsSource) {

    @Throws(IOException::class)
    fun parse(inputStream: InputStream, hostListItemDao: HostListItemDao) {
        hostListItemDao.clearSourceHosts(source.id)

        val sink = BatchInsertSink(source, hostListItemDao)
        var buffer = ByteArray(RAW_CHUNK_CAPACITY)
        var bufferedLen = 0

        while (true) {
            if (bufferedLen == buffer.size) {
                // Single unusually long line without newline: grow buffer up to 4 MiB or flush as-is
                if (buffer.size < MAX_LINE_BUFFER_CAPACITY) {
                    buffer = buffer.copyOf(buffer.size * 2)
                } else {
                    sink.consumeEncoded(
                        NativeDns.parseHostsChunk(buffer, source.isAllowEnabled, source.isRedirectEnabled)
                    )
                    bufferedLen = 0
                }
            }
            val read = inputStream.read(buffer, bufferedLen, buffer.size - bufferedLen)
            if (read == -1) {
                break
            }
            bufferedLen += read
            if (bufferedLen >= RAW_CHUNK_CAPACITY) {
                var lastNewline = bufferedLen - 1
                while (lastNewline >= 0 && buffer[lastNewline] != NEWLINE_BYTE) {
                    lastNewline--
                }
                if (lastNewline >= 0) {
                    val splitEnd = lastNewline + 1
                    val chunk = if (splitEnd == buffer.size) buffer else buffer.copyOfRange(0, splitEnd)
                    sink.consumeEncoded(
                        NativeDns.parseHostsChunk(chunk, source.isAllowEnabled, source.isRedirectEnabled)
                    )
                    val remaining = bufferedLen - splitEnd
                    if (remaining > 0) {
                        System.arraycopy(buffer, splitEnd, buffer, 0, remaining)
                    }
                    bufferedLen = remaining
                }
            }
        }

        if (bufferedLen > 0) {
            val tail = if (bufferedLen == buffer.size) buffer else buffer.copyOfRange(0, bufferedLen)
            sink.consumeEncoded(
                NativeDns.parseHostsChunk(tail, source.isAllowEnabled, source.isRedirectEnabled)
            )
        }
        sink.finish()
    }

    @Throws(IOException::class)
    fun parse(reader: BufferedReader, hostListItemDao: HostListItemDao) {
        hostListItemDao.clearSourceHosts(source.id)

        val sink = BatchInsertSink(source, hostListItemDao)
        val chunkBuffer = StringBuilder(RAW_CHUNK_CAPACITY)

        fun processChunk() {
            if (chunkBuffer.isEmpty()) return
            val bytes = chunkBuffer.toString().toByteArray(StandardCharsets.UTF_8)
            chunkBuffer.setLength(0)
            sink.consumeEncoded(
                NativeDns.parseHostsChunk(bytes, source.isAllowEnabled, source.isRedirectEnabled)
            )
        }

        while (true) {
            val line = reader.readLine() ?: break
            chunkBuffer.append(line).append('\n')
            if (chunkBuffer.length >= RAW_CHUNK_CAPACITY) {
                processChunk()
            }
        }
        processChunk()
        sink.finish()
    }

    private class BatchInsertSink(
        private val source: HostsSource,
        private val hostListItemDao: HostListItemDao
    ) {
        private val sourceId = source.id
        private val batch = arrayOfNulls<HostListItem>(INSERT_BATCH_SIZE)
        private var batchSize = 0
        private var totalInserted = 0

        fun consumeEncoded(encoded: ByteArray?) {
            if (encoded == null || encoded.isEmpty()) return
            var i = 0
            while (i < encoded.size) {
                val typeCode = encoded[i].toInt() and 0xFF
                val hostLen = ((encoded[i + 1].toInt() and 0xFF) shl 8) or (encoded[i + 2].toInt() and 0xFF)
                i += 3
                val host = String(encoded, i, hostLen, StandardCharsets.UTF_8)
                i += hostLen
                val redirLen = ((encoded[i].toInt() and 0xFF) shl 8) or (encoded[i + 1].toInt() and 0xFF)
                i += 2
                val redirection = if (redirLen > 0) {
                    String(encoded, i, redirLen, StandardCharsets.UTF_8)
                } else {
                    null
                }
                i += redirLen

                val item = HostListItem().apply {
                    this.type = when (typeCode) {
                        0 -> ListType.BLOCKED
                        1 -> ListType.ALLOWED
                        else -> ListType.REDIRECTED
                    }
                    this.host = host
                    this.redirection = redirection
                    this.isEnabled = true
                    this.sourceId = this@BatchInsertSink.sourceId
                }
                batch[batchSize++] = item
                if (batchSize >= batch.size) {
                    flushBatch()
                }
            }
        }

        fun finish() {
            flushBatch()
            Timber.i("%d host list items inserted.", totalInserted)
        }

        private fun flushBatch() {
            if (batchSize == 0) return
            val slice = if (batchSize == batch.size) {
                @Suppress("UNCHECKED_CAST")
                batch as Array<HostListItem>
            } else {
                Array(batchSize) { batch[it]!! }
            }
            hostListItemDao.insert(*slice)
            totalInserted += batchSize
            batchSize = 0
        }
    }

    companion object {
        const val INSERT_BATCH_SIZE = 20_000
        private const val RAW_CHUNK_CAPACITY = 256 * 1024
        private const val MAX_LINE_BUFFER_CAPACITY = 4 * 1024 * 1024
        private const val NEWLINE_BYTE: Byte = '\n'.code.toByte()
        private const val HOSTS_PARSER = "^\\s*([^#\\s]+)\\s+([^#\\s]+).*$"

        @JvmField
        val HOSTS_PARSER_PATTERN: Pattern = Pattern.compile(HOSTS_PARSER)
    }
}
