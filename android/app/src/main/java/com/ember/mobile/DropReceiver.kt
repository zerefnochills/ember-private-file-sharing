package com.ember.mobile

import java.io.File

sealed interface ReceivedDrop {
    data class Text(val text: String) : ReceivedDrop
    data class SavedFile(val file: VerifiedFileReceive) : ReceivedDrop

    /** Several files that were sent together. */
    data class Bundle(val title: String, val files: List<VerifiedFileReceive>) : ReceivedDrop
}

/**
 * Opens a drop without asking the user whether it holds text or a file. The relay
 * does not know, so that is only clear once the drop is decrypted.
 */
object DropReceiver {
    /** Call only after the user has confirmed the burn-after-view warning. */
    fun open(prepared: PreparedFileReceive, cacheDir: File, onProgress: (String) -> Unit = {}): ReceivedDrop {
        if (TextDropTransfer.couldHoldText(prepared.metadata)) {
            val asText = PreparedTextReceive(
                prepared.crypto, prepared.relay, prepared.blobId, prepared.metadata, prepared.activeClaim,
            )
            try {
                return ReceivedDrop.Text(TextDropTransfer.receive(asText, onProgress))
            } catch (_: UnsupportedDropException) {
                // It is a file. Nothing was finished, so the same claim is used below.
            } finally {
                prepared.activeClaim = asText.activeClaim
            }
        }
        val received = FileDropTransfer.receive(prepared, cacheDir, onProgress)
        val files = Download.takeApart(received, cacheDir) ?: return ReceivedDrop.SavedFile(received)
        received.close()
        return ReceivedDrop.Bundle(received.metadata.bundleTitle.orEmpty(), files)
    }
}
