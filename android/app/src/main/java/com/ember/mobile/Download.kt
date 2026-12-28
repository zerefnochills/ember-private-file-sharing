package com.ember.mobile

import com.ember.mobile.core.EmberDecryptStream
import com.ember.mobile.core.readFileBundle
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.CRC32

/**
 * One download that can be continued after a failure that [mayPass]. What has been decrypted so
 * far waits in a private file. Nobody sees it before the last part has been verified, and it is
 * wiped when the transfer is closed.
 */
internal class Download(private val prepared: PreparedFileReceive, cacheDir: File) : AutoCloseable {
    private val temp = privateFile(cacheDir)
    private val output = FileOutputStream(temp)
    private var decryptor: EmberDecryptStream? = null
    private var next = 1
    private var written = 0L
    private var sawFinal = false
    private var handedOver = false

    fun run(onProgress: (String) -> Unit): VerifiedFileReceive {
        val claim = prepared.activeClaim?.token
        val parts = prepared.metadata.parts
        val decryptor = decryptor ?: start(claim)
        val fileMeta = decryptor.metadata()
        while (next < parts) {
            onProgress("Downloading and verifying part ${next + 1} of $parts…")
            val ciphertext = prepared.relay.downloadPart(prepared.blobId, next, claim)
            try {
                require(!sawFinal) { "Relay returned a part after the final chunk" }
                val chunk = decryptor.pushPart(ciphertext)
                try {
                    written = Math.addExact(written, chunk.plaintext.size.toLong())
                    require(written <= fileMeta.size.toLong()) { "Decrypted file exceeds its declared size" }
                    try {
                        output.write(chunk.plaintext)
                    } catch (error: IOException) {
                        // The decryptor has moved on, so this attempt cannot be continued.
                        throw NoRoom(error)
                    }
                    sawFinal = chunk.isFinal
                    require(!sawFinal || next == parts - 1) { "Relay returned trailing parts after the final chunk" }
                } finally {
                    chunk.plaintext.fill(0)
                }
            } finally {
                ciphertext.fill(0)
            }
            next++
        }
        require(sawFinal && written == fileMeta.size.toLong()) { "Encrypted file ended before its declared size" }
        onProgress("Authenticating final file chunk…")
        decryptor.finish()
        output.fd.sync()
        output.close()
        onProgress("Finishing verified download…")
        // The content is complete and verified. If the relay cannot be told, the sender simply
        // gets no confirmation; the person who opened it must not lose the file over that.
        runCatching { prepared.relay.finishDownload(prepared.blobId, claim, prepared.metadata.burn) }
        prepared.activeClaim = null
        handedOver = true
        return VerifiedFileReceive(
            temp, FileMetadata(fileMeta.safeName, fileMeta.mime, fileMeta.size, fileMeta.burn, fileMeta.title.takeIf { fileMeta.isBundle }),
        )
    }

    private fun start(claim: String?): EmberDecryptStream {
        val part0 = prepared.relay.downloadPart(prepared.blobId, 0, claim)
        val started = try {
            EmberDecryptStream(prepared.crypto, part0)
        } finally {
            part0.fill(0)
        }
        decryptor = started
        val fileMeta = started.metadata()
        require(fileMeta.kind == "file") { "This drop contains text, not a file" }
        require(fileMeta.size > 0uL && fileMeta.burn == prepared.metadata.burn) { "Encrypted file metadata does not match the relay" }
        val layout = encryptedLayout(fileMeta.size)
        require(layout.first == prepared.metadata.size && layout.second == prepared.metadata.parts) {
            "Encrypted file size or part count does not match the relay"
        }
        return started
    }

    override fun close() {
        decryptor?.close()
        decryptor = null
        runCatching { output.close() }
        if (!handedOver) FileDropTransfer.wipeAndDelete(temp)
    }

    companion object {
        fun privateFile(cacheDir: File): File = File.createTempFile("ember-verified-", ".tmp", cacheDir).apply {
            setReadable(false, false)
            setWritable(false, false)
            setReadable(true, true)
            setWritable(true, true)
        }

        /**
         * Takes a verified bundle apart into one private file each. Returns null when the content
         * is not exactly a bundle, or when there is no room; it is then one ordinary .zip file.
         */
        fun takeApart(bundle: VerifiedFileReceive, cacheDir: File): List<VerifiedFileReceive>? {
            if (bundle.metadata.bundleTitle == null) return null
            val done = mutableListOf<VerifiedFileReceive>()
            try {
                val ranges = readFileBundle(bundle.file.path)
                RandomAccessFile(bundle.file, "r").use { source ->
                    val buffer = ByteArray(64 * 1024)
                    for (range in ranges) {
                        val file = privateFile(cacheDir)
                        done += VerifiedFileReceive(file, FileMetadata(range.safeName, mimeOf(range.safeName), range.size, bundle.metadata.burn))
                        val sum = CRC32()
                        source.seek(range.offset.toLong())
                        FileOutputStream(file).use { sink ->
                            var left = range.size.toLong()
                            while (left > 0) {
                                val count = source.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                                check(count > 0) { "The bundle ended early" }
                                sum.update(buffer, 0, count)
                                sink.write(buffer, 0, count)
                                left -= count
                            }
                        }
                        check(sum.value == range.crc32.toLong()) { "A file changed while it was sent" }
                    }
                    buffer.fill(0)
                }
                return done
            } catch (_: Exception) {
                done.forEach { it.close() }
                return null
            }
        }

        private fun mimeOf(name: String): String =
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    }
}
