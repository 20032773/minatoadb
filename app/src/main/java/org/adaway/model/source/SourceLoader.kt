package org.adaway.model.source

import org.adaway.db.dao.HostListItemDao
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.ListType
import org.adaway.vpn.dns.NativeDns
import timber.log.Timber
import java.io.BufferedReader
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

/**
 * Streaming hosts / AdBlock / allowlist source loader powered by the Rust parser in `dnscore`.
 *
 * Reads bounded chunks from the source and delegates parsing + validation to Rust,
 * avoiding unbounded JVM queues and multi-thread GC pressure on large blocklists.
 */
internal class SourceLoader(private val source: HostsSource) {

    @Throws(IOException::class)
    fun parse(reader: BufferedReader, hostListItemDao: HostListItemDao) {
        hostListItemDao.clearSourceHosts(source.id)

        val allowEnabled = source.isAllowEnabled
        val redirectEnabled = source.isRedirectEnabled
        val sourceId = source.id

        val chunkBuffer = StringBuilder(CHUNK_CHAR_CAPACITY)
        val batch = arrayOfNulls<HostListItem>(INSERT_BATCH_SIZE)
        var batchSize = 0
        var totalInserted = 0

        fun flushBatch() {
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

        fun processChunk() {
            if (chunkBuffer.isEmpty()) return
            val bytes = chunkBuffer.toString().toByteArray(StandardCharsets.UTF_8)
            chunkBuffer.setLength(0)
            val encoded = NativeDns.parseHostsChunk(bytes, allowEnabled, redirectEnabled) ?: return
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
                    this.sourceId = sourceId
                }
                batch[batchSize++] = item
                if (batchSize >= batch.size) {
                    flushBatch()
                }
            }
        }

        while (true) {
            val line = reader.readLine() ?: break
            chunkBuffer.append(line).append('\n')
            if (chunkBuffer.length >= CHUNK_CHAR_CAPACITY) {
                processChunk()
            }
        }
        processChunk()
        flushBatch()
        Timber.i("%d host list items inserted.", totalInserted)
    }

    companion object {
        const val INSERT_BATCH_SIZE = 20_000
        private const val CHUNK_CHAR_CAPACITY = 256 * 1024
        private const val HOSTS_PARSER = "^\\s*([^#\\s]+)\\s+([^#\\s]+).*$"

        @JvmField
        val HOSTS_PARSER_PATTERN: Pattern = Pattern.compile(HOSTS_PARSER)
    }
}
