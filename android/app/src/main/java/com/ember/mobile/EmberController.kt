package com.ember.mobile

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.ember.mobile.core.DropLinkInfo
import com.ember.mobile.core.inspectLink
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Tab
import com.ember.mobile.ui.screens.Preparation
import com.ember.mobile.ui.screens.SendOptions
import com.ember.mobile.ui.screens.UiFile
import com.ember.mobile.ui.screens.UiTransfer
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.util.Date
import java.util.concurrent.Executors

/** Where the user is. The tab screens come first; the others open on top of one. */
enum class Place { Send, Receive, Activity, Settings, Relay, Privacy, Terms, Licences, Message, Details, Prepare, Ticket, Link, Scan, Found, Opened, Receipt }

/** The link after sending. It holds the key, so it stays in memory and is never saved. */
class CreatedLink(val link: String, val passphrase: String?, val drop: SentDrop, val minutes: Int)

/** Runs the real app: every transfer here goes through the relay and the Rust core. */
class EmberController(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val preferences = context.getSharedPreferences("ember_app", Context.MODE_PRIVATE)
    private val store = SentDrops(context)
    private val resources get() = context.resources

    var place by mutableStateOf(Place.Send)
        private set
    var tab by mutableStateOf(Tab.Send)
        private set
    var notice by mutableStateOf<Notice?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var now by mutableLongStateOf(clock())
        private set
    var termsAccepted by mutableStateOf(preferences.getBoolean("terms_accepted_v1", false))
        private set
    var relayHost by mutableStateOf(preferences.getString("relay_host", null) ?: BuildConfig.EMBER_RELAY_HOST)
        private set

    // Sending
    var message by mutableStateOf("")
    var options by mutableStateOf(SendOptions())
    var fileName by mutableStateOf("")
    var staged by mutableStateOf<PreparedFileSend?>(null)
        private set
    var stagedPreview by mutableStateOf<ImageBitmap?>(null)
        private set
    var picture by mutableStateOf<android.graphics.Bitmap?>(null)
        private set
    var preparation by mutableStateOf(Preparation())
        private set
    var created by mutableStateOf<CreatedLink?>(null)
        private set
    var ticketPrinted by mutableStateOf(false)
    var sent by mutableStateOf(store.read(clock()))
        private set
    var openReceipt by mutableStateOf<String?>(null)
        private set
    private val previews = mutableMapOf<String, ImageBitmap>()

    // Receiving
    var link by mutableStateOf("")
        private set
    var linkInfo by mutableStateOf<DropLinkInfo?>(null)
        private set
    var linkPassphrase by mutableStateOf("")
    var found by mutableStateOf<PreparedFileReceive?>(null)
        private set
    var receivedText by mutableStateOf<String?>(null)
        private set
    var receivedFile by mutableStateOf<VerifiedFileReceive?>(null)
        private set
    var receivedPreview by mutableStateOf<ImageBitmap?>(null)
        private set
    var saved by mutableStateOf(false)
        private set
    var blocked by mutableStateOf(DropBlocklist.read(context))
        private set

    val linkIsBroken get() = link.isNotBlank() && linkInfo == null
    val linkIsBlocked get() = linkInfo?.let { DropBlocklist.key(it.host, it.blobId) in blocked } == true
    val hasUnsavedFile get() = receivedFile != null && !saved

    init {
        worker.execute {
            context.cacheDir.listFiles().orEmpty()
                .filter { it.isFile && (it.name.startsWith("ember-verified-") || it.name.startsWith("ember-send-")) }
                .forEach(FileDropTransfer::wipeAndDelete)
        }
    }

    fun tick() {
        now = clock()
        sent = store.read(now)
    }

    fun close() {
        worker.shutdownNow()
        found?.close()
        receivedFile?.close()
        staged?.close()
    }

    fun acceptTerms() {
        preferences.edit().putBoolean("terms_accepted_v1", true).apply()
        termsAccepted = true
    }

    fun say(text: Int) {
        notice = Notice(resources.getString(text))
    }

    fun fail(text: Int) {
        notice = Notice(resources.getString(text), Notice.Kind.Error)
    }

    fun go(next: Place) {
        notice = null
        place = next
        when (next) {
            Place.Send -> tab = Tab.Send
            Place.Receive -> tab = Tab.Receive
            Place.Activity -> tab = Tab.Activity
            else -> Unit
        }
    }

    fun select(next: Tab) = go(
        when (next) {
            Tab.Send -> Place.Send
            Tab.Receive -> Place.Receive
            Tab.Activity -> Place.Activity
        },
    )

    fun back() {
        if (busy) return
        when (place) {
            Place.Relay, Place.Privacy, Place.Terms, Place.Licences -> go(Place.Settings)
            Place.Prepare -> go(Place.Details)
            Place.Ticket -> {
                created = null
                go(Place.Send)
            }
            Place.Scan -> go(if (link.isBlank()) Place.Receive else Place.Link)
            Place.Found -> {
                clearReceived()
                go(Place.Link)
            }
            Place.Opened, Place.Link -> {
                clearReceived()
                changeLink("")
                go(Place.Receive)
            }
            else -> select(tab)
        }
    }

    // region Sending

    fun stage(uri: Uri) = run(R.string.busy_reading, {
        val info = queryPickedFile(context, uri)
        val input = context.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("Could not open the file")
        input.use {
            FileDropTransfer.prepareForSend(input = it, name = info.name, mime = info.mime, size = info.size, cacheDir = context.cacheDir)
        }.let { file -> file to file.picture(PREVIEW_SIDE) }
    }) { (file, preview) ->
        clearStaged()
        setStaged(file, preview)
        go(Place.Send)
    }

    private fun setStaged(file: PreparedFileSend, preview: android.graphics.Bitmap?) {
        staged = file
        fileName = file.name.safeSuggestedFileName()
        stagedPreview = preview?.asImageBitmap()
    }

    fun clearStaged() {
        staged?.close()
        staged = null
        stagedPreview = null
        picture = null
        preparation = Preparation()
        fileName = ""
    }

    /** Opens Cover and Stamp. The picture picked first is kept, so changes can be undone later. */
    fun prepare() {
        if (picture != null) return go(Place.Prepare)
        val file = staged ?: return
        run(R.string.busy_reading, { file.picture(ImagePreparer.MAX_SIDE) ?: throw IllegalArgumentException("Not a picture") }) {
            picture = it
            go(Place.Prepare)
        }
    }

    fun usePreparation(next: Preparation) {
        val source = picture ?: return
        run(R.string.busy_copy, {
            val copy = ImagePreparer.render(source, next.covers, next.stamp)
            val bytes = ImagePreparer.toJpeg(copy)
            // The original name often says what the picture was meant to hide.
            val file = FileDropTransfer.prepareForSend(
                input = ByteArrayInputStream(bytes), name = resources.getString(R.string.prepared_name), mime = "image/jpeg",
                size = bytes.size.toLong(), cacheDir = context.cacheDir,
            )
            file to file.picture(PREVIEW_SIDE)
        }) { (file, preview) ->
            staged?.close()
            setStaged(file, preview)
            preparation = next
            go(Place.Details)
        }
    }

    fun sendMessage() {
        val text = message
        send(resources.getString(R.string.message_name), text.toByteArray().size.toLong(), isFile = false) { host, chosen, onCreated ->
            TextDropTransfer.send(host, text, chosen.passphraseOrNull, chosen.opensOnce, chosen.ttlSeconds, onCreated, ::progress)
        }
    }

    fun sendFile() {
        val file = staged ?: return
        val name = fileName.trim().safeSuggestedFileName()
        send(name, file.size, isFile = true) { host, chosen, onCreated ->
            FileInputStream(file.file).use { input ->
                FileDropTransfer.send(
                    relayHost = host, input = input, name = name, mime = file.mime, size = file.size,
                    passphrase = chosen.passphraseOrNull, burn = chosen.opensOnce, ttlSeconds = chosen.ttlSeconds,
                    onCreated = onCreated, onProgress = ::progress,
                )
            }
        }
    }

    private fun send(name: String, size: Long, isFile: Boolean, upload: (String, SendOptions, (CreatedBlob) -> Unit) -> String) {
        val host = relayHost.trim()
        // The build ships with a placeholder until a real relay is configured.
        if (host.isBlank() || host.endsWith(".invalid")) return fail(R.string.relay_missing)
        val chosen = options
        run(R.string.busy_working, {
            var blob: CreatedBlob? = null
            val link = upload(host, chosen) { blob = it }
            val made = checkNotNull(blob)
            CreatedLink(
                link, chosen.passphraseOrNull,
                SentDrop(
                    host, made.id, made.deleteToken, made.expiresAt.toLong(), chosen.opensOnce, isFile, name, size, chosen.ttlSeconds,
                    DropReceipt(DropState.Waiting),
                ),
                chosen.minutes,
            )
        }) { result ->
            stagedPreview?.let { previews[result.drop.blobId] = it }
            sent = store.add(result.drop, clock())
            created = result
            ticketPrinted = false
            message = ""
            clearStaged()
            options = SendOptions()
            go(Place.Ticket)
        }
    }

    // endregion
    // region Activity

    fun checkAll() {
        val waiting = store.read(clock()).filterNot { it.receiptAt(clock()).state.isOver }
        if (waiting.isEmpty()) return tick()
        run(R.string.busy_checking, { waiting.associate { it.blobId to SentDrops.check(it) } }, ::received)
    }

    fun check(id: String) {
        val drop = sent.firstOrNull { it.blobId == id } ?: return
        run(R.string.busy_checking, { mapOf(id to SentDrops.check(drop)) }, ::received)
    }

    private fun received(receipts: Map<String, DropReceipt>) {
        sent = store.update(receipts, clock())
        if (receipts.values.any { it.state == DropState.NotChecked }) fail(R.string.check_failed)
    }

    fun show(id: String) {
        openReceipt = id
        go(Place.Receipt)
    }

    fun takeBack(id: String) {
        val drop = sent.firstOrNull { it.blobId == id } ?: return
        run(R.string.busy_working, { SentDrops.takeBack(drop, clock()) }) { receipt ->
            sent = store.update(mapOf(id to receipt), clock())
            if (receipt.state != DropState.Revoked) fail(R.string.take_back_late)
        }
    }

    fun forget(id: String) {
        sent = store.remove(id, clock())
        previews.remove(id)
        go(Place.Activity)
    }

    fun transfers(): List<UiTransfer> = sent.map { drop ->
        val receipt = drop.receiptAt(now)
        UiTransfer(
            id = drop.blobId,
            name = drop.name.ifBlank { resources.getString(if (drop.isFile) R.string.file_name else R.string.message_name) },
            facts = facts(if (drop.isFile) 1 else 0, drop.size),
            state = receipt.state,
            opensOnce = drop.opensOnce,
            left = timeLeftText(resources, drop.expiresAt, now),
            fractionLeft = if (drop.limitSeconds > 0) (drop.expiresAt - now) / drop.limitSeconds.toFloat() else 1f,
            endedAt = receipt.endedAt?.let(::timeOfDay),
            until = timeOfDay(drop.expiresAt),
            preview = previews[drop.blobId],
        )
    }

    // endregion
    // region Receiving

    fun changeLink(next: String) {
        link = next
        linkInfo = next.trim().takeIf(String::isNotEmpty)?.let { runCatching { inspectLink(it) }.getOrNull() }
        linkPassphrase = ""
        if (notice?.kind == Notice.Kind.Error) notice = null
    }

    fun openLink(next: String) {
        clearReceived()
        changeLink(next)
        go(Place.Link)
    }

    fun checkLink() {
        val target = link
        val passphrase = linkPassphrase.takeIf { linkInfo?.passphraseProtected == true }
        run(R.string.busy_checking, { FileDropTransfer.prepareReceive(target, passphrase) }) {
            clearReceived()
            found = it
            linkPassphrase = ""
            go(Place.Found)
        }
    }

    fun openFound() {
        val selected = found ?: return
        run(R.string.busy_opening, {
            val drop = DropReceiver.open(selected, context.cacheDir, ::progress)
            drop to (drop as? ReceivedDrop.SavedFile)?.file?.file?.let { ImagePreparer.decodeFile(it, PREVIEW_SIDE) }
        }) { (drop, preview) ->
            when (drop) {
                is ReceivedDrop.Text -> receivedText = drop.text
                is ReceivedDrop.SavedFile -> receivedFile = drop.file
            }
            receivedPreview = preview?.asImageBitmap()
            go(Place.Opened)
        }
    }

    fun save(uri: Uri?) {
        val file = receivedFile ?: return
        // Keep the file: a transfer that opens once cannot be downloaded again.
        if (uri == null) return say(R.string.not_saved)
        run(R.string.busy_saving, {
            val output = context.contentResolver.openOutputStream(uri, "w") ?: throw IllegalStateException("Could not open the destination")
            output.use { sink -> FileInputStream(file.file).use { source -> copyAndWipe(source, sink) } }
        }) {
            FileDropTransfer.wipeAndDelete(file.file)
            saved = true
        }
    }

    fun receivedUi(): UiFile? = receivedFile?.let {
        UiFile("received", it.metadata.name.safeSuggestedFileName(), size(it.metadata.size.toLong()), receivedPreview)
    }

    /** Wipes everything about the transfer being received. */
    private fun clearReceived() {
        found?.close()
        found = null
        receivedFile?.close()
        receivedFile = null
        receivedText = null
        receivedPreview = null
        saved = false
    }

    fun setBlocked(isBlocked: Boolean) {
        val info = linkInfo ?: return
        blocked = DropBlocklist.update(context, blocked, DropBlocklist.key(info.host, info.blobId), isBlocked)
        if (isBlocked) {
            clearReceived()
            changeLink("")
            go(Place.Receive)
        }
        say(if (isBlocked) R.string.blocked_done else R.string.unblocked_done)
    }

    internal fun report(pending: PendingReport) = run(R.string.busy_working, {
        RelayClient.fromRelayHost(pending.host).submitReport(
            blobId = pending.targetId, targetType = pending.targetType, reason = pending.reason, notes = pending.notes,
            content = pending.content, linkKey = pending.linkKey,
        )
    }) { receipt -> notice = Notice(resources.getString(R.string.report_done, receipt.id)) }

    // endregion

    fun incoming(share: IncomingShare) {
        when (share) {
            is IncomingShare.Link -> openLink(share.link)
            is IncomingShare.Message -> {
                message = share.text
                go(Place.Message)
            }
            is IncomingShare.SharedFile -> stage(share.uri)
        }
    }

    fun setRelay(host: String) {
        relayHost = host
        preferences.edit().putString("relay_host", host).apply()
        go(Place.Settings)
    }

    fun runVectors() = run(R.string.busy_working, { SharedVectorRunner.run(context) }) { count ->
        notice = Notice(resources.getString(R.string.status_vectors_passed, count))
    }

    fun size(bytes: Long): String = Formatter.formatShortFileSize(context, bytes).replace(" ", "\u00a0")

    fun facts(files: Int, bytes: Long): String = when (files) {
        0 -> size(bytes)
        else -> resources.getQuantityString(R.plurals.files_and_size, files, files, size(bytes))
    }

    fun timeOfDay(seconds: Long): String = DateFormat.getTimeFormat(context).format(Date(seconds * 1_000))

    private fun progress(stage: String) {
        main.post { if (busy) notice = Notice(progressMessage(resources, stage), Notice.Kind.Busy) }
    }

    private fun <T> run(label: Int, work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        notice = Notice(resources.getString(label), Notice.Kind.Busy)
        worker.execute {
            val result = runCatching(work)
            main.post {
                busy = false
                notice = null
                now = clock()
                result.fold(done) { notice = Notice(transferErrorMessage(resources, it), Notice.Kind.Error) }
            }
        }
    }

    private companion object {
        const val PREVIEW_SIDE = 720

        fun clock() = System.currentTimeMillis() / 1_000

        fun PreparedFileSend.picture(side: Int) = if (mime.startsWith("image/")) ImagePreparer.decodeFile(file, side) else null
    }
}
