package com.ember.mobile

import com.ember.mobile.core.BundleFile
import com.ember.mobile.core.EmberCrypto
import com.ember.mobile.core.EmberEncryptStream
import com.ember.mobile.core.planFileBundle
import com.ember.mobile.core.solvePow
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream

import java.util.concurrent.CancellationException
import java.util.zip.CRC32

/** What goes into a drop: one file as it is, or several laid out as a bundle. */
class UploadContent(
    val name: String,
    val mime: String,
    val size: Long,
    /** Number of files in the bundle, or 0 for a single file. */
    val bundled: Int = 0,
    internal val open: () -> InputStream,
) {
    init {
        require(size > 0) { "Choose a non-empty file" }
        require(name.isNotBlank() && name.toByteArray(Charsets.UTF_8).size <= 255) { "File name is invalid" }
        require(mime.toByteArray(Charsets.UTF_8).size <= 127) { "File type is invalid" }
        if (encryptedLayout(size.toULong()).first > MAX_CIPHERTEXT_BYTES.toULong()) throw TransferTooLarge()
    }

    companion object {
        /** [title] names a single file, or the bundle. Files are read once, for their checksums. */
        fun of(files: List<PreparedFileSend>, title: String): UploadContent {
            val single = files.singleOrNull()
            if (single != null) return UploadContent(title, single.mime, single.size) { FileInputStream(single.file) }
            val layout = planFileBundle(
                files.map { BundleFile(it.name, it.size.toULong(), checksum(FileInputStream(it.file)).toUInt()) },
            )
            return UploadContent(title, "application/zip", layout.totalSize.toLong(), files.size) {
                val pieces = files.flatMapIndexed { index, file ->
                    listOf({ ByteArrayInputStream(layout.headers[index]) }, { FileInputStream(file.file) })
                } + { ByteArrayInputStream(layout.trailer) }
                // Opened one after the other, not all at once.
                val next = pieces.iterator()
                SequenceInputStream(
                    object : java.util.Enumeration<InputStream> {
                        override fun hasMoreElements() = next.hasNext()
                        override fun nextElement() = next.next()()
                    },
                )
            }
        }

        internal fun checksum(input: InputStream): Long = input.use {
            val sum = CRC32()
            val buffer = ByteArray(64 * 1024)
            try {
                while (true) {
                    val count = it.read(buffer)
                    if (count < 0) break
                    sum.update(buffer, 0, count)
                }
            } finally {
                buffer.fill(0)
            }
            sum.value
        }
    }
}

/** The files do not fit into one transfer. */
class TransferTooLarge : IllegalArgumentException("This file exceeds the relay's size limit")

/** The phone could not store or read a file, most likely because it is full. */
class NoRoom(cause: Throwable) : IllegalStateException("Storage failed", cause)

/** True when trying the same step again can help: the connection failed, or the relay did for a moment. */
internal fun mayPass(error: Throwable): Boolean = when (error) {
    is RelayHttpException -> error.status >= 500 || error.status == 429 || error.status == 408
    is RelayProtocolException -> false
    else -> error is IOException
}

/**
 * One upload that can be continued. [run] may be called again after a failure that [mayPass]:
 * it goes on with the part that failed. Parts that have arrived are not sent twice, and nothing
 * is encrypted twice. The relay keeps an unfinished upload for an hour.
 */
