package com.ember.mobile

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.ember.mobile.core.DropLinkInfo
import com.ember.mobile.core.inspectLink
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Tab
import com.ember.mobile.ui.screens.Preparation
import com.ember.mobile.ui.screens.PrepareEditor
import com.ember.mobile.ui.screens.SendOptions
import com.ember.mobile.ui.screens.UiFile
import com.ember.mobile.ui.screens.UiTransfer
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Where the user is. The tab screens come first; the others open on top of one. */
enum class Place { Send, Receive, Activity, Settings, Relay, Privacy, Terms, Licences, Message, Details, Prepare, Ticket, Link, Scan, Found, Opened, Receipt }

/** The link after sending. It holds the key, so it stays in memory and is never saved. */
class CreatedLink(val link: String, val passphrase: String?, val drop: SentDrop, val minutes: Int)

/** A file waiting to be sent: a cleaned private copy, never the original. */
class StagedFile(val file: PreparedFileSend, val preview: ImageBitmap?, val prepared: Boolean = false) {
    val id: String get() = file.file.name
    val isPicture: Boolean get() = file.mime.startsWith("image/")
}

/** A verified file that was received. Its private copy is wiped once it has been saved. */
class ReceivedItem(val file: VerifiedFileReceive, val preview: ImageBitmap?, val saved: Boolean = false) {
    val id: String get() = file.file.name
}

