package com.ember.mobile

import com.ember.mobile.core.EmberCrypto
import com.ember.mobile.core.inspectLink
import com.ember.mobile.core.stripFileMetadata
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

data class PreparedFileReceive(
    val crypto: EmberCrypto,
    val relay: RelayClient,
    val blobId: String,
    val metadata: BlobMetadata,
    var activeClaim: BlobClaim? = null,
) : AutoCloseable {
    /** Kept after an interruption, so that opening again goes on where it stopped. */
    internal var download: Download? = null

    override fun close() {
        activeClaim = null
        download?.close()
        download = null
        crypto.close()
    }
}

data class VerifiedFileReceive(val file: File, val metadata: FileMetadata) : AutoCloseable {
    override fun close() = FileDropTransfer.wipeAndDelete(file)
}

data class FileMetadata(
    val name: String,
    val mime: String,
    val size: ULong,
    val burn: Boolean,
    /** What the sender called it, when the content is several files. */
    val bundleTitle: String? = null,
)

data class PreparedFileSend(
    val file: File,
    val name: String,
    val mime: String,
    val size: Long,
    val summary: MetadataStripSummary,
) : AutoCloseable {
    override fun close() = FileDropTransfer.wipeAndDelete(file)
}

data class MetadataStripSummary(
    val status: String,
    val format: String,
    val fieldsRemoved: List<String>,
    val reason: String,
) {
    val requiresExplicitPassThrough: Boolean get() = status == "unsupported" || status == "skipped"
}

/** Prepares files, and runs an [Upload] or [Download] from start to end. */
object FileDropTransfer {
    private const val MAX_STRIP_INPUT_BYTES = 8 * 1024 * 1024

    /** Strips supported small files with core; larger files are staged by bounded I/O and flagged. */
    fun prepareForSend(
        input: InputStream,
        name: String,
        mime: String,
        size: Long,
        cacheDir: File,
    ): PreparedFileSend {
        require(size > 0) { "Choose a non-empty file" }
        require(name.isNotBlank() && name.toByteArray(Charsets.UTF_8).size <= 255) { "File name is invalid" }
        require(mime.toByteArray(Charsets.UTF_8).size <= 127) { "File type is invalid" }
        val staged = File.createTempFile("ember-send-", ".tmp", cacheDir).apply {
            setReadable(false, false)
            setWritable(false, false)
            setReadable(true, true)
            setWritable(true, true)
        }
        var succeeded = false
        try {
            val summary = if (size <= MAX_STRIP_INPUT_BYTES) {
                require(size <= Int.MAX_VALUE)
                val original = ByteArray(size.toInt())
                try {
                    readExactInput(input, original)
                    val report = stripFileMetadata(original, name)
                    try {
                        staged.outputStream().use { it.write(report.content) }
                        MetadataStripSummary(
                            status = report.status,
                            format = report.format,
                            fieldsRemoved = report.fieldsRemoved,
                            reason = report.reason,
                        )
                    } finally {
                        report.content.fill(0)
                    }
                } finally {
                    original.fill(0)
                }
            } else {
                staged.outputStream().use { output -> copyExactInput(input, output, size) }
                MetadataStripSummary(
                    status = "skipped",
                    format = "over-budget file",
                    fieldsRemoved = emptyList(),
                    reason = "File exceeds the 8 MiB metadata analysis cap; bytes were staged without loading the whole file.",
                )
            }
            staged.setLastModified(0L)
            succeeded = true
            return PreparedFileSend(staged, name, mime, staged.length(), summary)
        } finally {
            if (!succeeded) wipeAndDelete(staged)
        }
    }