class Upload(
    private val relayHost: String,
    private val content: UploadContent,
    private val passphrase: String?,
    private val burn: Boolean,
    private val ttlSeconds: Long,
    private val relay: RelayClient = RelayClient.fromRelayHost(relayHost.trim()),
) : AutoCloseable {
    private val layout = encryptedLayout(content.size.toULong())
    private val crypto = EmberCrypto.generate()
    private var stream: EmberEncryptStream? = null
    private var input: InputStream? = null
    private val waiting = ArrayDeque<ByteArray>()
    private var read = 0L
    private var sealed = false

    /** Parts that the relay has confirmed. */
    var sent = 0
        private set
    var created: CreatedBlob? = null
        private set

    @Volatile var cancelled = false
        private set

    init {
        require(ttlSeconds in 1..MAX_TTL_SECONDS)
    }

    /** Stops [run] before its next part. Safe to call from another thread. */
    fun cancel() {
        cancelled = true
    }

    /** Uploads what is left and returns the link. */
    fun run(onProgress: (String) -> Unit = {}): String {
        val blob = created ?: create(onProgress)
        while (true) {
            if (cancelled) throw CancellationException("Upload cancelled")
            val part = waiting.firstOrNull()
            if (part == null) {
                if (sealed) break
                encryptMore()
                continue
            }
            onProgress(
                when (sent) {
                    0 -> "Uploading part 1 of ${layout.second}…"
                    layout.second - 1 -> "Uploading final part ${sent + 1} of ${layout.second}…"
                    else -> "Encrypting and uploading part ${sent + 1} of ${layout.second}…"
                },
            )
            relay.uploadPart(blob.id, sent, blob.deleteToken, part)
            waiting.removeFirst().fill(0)
            sent++
        }
        check(sent == layout.second) { "Encrypted file part count did not match the relay layout" }
        onProgress("Finalizing encrypted upload…")
        relay.completeUpload(blob.id, blob.deleteToken)
        return if (passphrase.isNullOrEmpty()) {
            crypto.buildLink(relayHost.trim(), blob.id)
        } else {
            crypto.buildProtectedLink(relayHost.trim(), blob.id, passphrase)
        }
    }

    private fun create(onProgress: (String) -> Unit): CreatedBlob {
        onProgress("Requesting proof-of-work challenge…")
        val challenge = relay.getPowChallenge()
        onProgress("Solving proof of work…")
        val nonce = solvePow(challenge.challenge, challenge.difficulty)
        onProgress("Creating encrypted file drop…")
        val blob = relay.createBlob(layout.first, layout.second, burn, ttlSeconds, challenge.challenge, nonce)
        created = blob
        val now = System.currentTimeMillis() / 1_000
        val expires = (now + ttlSeconds).toULong()
        val size = content.size.toULong()
        val encryptor = if (content.bundled > 0) {
            EmberEncryptStream.forBundle(crypto, content.name, size, content.bundled.toUInt(), burn, now.toULong(), expires)
        } else {
            EmberEncryptStream(crypto, content.name, content.mime, size, burn, now.toULong(), expires)
        }
        stream = encryptor
        input = content.open()
        waiting += encryptor.takePart0()
        return blob
    }

    private fun encryptMore() {
        val source = checkNotNull(input)
        val encryptor = checkNotNull(stream)
        val buffer = ByteArray(64 * 1024)
        try {
            while (waiting.isEmpty()) {
                val count = try {
                    source.read(buffer)
                } catch (error: IOException) {
                    throw NoRoom(error)
                }
                if (count < 0) {
                    require(read == content.size) { "File changed while it was being read" }
                    waiting += encryptor.finish()
                    sealed = true
                    return
                }
                if (count == 0) continue
                read = Math.addExact(read, count.toLong())
                require(read <= content.size) { "File changed while it was being read" }
                waiting += encryptor.update(buffer.copyOf(count))
            }
        } finally {
            buffer.fill(0)
        }
    }

    /** Gives up: the relay is asked to delete what arrived. */
    fun discard() {
        created?.let { runCatching { relay.deleteBlob(it.id, it.deleteToken) } }
        close()
    }

    override fun close() {
        waiting.forEach { it.fill(0) }
        waiting.clear()
        runCatching { input?.close() }
        input = null
        stream?.close()
        stream = null
        crypto.close()
    }
}

private const val CHUNK_BYTES = 1_048_576
private const val PART0_BYTES = 4_137
private const val PART_OVERHEAD_BYTES = RelayClient.MAX_PART_BYTES - CHUNK_BYTES
private const val PADDING_BAND_BYTES = 65_536L
private const val MIN_PADDED_BYTES = 4_096L
private const val MAX_TTL_SECONDS = 43_200L
internal const val MAX_CIPHERTEXT_BYTES = 52_433_787L

/** Total size and number of parts of a drop with [size] bytes of content. */
internal fun encryptedLayout(size: ULong): Pair<ULong, Int> {
    require(size > 0uL && size <= Long.MAX_VALUE.toULong())
    val bytes = size.toLong()
    val padded = if (bytes <= MIN_PADDED_BYTES) MIN_PADDED_BYTES else {
        Math.multiplyExact(Math.floorDiv(Math.addExact(bytes, PADDING_BAND_BYTES - 1), PADDING_BAND_BYTES), PADDING_BAND_BYTES)
    }
    val chunks = Math.toIntExact((padded + CHUNK_BYTES - 1) / CHUNK_BYTES)
    val total = Math.addExact(PART0_BYTES.toLong(), Math.addExact(padded, Math.multiplyExact(chunks.toLong(), PART_OVERHEAD_BYTES.toLong())))
    return total.toULong() to Math.addExact(chunks, 1)
}