/** Runs the real app: every transfer here goes through the relay and the Rust core. */
class EmberController(
    private val context: Context,
    /** Tests put a local relay here. The app always uses HTTPS. */
    private val relayFor: (String) -> RelayClient = RelayClient::fromRelayHost,
) {
    private val worker = Executors.newSingleThreadExecutor()

    /** Asks for receipts, so that a long upload does not hold them up. */
    private val checker = Executors.newSingleThreadExecutor()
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
    var staged by mutableStateOf(emptyList<StagedFile>())
        private set
    private var named = false

    /** The picture on the Cover and Stamp screen, and which staged file it belongs to. */
    var picture by mutableStateOf<Picture?>(null)
        private set
    private var pictureOf: String? = null
    var preparation by mutableStateOf(Preparation())
        private set

    /** Lives here, so that turning the phone does not lose the covers. */
    var editor by mutableStateOf(PrepareEditor())
        private set
    var created by mutableStateOf<CreatedLink?>(null)
        private set
    var ticketPrinted by mutableStateOf(false)
    var sent by mutableStateOf(store.read(clock()))
        private set
    var openReceipt by mutableStateOf<String?>(null)
        private set
    private val previews = mutableMapOf<String, ImageBitmap?>()

    /** An upload that was interrupted, or is running. The key says which choices it belongs to. */
    @Volatile private var upload: Upload? = null
    private var uploadKey: Any? = null
    var uploading by mutableStateOf(false)
        private set
    var uploadStopped by mutableStateOf(false)
        private set
    private var refreshing = false
    private var unreachable = false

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
    var received by mutableStateOf(emptyList<ReceivedItem>())
        private set
    var receivedTitle by mutableStateOf<String?>(null)
        private set
    var blocked by mutableStateOf(DropBlocklist.read(context))
        private set

    val linkIsBroken get() = link.isNotBlank() && linkInfo == null
    val linkIsBlocked get() = linkInfo?.let { DropBlocklist.key(it.host, it.blobId) in blocked } == true
    val hasUnsavedFile get() = received.any { !it.saved }

    init {
        // Only what an earlier run left behind: another Ember window may be using its files.
        if (tidied.compareAndSet(false, true)) worker.execute {
            context.cacheDir.listFiles().orEmpty()
                .filter { it.isFile && (it.name.startsWith("ember-verified-") || it.name.startsWith("ember-send-")) }
                .forEach(FileDropTransfer::wipeAndDelete)
        }
        store.plan()
    }

    fun tick() {
        now = clock()
        sent = store.read(now)
    }

    fun close() {
        worker.shutdownNow()
        checker.shutdownNow()
        upload?.close()
        found?.close()
        received.forEach { it.file.close() }
        staged.forEach { it.file.close() }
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

    /** Adds files to the folder. Files that cannot be added are named, and the others stay. */
    fun stage(uris: List<Uri>) {
        val present = staged
        val used = present.sumOf { it.file.size }
        run(R.string.busy_reading, {
            val added = mutableListOf<StagedFile>()
            val problems = mutableListOf<String>()
            var total = used
            for (uri in uris) {
                val name = runCatching { fileNameOf(context, uri) }.getOrNull() ?: resources.getString(R.string.file_name)
                if (present.size + added.size >= MAX_FILES) {
                    problems += resources.getString(R.string.not_added_count, name, MAX_FILES)
                    continue
                }
                try {
                    val info = queryPickedFile(context, uri)
                    // One file may use the whole limit. Several need a little of it for their names.
                    if (total + info.size > if (total == 0L) MAX_SINGLE_BYTES else MAX_TOTAL_BYTES) throw TransferTooLarge()
                    val input = context.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("Could not open the file")
                    val file = input.use {
                        FileDropTransfer.prepareForSend(input = it, name = info.name, mime = info.mime, size = info.size, cacheDir = context.cacheDir)
                    }
                    total += file.size
                    added += StagedFile(file, file.picture(if (uris.size + present.size > 1) SMALL_PREVIEW_SIDE else PREVIEW_SIDE)?.asImageBitmap())
                } catch (error: Exception) {
                    problems += resources.getString(
                        when (error) {
                            is TransferTooLarge -> R.string.not_added_large
                            is UnknownFileSize -> R.string.not_added_size
                            else -> R.string.not_added_unreadable
                        },
                        name,
                    )
                }
            }
            added to problems
        }) { (added, problems) ->
            dropUpload()
            staged = present + added
            if (!named) fileName = defaultName()
            if (place != Place.Send) go(Place.Send)
            if (problems.isNotEmpty()) {
                val shown = problems.take(2).joinToString(" ")
                val more = problems.size - 2
                notice = Notice(
                    if (more > 0) "$shown ${resources.getQuantityString(R.plurals.not_added_more, more, more)}" else shown, Notice.Kind.Error,
                )
            }
        }
    }

    private fun defaultName(): String = when (staged.size) {
        0 -> ""
        1 -> staged.single().file.name.safeSuggestedFileName()
        else -> resources.getString(R.string.default_title)
    }

    fun rename(name: String) {
        fileName = name
        named = true
        dropUpload()
    }

    fun choose(next: SendOptions) {
        options = next
        dropUpload()
    }

    fun unstage(id: String) {
        dropUpload()
        staged.filter { it.id == id }.forEach { it.file.close() }
        staged = staged.filterNot { it.id == id }
        if (pictureOf == id) forgetPicture()
        if (staged.isEmpty()) {
            clearStaged()
            go(Place.Send)
        } else if (!named) {
            fileName = defaultName()
        }
    }

    fun clearStaged() {
        dropUpload()
        staged.forEach { it.file.close() }
        staged = emptyList()
        named = false
        fileName = ""
        forgetPicture()
    }

    private fun forgetPicture() {
        picture = null
        pictureOf = null
        preparation = Preparation()
        editor = PrepareEditor()
    }

    /** Opens Cover and Stamp. The last picture opened is kept, so changes can be undone later. */
    fun prepare(id: String) {
        if (picture != null && pictureOf == id) {
            editor = PrepareEditor(preparation)
            return go(Place.Prepare)
        }
        val item = staged.firstOrNull { it.id == id } ?: return
        run(R.string.busy_reading, { ImagePreparer.open(item.file.file).takeIf { item.isPicture } ?: throw IllegalArgumentException("Not a picture") }) {
            forgetPicture()
            picture = it
            pictureOf = id
            go(Place.Prepare)
        }
    }

    fun usePreparation(next: Preparation) {
        val source = picture ?: return
        val id = pictureOf ?: return
        run(R.string.busy_copy, {
            val copy = ImagePreparer.render(source, next.covers, next.stamp)
            val bytes = ImagePreparer.toJpeg(copy)
            // The original name often says what the picture was meant to hide.
            val file = FileDropTransfer.prepareForSend(
                input = ByteArrayInputStream(bytes), name = resources.getString(R.string.prepared_name), mime = "image/jpeg",
                size = bytes.size.toLong(), cacheDir = context.cacheDir,
            )
            StagedFile(file, file.picture(PREVIEW_SIDE)?.asImageBitmap(), prepared = true)
        }) { made ->
            dropUpload()
            staged = staged.map { item -> if (item.id == id) made.also { item.file.close() } else item }
            pictureOf = made.id
            // A name chosen before may describe what is covered now, if it came from the file.
            if (!named) fileName = defaultName()
            preparation = next
            go(Place.Details)
        }
    }

    fun sendMessage() {
        val text = message
        val host = relay() ?: return
        val chosen = options
        run(R.string.busy_working, {
            var blob: CreatedBlob? = null
            val link = TextDropTransfer.sendWithRelay(
                host, text, chosen.passphraseOrNull, chosen.opensOnce, chosen.ttlSeconds, relayFor(host),
                onProgress = ::progress, onCreated = { blob = it },
            )
            created(host, link, checkNotNull(blob), chosen, resources.getString(R.string.message_name), text.toByteArray().size.toLong(), 0)
        }) { printTicket(it, null) }
    }

    /** Sends everything in the folder, or goes on with an upload that was interrupted. */
    fun sendFiles() {
        val items = staged
        if (items.isEmpty()) return
        val host = relay() ?: return
        val chosen = options
        val name = fileName.trim().safeSuggestedFileName()
        val key = listOf(host, name, chosen, items.map { it.id })
        val started = upload?.takeIf { uploadKey == key }
        if (started == null) dropUpload()
        uploading = true
        uploadStopped = false
        run(
            R.string.busy_working,
            {
                val current = started ?: Upload(
                    host, UploadContent.of(items.map { it.file }, name), chosen.passphraseOrNull, chosen.opensOnce, chosen.ttlSeconds, relayFor(host),
                ).also { upload = it }
                val link = current.run(::progress)
                created(host, link, checkNotNull(current.created), chosen, name, items.sumOf { it.file.size }, items.size)
            },
            failed = { error ->
                uploading = false
                val cancelled = upload?.cancelled == true
                if (mayPass(error) && !cancelled) {
                    uploadKey = key
                    uploadStopped = true
                    val busy = error is RelayHttpException && error.status == 429
                    notice = Notice(if (busy) transferErrorMessage(resources, error) else resources.getString(R.string.upload_stopped), Notice.Kind.Error)
                    true
                } else {
                    dropUpload()
                    // The relay keeps unfinished uploads for an hour.
                    val expired = started != null && error is RelayHttpException && error.status in listOf(404, 410)
                    if (expired) fail(R.string.upload_expired)
                    // Cancelling is not a problem to report.
                    expired || cancelled
                }
            },
        ) { made ->
            uploading = false
            upload?.close()
            upload = null
            uploadKey = null
            printTicket(made, items.firstNotNullOfOrNull { it.preview })
        }
    }

    fun cancelUpload() {
        upload?.cancel()
        notice = Notice(resources.getString(R.string.upload_cancelling), Notice.Kind.Busy)
    }

    /** Forgets an unfinished upload, and asks the relay to delete what has arrived. */
    private fun dropUpload() {
        val old = upload ?: return
        upload = null
        uploadKey = null
        uploadStopped = false
        checker.execute { old.discard() }
    }

    private fun relay(): String? {
        val host = relayHost.trim()
        // The build ships with a placeholder until a real relay is configured.
        if (host.isNotBlank() && !host.endsWith(".invalid")) return host
        fail(R.string.relay_missing)
        return null
    }

    private fun created(host: String, link: String, blob: CreatedBlob, chosen: SendOptions, name: String, size: Long, files: Int) = CreatedLink(
        link, chosen.passphraseOrNull,
        SentDrop(
            host, blob.id, blob.deleteToken, blob.expiresAt.toLong(), chosen.opensOnce, files > 0, name, size, chosen.ttlSeconds,
            DropReceipt(DropState.Waiting), files, clock(),
        ),
        chosen.minutes,
    )

    private fun printTicket(result: CreatedLink, preview: ImageBitmap?) {
        previews[result.drop.blobId] = preview
        sent = store.add(result.drop, clock())
        // After its entry, because pictures without one are removed.
        preview?.let { checker.execute { store.previews.add(result.drop.blobId, it.asAndroidBitmap()) } }
        created = result
        ticketPrinted = false
        message = ""
        clearStaged()
        options = SendOptions()
        go(Place.Ticket)
    }

    // endregion
    // region Activity

    /**
     * Asks about every transfer without a final answer, quietly: no notice, and a relay that
     * does not answer changes nothing. That includes transfers whose time is up, because an
     * opening confirmed just before the end is still news.
     */
    fun refresh() {
        if (refreshing || !termsAccepted) return
        val open = store.read(clock()).filterNot { it.receipt.state.isOver }
        if (open.isEmpty()) return
        refreshing = true
        runCatching {
            checker.execute {
                val answers = open.associate { it.blobId to SentDrops.check(it, relayFor(it.host)) }
                main.post {
                    refreshing = false
                    unreachable = answers.values.all { it.state == DropState.NotChecked }
                    sent = store.update(answers, clock())
                    now = clock()
                }
            }
        }.onFailure { refreshing = false }
    }

    /** Often while someone watches a receipt, seldom otherwise, and patiently when nobody answers. */
    val refreshAfterMillis: Long get() = if (unreachable) 60_000 else if (place == Place.Receipt) 8_000 else 30_000

    fun checkAll() {
        val waiting = store.read(clock()).filterNot { it.receipt.state.isOver }
        if (waiting.isEmpty()) return tick()
        run(R.string.busy_checking, { waiting.associate { it.blobId to SentDrops.check(it, relayFor(it.host)) } }) { answered(it) }
    }

    fun check(id: String) {
        val drop = sent.firstOrNull { it.blobId == id } ?: return
        run(R.string.busy_checking, { mapOf(id to SentDrops.check(drop, relayFor(drop.host))) }) { answered(it) }
    }

    private fun answered(receipts: Map<String, DropReceipt>) {
        sent = store.update(receipts, clock())
        if (receipts.values.any { it.state == DropState.NotChecked }) fail(R.string.check_failed)
    }

    fun show(id: String) {
        openReceipt = id
        go(Place.Receipt)
    }

    fun takeBack(id: String) {
        val drop = sent.firstOrNull { it.blobId == id } ?: return
        run(R.string.busy_working, { SentDrops.takeBack(drop, clock(), relayFor(drop.host)) }) { receipt ->
            sent = store.update(mapOf(id to receipt), clock())
            when (receipt.state) {
                DropState.Revoked -> Unit
                DropState.Opened -> fail(R.string.take_back_late_opened)
                DropState.Expired, DropState.OpeningLapsed, DropState.Removed -> fail(R.string.take_back_late_deleted)
                else -> fail(R.string.take_back_late)
            }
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
            facts = facts(drop.files, drop.size),
            state = receipt.state,
            opensOnce = drop.opensOnce,
            left = timeLeftText(resources, drop.expiresAt, now),
            fractionLeft = if (drop.limitSeconds > 0) (drop.expiresAt - now) / drop.limitSeconds.toFloat() else 1f,
            endedAt = receipt.endedAt?.let(::timeOfDay),
            until = timeOfDay(drop.expiresAt),
            preview = if (receipt.state.isOver) {
                previews.remove(drop.blobId)
                null
            } else {
                previews.getOrPut(drop.blobId) { store.previews.find(drop.blobId)?.asImageBitmap() }
            },
            openingStarted = receipt.openingStarted,
            confirmed = receipt.confirmed,
            checkedAt = drop.checkedAt?.let(::timeOfDay),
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
        run(R.string.busy_checking, { FileDropTransfer.prepareReceive(target, passphrase, relayFor) }) {
            clearReceived()
            found = it
            linkPassphrase = ""
            go(Place.Found)
        }
    }

    fun openFound() {
        val selected = found ?: return
        run(R.string.busy_opening, {
            when (val drop = DropReceiver.open(selected, context.cacheDir, ::progress)) {
                is ReceivedDrop.Text -> Triple(drop.text, null, emptyList())
                is ReceivedDrop.SavedFile -> Triple(null, null, listOf(received(drop.file, PREVIEW_SIDE)))
                is ReceivedDrop.Bundle -> Triple(null, drop.title, drop.files.map { received(it, SMALL_PREVIEW_SIDE) })
            }
        }, failed = { error ->
            val canGoOn = mayPass(error) && selected.download != null
            if (canGoOn) fail(if (selected.metadata.burn) R.string.download_stopped_once else R.string.download_stopped)
            canGoOn
        }) { (text, title, files) ->
            receivedText = text
            receivedTitle = title
            received = files
            go(Place.Opened)
        }
    }

    private fun received(file: VerifiedFileReceive, side: Int) = ReceivedItem(file, ImagePreparer.decodeFile(file.file, side)?.asImageBitmap())

    fun save(id: String, uri: Uri?) {
        val item = received.firstOrNull { it.id == id && !it.saved } ?: return
        // Keep the file: a transfer that opens once cannot be downloaded again.
        if (uri == null) return say(R.string.not_saved)
        run(R.string.busy_saving, { write(item, uri) }) { markSaved(setOf(id)) }
    }

    /** Saves all files into a folder. Those that could not be saved stay, to be tried again. */
    fun saveAll(folder: Uri?) {
        val waiting = received.filterNot { it.saved }
        if (folder == null) return say(R.string.not_saved)
        run(R.string.busy_saving, {
            val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            waiting.filter { item ->
                runCatching {
                    val mime = item.file.metadata.mime
                    val target = checkNotNull(DocumentsContract.createDocument(context.contentResolver, parent, mime, item.file.metadata.name))
                    try {
                        write(item, target)
                    } catch (error: Exception) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
                        throw error
                    }
                }.isSuccess
            }.map { it.id }.toSet()
        }) { done ->
            markSaved(done)
            val failed = waiting.size - done.size
            if (failed > 0) {
                notice = Notice(resources.getQuantityString(R.plurals.not_all_saved, failed, failed, waiting.size), Notice.Kind.Error)
            }
        }
    }

    private fun write(item: ReceivedItem, uri: Uri) {
        val output = context.contentResolver.openOutputStream(uri, "w") ?: throw IllegalStateException("Could not open the destination")
        output.use { sink -> FileInputStream(item.file.file).use { source -> copyAndWipe(source, sink) } }
        FileDropTransfer.wipeAndDelete(item.file.file)
    }

    private fun markSaved(ids: Set<String>) {
        received = received.map { if (it.id in ids) ReceivedItem(it.file, it.preview, saved = true) else it }
    }

    fun receivedUi(): List<UiFile> = received.map {
        UiFile(it.id, it.file.metadata.name.safeSuggestedFileName(), size(it.file.metadata.size.toLong()), it.preview, saved = it.saved)
    }

    /** Wipes everything about the transfer being received. */
    private fun clearReceived() {
        found?.close()
        found = null
        received.forEach { it.file.close() }
        received = emptyList()
        receivedTitle = null
        receivedText = null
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
        relayFor(pending.host).submitReport(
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
            is IncomingShare.SharedFiles -> stage(share.uris)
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
        main.post { if (busy) notice = Notice(progressMessage(resources, stage), Notice.Kind.Busy, progressFraction(stage)) }
    }

    /** [failed] returns true when it has dealt with the error itself. */
    private fun <T> run(label: Int, work: () -> T, failed: (Throwable) -> Boolean = { false }, done: (T) -> Unit) {
        if (busy) return
        busy = true
        notice = Notice(resources.getString(label), Notice.Kind.Busy)
        worker.execute {
            val result = runCatching(work)
            main.post {
                busy = false
                notice = null
                now = clock()
                result.fold(done) { error ->
                    if (!failed(error)) notice = Notice(transferErrorMessage(resources, error), Notice.Kind.Error)
                }
            }
        }
    }

    private companion object {
        /** Once for as long as Ember runs. */
        val tidied = AtomicBoolean()

        const val PREVIEW_SIDE = 720

        /** For several files at once, on phones with little memory. */
        const val SMALL_PREVIEW_SIDE = 360

        const val MAX_FILES = 20

        const val MAX_SINGLE_BYTES = 50L * 1024 * 1024
        const val MAX_TOTAL_BYTES = MAX_SINGLE_BYTES - 16 * 1024

        fun clock() = System.currentTimeMillis() / 1_000

        fun PreparedFileSend.picture(side: Int) = if (mime.startsWith("image/")) ImagePreparer.decodeFile(file, side) else null
    }
}