    fun send(
        relayHost: String,
        input: InputStream,
        name: String,
        mime: String,
        size: Long,
        passphrase: String?,
        burn: Boolean,
        ttlSeconds: Long = 3_600,
        relay: RelayClient = RelayClient.fromRelayHost(relayHost.trim()),
        onCreated: (CreatedBlob) -> Unit = {},
        onProgress: (String) -> Unit = {},
    ): String {
        val content = UploadContent(name, mime, size) { input }
        val upload = Upload(relayHost, content, passphrase, burn, ttlSeconds, relay)
        try {
            return upload.run(onProgress).also {
                onCreated(checkNotNull(upload.created))
                upload.close()
            }
        } catch (error: Exception) {
            upload.discard()
            throw error
        }
    }

    fun prepareReceive(link: String, passphrase: String?): PreparedFileReceive =
        prepareReceive(link, passphrase) { RelayClient.fromRelayHost(it) }

    internal fun prepareReceive(
        link: String,
        passphrase: String?,
        relayFactory: (String) -> RelayClient,
    ): PreparedFileReceive {
        val info = inspectLink(link.trim())
        val crypto = EmberCrypto.fromLink(link.trim(), passphrase?.takeIf(String::isNotEmpty))
        try {
            val relay = relayFactory(info.host)
            val metadata = relay.getBlob(info.blobId)
            require(metadata.state == "available") { "This drop is not ready to receive" }
            require(metadata.parts >= 2 && metadata.size in 4_138uL..MAX_CIPHERTEXT_BYTES.toULong()) {
                "This drop does not have a valid file size"
            }
            return PreparedFileReceive(crypto, relay, info.blobId, metadata)
        } catch (error: Exception) {
            crypto.close()
            throw error
        }
    }

    /**
     * Decrypted bytes stay in app-private cache until core.finish() authenticates the final tag.
     * After an interruption the same [prepared] continues with the part that failed.
     */
    fun receive(prepared: PreparedFileReceive, cacheDir: File, onProgress: (String) -> Unit = {}): VerifiedFileReceive {
        onProgress(
            when {
                prepared.activeClaim?.token != null -> "Resuming claimed file download…"
                prepared.metadata.burn -> "Claiming one-view file…"
                else -> "Starting file download…"
            },
        )
        val claim = prepared.activeClaim?.takeIf { it.token != null }
            ?: prepared.relay.claimBlob(prepared.blobId).also { prepared.activeClaim = it }
        if (prepared.metadata.burn && claim.token == null) {
            throw RelayProtocolException("Relay did not issue a one-view claim token")
        }
        val download = prepared.download ?: Download(prepared, cacheDir).also { prepared.download = it }
        var keep = false
        try {
            return download.run(onProgress)
        } catch (error: Exception) {
            keep = mayPass(error)
            throw error
        } finally {
            if (!keep) {
                download.close()
                prepared.download = null
            }
        }
    }

    private fun readExactInput(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = input.read(target, offset, target.size - offset)
            if (count < 0) throw IllegalArgumentException("File changed while it was being read")
            if (count > 0) offset += count
        }
        require(input.read() < 0) { "File changed while it was being read" }
    }

    private fun copyExactInput(input: InputStream, output: java.io.OutputStream, size: Long) {
        val buffer = ByteArray(64 * 1024)
        var remaining = size
        try {
            while (remaining > 0) {
                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (count < 0) throw IllegalArgumentException("File changed while it was being read")
                if (count == 0) continue
                output.write(buffer, 0, count)
                remaining -= count
                buffer.fill(0, 0, count)
            }
            require(input.read() < 0) { "File changed while it was being read" }
        } finally {
            buffer.fill(0)
        }
    }

    internal fun wipeAndDelete(file: File) {
        if (!file.exists()) return
        runCatching {
            RandomAccessFile(file, "rw").use { output ->
                val zeros = ByteArray(64 * 1024)
                var remaining = output.length()
                output.seek(0)
                while (remaining > 0) {
                    val count = minOf(zeros.size.toLong(), remaining).toInt()
                    output.write(zeros, 0, count)
                    remaining -= count
                }
                zeros.fill(0)
                output.fd.sync()
            }
        }
        file.delete()
    }
}
