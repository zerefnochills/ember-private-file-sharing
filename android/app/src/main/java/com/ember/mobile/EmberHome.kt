package com.ember.mobile

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ember.mobile.core.EmberCrypto
import com.ember.mobile.core.inspectLink
import java.io.FileInputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.delay

private enum class Screen { Home, Message, File, Sent, SentList, Link, Scan, Drop, Opened }

/** The link shown after sending. It holds the key, so it stays in memory only. */
private data class SentLink(val link: String, val passphrase: String?, val drop: SentDrop)

private fun nowSeconds(): Long = System.currentTimeMillis() / 1_000

/** The build ships with a placeholder relay until a real one is configured. */
private fun isUsableRelay(host: String): Boolean = host.isNotBlank() && !host.trim().endsWith(".invalid")

@Composable
fun EmberHome(incoming: IncomingShare?, onIncomingHandled: () -> Unit = {}, onShareLink: (String) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val preferences = remember(context) { context.getSharedPreferences("ember_app", Context.MODE_PRIVATE) }
    val sentDrops = remember(context) { SentDrops(context) }

    var screen by remember { mutableStateOf(Screen.Home) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(nowSeconds()) }
    var termsAccepted by remember { mutableStateOf(preferences.getBoolean("terms_accepted_v1", false)) }
    var relayHost by remember {
        mutableStateOf(preferences.getString("relay_host", null) ?: BuildConfig.EMBER_RELAY_HOST)
    }

    // Sending
    var message by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(SendOptions()) }
    var pendingFile by remember { mutableStateOf<PreparedFileSend?>(null) }
    var sentLink by remember { mutableStateOf<SentLink?>(null) }
    var sentList by remember { mutableStateOf(sentDrops.read(nowSeconds())) }
    var sentStates by remember { mutableStateOf(emptyMap<String, DropReceipt>()) }

    // Receiving
    var receiveLink by remember { mutableStateOf("") }
    var receivePassphrase by remember { mutableStateOf("") }
    var prepared by remember { mutableStateOf<PreparedFileReceive?>(null) }
    var receivedText by remember { mutableStateOf<String?>(null) }
    var verifiedFile by remember { mutableStateOf<VerifiedFileReceive?>(null) }
    var fileSaved by remember { mutableStateOf(false) }
    var blockedDropKeys by remember { mutableStateOf(DropBlocklist.read(context)) }

    // Chat
    var activeThread by remember { mutableStateOf<ThreadCoordinator?>(null) }
    var activeThreadLink by remember { mutableStateOf("") }
    var threadUiState by remember { mutableStateOf(ThreadUiState()) }

    // Dialogs
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var showRelayDialog by remember { mutableStateOf(false) }
    var showBurnConfirmation by remember { mutableStateOf(false) }
    var showLeaveFile by remember { mutableStateOf(false) }
    var showBlockConfirmation by remember { mutableStateOf(false) }
    var takingBack by remember { mutableStateOf<SentDrop?>(null) }
    var reportDraft by remember { mutableStateOf<ReportDraft?>(null) }
    var pendingReport by remember { mutableStateOf<PendingReport?>(null) }

    val receiveInfo = remember(receiveLink) {
        receiveLink.trim().takeIf(String::isNotEmpty)?.let { runCatching { inspectLink(it) }.getOrNull() }
    }
    val receiveBlockKey = receiveInfo?.let { DropBlocklist.key(it.host, it.blobId) }
    val threadInfo = remember(activeThreadLink) {
        activeThreadLink.takeIf(String::isNotBlank)?.let { runCatching { inspectLink(it.trim()) }.getOrNull() }
    }
    val inThread = activeThread != null
    val reportInfo = if (inThread) threadInfo else receiveInfo

    fun showError(text: String) {
        notice = Notice(text, isError = true)
    }

    fun go(next: Screen) {
        notice = null
        screen = next
    }

    /** Wipes everything about the drop being received. */
    fun clearReceived() {
        prepared?.close()
        prepared = null
        verifiedFile?.close()
        verifiedFile = null
        receivedText = null
        fileSaved = false
        reportDraft = null
        pendingReport = null
    }

    fun openLink(link: String) {
        clearReceived()
        receiveLink = link
        receivePassphrase = ""
        go(Screen.Link)
    }

    fun goHome() {
        clearReceived()
        receiveLink = ""
        receivePassphrase = ""
        pendingFile?.close()
        pendingFile = null
        sentLink = null
        options = SendOptions()
        sentList = sentDrops.read(nowSeconds())
        go(Screen.Home)
    }

    fun <T> runTask(operation: () -> T, onSuccess: (T) -> Unit) {
        if (busy) return
        busy = true
        notice = Notice(resources.getString(R.string.status_working), busy = true)
        executor.execute {
            val result = runCatching(operation)
            mainHandler.post {
                busy = false
                notice = null
                now = nowSeconds()
                result.fold(onSuccess) { error -> showError(transferErrorMessage(resources, error)) }
            }
        }
    }

    fun reportProgress(stage: String) {
        mainHandler.post { if (busy) notice = Notice(progressMessage(resources, stage), busy = true) }
    }

    fun openContact() {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BuildConfig.EMBER_GRIEVANCE_EMAIL}"))
        runCatching { context.startActivity(intent) }
            .onFailure { showError(resources.getString(R.string.contact_email_unavailable)) }
    }

    fun prepareFile(uri: Uri) {
        runTask({
            val info = queryPickedFile(context, uri)
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException(resources.getString(R.string.error_open_selected_file))
            input.use {
                FileDropTransfer.prepareForSend(
                    input = it, name = info.name, mime = info.mime, size = info.size, cacheDir = context.cacheDir,
                )
            }
        }) { candidate ->
            pendingFile?.close()
            pendingFile = candidate
            go(Screen.File)
        }
    }

    fun send(isFile: Boolean, upload: (String, SendOptions, (CreatedBlob) -> Unit) -> String) {
        if (!isUsableRelay(relayHost)) {
            showError(resources.getString(R.string.relay_missing))
            return
        }
        val host = relayHost.trim()
        val chosen = options
        runTask({
            var created: CreatedBlob? = null
            val link = upload(host, chosen) { created = it }
            val blob = checkNotNull(created)
            SentLink(
                link, chosen.passphraseOrNull,
                SentDrop(host, blob.id, blob.deleteToken, blob.expiresAt.toLong(), chosen.opensOnce, isFile),
            )
        }) { sent ->
            sentList = sentDrops.add(sent.drop, nowSeconds())
            sentLink = sent
            message = ""
            pendingFile?.close()
            pendingFile = null
            options = SendOptions()
            go(Screen.Sent)
        }
    }

    fun refreshSent() {
        val drops = sentDrops.read(nowSeconds())
        sentList = drops
        if (drops.isEmpty()) return
        runTask({ drops.associate { it.blobId to SentDrops.check(it) } }) { states ->
            sentStates = states
            sentList = sentDrops.update(states, nowSeconds())
            if (states.values.any { it.state == DropState.NotChecked }) {
                showError(resources.getString(R.string.sent_check_failed))
            }
        }
    }

    fun takeBack(drop: SentDrop) {
        runTask({ SentDrops.takeBack(drop, nowSeconds()) }) { receipt ->
            sentList = sentDrops.update(mapOf(drop.blobId to receipt), nowSeconds())
            if (screen == Screen.Sent) goHome()
            notice = Notice(
                resources.getString(if (receipt.state == DropState.Revoked) R.string.take_back_done else R.string.take_back_too_late),
            )
        }
    }

    fun showThread(link: String, crypto: EmberCrypto, ownsCrypto: Boolean, role: ThreadRole) {
        if (activeThread != null) return
        threadUiState = ThreadUiState()
        activeThreadLink = link
        activeThread = ThreadCoordinator(
            crypto = crypto,
            ownsCrypto = ownsCrypto,
            relay = RelayClient.fromRelayHost(inspectLink(link.trim()).host),
            role = role,
        ) { next -> threadUiState = next }
    }

    fun closeThread() {
        activeThread?.close()
        activeThread = null
        activeThreadLink = ""
        threadUiState = ThreadUiState()
        notice = Notice(resources.getString(R.string.thread_closed))
    }

    val saveFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val verified = verifiedFile
        if (uri == null) {
            // Keep the file: a drop that opens once cannot be downloaded again.
            if (verified != null) notice = Notice(resources.getString(R.string.status_not_saved))
        } else if (verified != null) {
            runTask({
                val output = context.contentResolver.openOutputStream(uri, "w")
                    ?: throw IllegalStateException(resources.getString(R.string.error_open_destination))
                output.use { sink -> FileInputStream(verified.file).use { source -> copyAndWipe(source, sink) } }
            }) {
                verified.close()
                fileSaved = true
            }
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) prepareFile(uri)
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) go(Screen.Scan) else showError(resources.getString(R.string.camera_permission_denied))
    }

    fun scan() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            go(Screen.Scan)
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    fun openDrop() {
        val selected = prepared ?: return
        runTask({ DropReceiver.open(selected, context.cacheDir, ::reportProgress) }) { drop ->
            // `prepared` stays open until the user leaves, so they can still join the chat.
            when (drop) {
                is ReceivedDrop.Text -> receivedText = drop.text
                is ReceivedDrop.SavedFile -> verifiedFile = drop.file
            }
            go(Screen.Opened)
        }
    }

    LaunchedEffect(Unit) {
        executor.execute {
            context.cacheDir.listFiles().orEmpty()
                .filter { it.isFile && (it.name.startsWith("ember-verified-") || it.name.startsWith("ember-send-")) }
                .forEach(FileDropTransfer::wipeAndDelete)
        }
        while (true) {
            delay(20_000)
            now = nowSeconds()
        }
    }

    LaunchedEffect(incoming, termsAccepted) {
        if (incoming == null || !termsAccepted || busy) return@LaunchedEffect
        when (incoming) {
            is IncomingShare.Link -> openLink(incoming.link)
            is IncomingShare.Message -> {
                message = incoming.text
                go(Screen.Message)
            }
            is IncomingShare.SharedFile -> prepareFile(incoming.uri)
        }
        onIncomingHandled()
    }

    DisposableEffect(activeThread, lifecycleOwner) {
        val coordinator = activeThread ?: return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> coordinator.setVisible(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> coordinator.setVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        coordinator.setVisible(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            coordinator.close()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeThread?.close()
            executor.shutdownNow()
            prepared?.close()
            verifiedFile?.close()
            pendingFile?.close()
        }
    }

    fun back() {
        when {
            busy -> Unit
            screen == Screen.Opened && verifiedFile != null && !fileSaved -> showLeaveFile = true
            screen == Screen.Scan -> go(if (receiveLink.isBlank()) Screen.Home else Screen.Link)
            screen == Screen.Drop -> {
                clearReceived()
                go(Screen.Link)
            }
            else -> goHome()
        }
    }

    val startReport = { reportDraft = ReportDraft(resources.getString(R.string.default_report_reason)) }

    if (!termsAccepted) {
        TermsAcceptanceScreen(
            onAccept = {
                preferences.edit().putBoolean("terms_accepted_v1", true).apply()
                termsAccepted = true
            },
            onContact = ::openContact,
            onPrivacy = { showPrivacyPolicy = true },
        )
    } else if (inThread) {
        BackHandler { closeThread() }
        ThreadScreen(
            state = threadUiState,
            onSend = { activeThread?.send(it) },
            onClose = ::closeThread,
            onReport = startReport,
            onBlock = { showBlockConfirmation = true },
        )
    } else {
        BackHandler(enabled = screen != Screen.Home) { back() }
        when (screen) {
            Screen.Home -> HomeScreen(
                notice = notice,
                drops = sentList,
                nowSeconds = now,
                menu = {
                    HomeMenu(
                        onRelay = { showRelayDialog = true },
                        onPrivacy = { showPrivacyPolicy = true },
                        onContact = ::openContact,
                        onVectors = {
                            runTask({ SharedVectorRunner.run(context) }) { count ->
                                notice = Notice(resources.getString(R.string.status_vectors_passed, count))
                            }
                        },
                    )
                },
                enabled = !busy,
                onMessage = { go(Screen.Message) },
                onPhoto = { filePicker.launch(arrayOf("image/*", "video/*")) },
                onFile = { filePicker.launch(arrayOf("*/*")) },
                onScan = ::scan,
                onPaste = { openLink(emberLinkOnClipboard(context).orEmpty()) },
                onSentList = {
                    go(Screen.SentList)
                    refreshSent()
                },
            )
            Screen.Message -> MessageScreen(
                message = message,
                onMessage = { message = it },
                options = options,
                onOptions = { options = it },
                notice = notice,
                busy = busy,
                onBack = ::back,
                onSend = {
                    val text = message
                    send(isFile = false) { host, chosen, onCreated ->
                        TextDropTransfer.send(
                            host, text, chosen.passphraseOrNull, chosen.opensOnce, chosen.ttlSeconds, onCreated, ::reportProgress,
                        )
                    }
                },
            )
            Screen.File -> pendingFile?.let { file ->
                FileScreen(
                    name = file.name.safeSuggestedFileName(),
                    size = Formatter.formatShortFileSize(context, file.size),
                    hiddenDetails = metadataSummaryMessage(resources, file.summary),
                    detailsRemain = file.summary.requiresExplicitPassThrough,
                    options = options,
                    onOptions = { options = it },
                    notice = notice,
                    busy = busy,
                    onBack = ::back,
                    onSend = {
                        send(isFile = true) { host, chosen, onCreated ->
                            FileInputStream(file.file).use { input ->
                                FileDropTransfer.send(
                                    relayHost = host,
                                    input = input,
                                    name = file.name,
                                    mime = file.mime,
                                    size = file.size,
                                    passphrase = chosen.passphraseOrNull,
                                    burn = chosen.opensOnce,
                                    ttlSeconds = chosen.ttlSeconds,
                                    onCreated = onCreated,
                                    onProgress = ::reportProgress,
                                )
                            }
                        }
                    },
                )
            }
            Screen.Sent -> sentLink?.let { sent ->
                SentScreen(
                    link = sent.link,
                    opensOnce = sent.drop.opensOnce,
                    hours = hoursLeft(sent.drop.expiresAt, now),
                    timeLeft = timeLeft(sent.drop.expiresAt, now),
                    notice = notice,
                    busy = busy,
                    onBack = ::back,
                    onShare = { onShareLink(sent.link) },
                    onChat = {
                        runTask({ EmberCrypto.fromLink(sent.link, sent.passphrase) }) { crypto ->
                            showThread(sent.link, crypto, ownsCrypto = true, role = ThreadRole.Initiator)
                        }
                    },
                    onTakeBack = { takingBack = sent.drop },
                )
            }
            Screen.SentList -> SentListScreen(
                drops = sentList,
                nowSeconds = now,
                notice = notice,
                busy = busy,
                onBack = ::back,
                onRefresh = ::refreshSent,
                onTakeBack = { takingBack = it },
                onForget = { sentList = sentDrops.remove(it.blobId, nowSeconds()) },
            )
            Screen.Link -> LinkScreen(
                link = receiveLink,
                onLink = {
                    receiveLink = it
                    notice = null
                },
                linkIsBroken = receiveLink.isNotBlank() && receiveInfo == null,
                needsPassphrase = receiveInfo?.passphraseProtected == true,
                passphrase = receivePassphrase,
                onPassphrase = { receivePassphrase = it },
                blocked = receiveBlockKey in blockedDropKeys,
                onUnblock = {
                    receiveBlockKey?.let {
                        blockedDropKeys = DropBlocklist.update(context, blockedDropKeys, it, blocked = false)
                        notice = Notice(resources.getString(R.string.status_drop_unblocked))
                    }
                },
                notice = notice,
                busy = busy,
                onBack = ::back,
                onScan = ::scan,
                onCheck = {
                    val link = receiveLink
                    val passphrase = receivePassphrase.takeIf { receiveInfo?.passphraseProtected == true }
                    runTask({ FileDropTransfer.prepareReceive(link, passphrase) }) { candidate ->
                        clearReceived()
                        prepared = candidate
                        receivePassphrase = ""
                        go(Screen.Drop)
                    }
                },
            )
            Screen.Scan -> ScanScreen(
                onLink = { openLink(it) },
                onError = {
                    go(Screen.Link)
                    showError(resources.getString(R.string.status_camera_error))
                },
                onBack = ::back,
            )
            Screen.Drop -> prepared?.let { drop ->
                val expiresAt = drop.metadata.expiresAt.toLong()
                DropScreen(
                    opensOnce = drop.metadata.burn,
                    hours = hoursLeft(expiresAt, now),
                    timeLeft = timeLeft(expiresAt, now),
                    notice = notice,
                    busy = busy,
                    onBack = ::back,
                    onOpen = { if (drop.metadata.burn) showBurnConfirmation = true else openDrop() },
                    onChat = { showThread(receiveLink, drop.crypto, ownsCrypto = false, role = ThreadRole.Responder) },
                    onReport = startReport,
                    onBlock = { showBlockConfirmation = true },
                )
            }
            Screen.Opened -> OpenedScreen(
                message = receivedText,
                fileName = verifiedFile?.metadata?.name?.safeSuggestedFileName(),
                fileSize = verifiedFile?.let { Formatter.formatShortFileSize(context, it.metadata.size.toLong()) }.orEmpty(),
                opensOnce = prepared?.metadata?.burn == true,
                hours = prepared?.let { hoursLeft(it.metadata.expiresAt.toLong(), now) } ?: 0,
                timeLeft = prepared?.let { timeLeft(it.metadata.expiresAt.toLong(), now) }.orEmpty(),
                saved = fileSaved,
                notice = notice,
                busy = busy,
                onBack = ::back,
                onSave = { verifiedFile?.let { saveFilePicker.launch(it.metadata.name.safeSuggestedFileName()) } },
                onChat = { prepared?.let { showThread(receiveLink, it.crypto, ownsCrypto = false, role = ThreadRole.Responder) } },
                onReport = startReport,
                onBlock = { showBlockConfirmation = true },
            )
        }
    }

    if (showPrivacyPolicy) PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })

    if (showRelayDialog) {
        RelayDialog(
            current = relayHost,
            onSave = {
                relayHost = it.trim()
                preferences.edit().putString("relay_host", relayHost).apply()
                showRelayDialog = false
                notice = null
            },
            onDismiss = { showRelayDialog = false },
        )
    }

    if (showBurnConfirmation) {
        ConfirmDialog(
            stringResource(R.string.burn_dialog_title), stringResource(R.string.burn_dialog_message),
            stringResource(R.string.action_open_once), stringResource(R.string.action_cancel),
            onConfirm = {
                showBurnConfirmation = false
                openDrop()
            },
            onDismiss = { showBurnConfirmation = false },
        )
    }

    if (showLeaveFile) {
        ConfirmDialog(
            stringResource(R.string.leave_file_title), stringResource(R.string.leave_file_message),
            stringResource(R.string.action_leave), stringResource(R.string.action_stay),
            onConfirm = {
                showLeaveFile = false
                goHome()
            },
            onDismiss = { showLeaveFile = false },
        )
    }

    takingBack?.let { drop ->
        ConfirmDialog(
            stringResource(R.string.take_back_title), stringResource(R.string.take_back_message),
            stringResource(R.string.action_take_back), stringResource(R.string.action_cancel),
            onConfirm = {
                takingBack = null
                takeBack(drop)
            },
            onDismiss = { takingBack = null },
        )
    }

    if (showBlockConfirmation) {
        ConfirmDialog(
            stringResource(R.string.block_title), stringResource(R.string.block_message),
            stringResource(R.string.action_block_drop), stringResource(R.string.action_cancel),
            onConfirm = {
                showBlockConfirmation = false
                val key = reportInfo?.let { DropBlocklist.key(it.host, it.blobId) }
                if (key != null) {
                    blockedDropKeys = DropBlocklist.update(context, blockedDropKeys, key, blocked = true)
                    if (inThread) closeThread()
                    goHome()
                    notice = Notice(resources.getString(R.string.status_drop_blocked))
                }
            },
            onDismiss = { showBlockConfirmation = false },
        )
    }

    val reportText = if (inThread) {
        threadUiState.messages.joinToString("\n") { "${it.senderHandle}: ${it.text}" }
    } else {
        receivedText.orEmpty()
    }
    val reportKey = (if (inThread) activeThreadLink else receiveLink).substringAfter('#', "").trim()
    if (reportInfo != null && pendingReport == null) {
        reportDraft?.let { draft ->
            ReportDialog(
                draft = draft,
                onChange = { reportDraft = it },
                canIncludeText = reportText.isNotBlank(),
                canIncludeKey = !reportInfo.passphraseProtected && reportKey.isNotEmpty(),
                passphraseProtected = reportInfo.passphraseProtected,
                enabled = !busy,
                onContinue = {
                    pendingReport = buildPendingReport(
                        host = reportInfo.host,
                        targetId = if (inThread) threadUiState.rendezvousMailboxId else reportInfo.blobId,
                        targetType = if (inThread) "mailbox" else "blob",
                        reason = draft.reason,
                        notes = draft.notes.trim(),
                        decryptedText = reportText,
                        availableLinkKey = reportKey,
                        passphraseProtected = reportInfo.passphraseProtected,
                        isThread = inThread,
                        includeText = draft.includeText,
                        includeKey = draft.includeKey,
                    )
                },
                onDismiss = { reportDraft = null },
            )
        }
    }

    pendingReport?.let { pending ->
        ReportConfirmationDialog(
            report = pending,
            onConfirm = {
                pendingReport = null
                reportDraft = null
                runTask({
                    RelayClient.fromRelayHost(pending.host).submitReport(
                        blobId = pending.targetId,
                        targetType = pending.targetType,
                        reason = pending.reason,
                        notes = pending.notes,
                        content = pending.content,
                        linkKey = pending.linkKey,
                    )
                }) { receipt ->
                    notice = Notice(resources.getString(R.string.status_report_sent_details, receipt.id))
                }
            },
            onReview = { pendingReport = null },
        )
    }
}

@Composable
private fun HomeMenu(onRelay: () -> Unit, onPrivacy: () -> Unit, onContact: () -> Unit, onVectors: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.menu_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val entry: @Composable (Int, () -> Unit) -> Unit = { label, action ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
            entry(R.string.menu_relay, onRelay)
            entry(R.string.privacy_policy, onPrivacy)
            entry(R.string.contact_grievance, onContact)
            if (BuildConfig.DEBUG) entry(R.string.action_run_test_vectors, onVectors)
        }
    }
}

/** Reads the clipboard only when the user asks to paste, and ignores anything but an Ember link. */
private fun emberLinkOnClipboard(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text ?: return null
    return IncomingShare.findLink(text.toString())
}

private fun copyAndWipe(source: java.io.InputStream, sink: java.io.OutputStream) {
    val buffer = ByteArray(64 * 1024)
    try {
        while (true) {
            val count = source.read(buffer)
            if (count < 0) break
            sink.write(buffer, 0, count)
        }
    } finally {
        buffer.fill(0)
    }
}

fun shareEmberLink(context: Context, link: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, link)
    }
    context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.chooser_share_link)))
}

private fun transferErrorMessage(resources: Resources, error: Throwable): String = when (error) {
    is RelayHttpException -> when (error.status) {
        404, 410 -> resources.getString(R.string.error_missing_drop) + "\n" + resources.getString(R.string.drop_gone_warning)
        409 -> resources.getString(R.string.error_already_claimed)
        429 -> resources.getString(R.string.error_rate_limited)
        else -> resources.getString(R.string.error_http, error.status)
    }
    is RelayProtocolException -> resources.getString(R.string.error_integrity)
    is IllegalArgumentException -> resources.getString(R.string.error_check_inputs)
    else -> resources.getString(R.string.error_generic)
}

private fun progressMessage(resources: Resources, stage: String): String {
    val indexed = Regex("(Uploading final|Uploading|Downloading|Encrypting and uploading|Downloading and verifying) part (\\d+) of (\\d+)…").matchEntire(stage)
    if (indexed != null) {
        val part = indexed.groupValues[2].toInt()
        val total = indexed.groupValues[3].toInt()
        val resource = when (indexed.groupValues[1]) {
            "Uploading final" -> R.string.progress_upload_final_part
            "Uploading" -> R.string.progress_upload_part
            "Downloading" -> R.string.progress_download_part
            "Encrypting and uploading" -> R.string.progress_encrypt_upload_part
            else -> R.string.progress_download_verify_part
        }
        return resources.getString(resource, part, total)
    }
    val resource = when (stage) {
        "Requesting proof-of-work challenge…" -> R.string.progress_request_pow
        "Solving proof of work…" -> R.string.progress_solve_pow
        "Creating encrypted drop…" -> R.string.progress_create_text_drop
        "Creating encrypted file drop…" -> R.string.progress_create_file_drop
        "Finalizing upload…" -> R.string.progress_finalize_upload
        "Finalizing encrypted upload…" -> R.string.progress_finalize_file_upload
        "Building secure share link…" -> R.string.progress_build_link
        "Resuming claimed download…" -> R.string.progress_resume_text
        "Resuming claimed file download…" -> R.string.progress_resume_file
        "Claiming one-view drop…" -> R.string.progress_claim_text
        "Claiming one-view file…" -> R.string.progress_claim_file
        "Starting download…" -> R.string.progress_start_download
        "Starting file download…" -> R.string.progress_start_file_download
        "Authenticating encrypted text…" -> R.string.progress_authenticate_text
        "Authenticating final file chunk…" -> R.string.progress_authenticate_file
        "Finishing verified download…" -> R.string.progress_finish_download
        else -> R.string.status_working
    }
    return resources.getString(resource)
}

private fun metadataSummaryMessage(
    resources: Resources,
    summary: MetadataStripSummary,
): String = when (summary.status) {
    "stripped" -> resources.getString(
        R.string.metadata_removed,
        summary.format,
        summary.fieldsRemoved.joinToString(),
    )
    "clean" -> resources.getString(R.string.metadata_clean, summary.format)
    "skipped" -> resources.getString(R.string.metadata_skipped)
    else -> resources.getString(R.string.metadata_not_stripped, summary.format)
}

private data class PickedFile(val name: String, val mime: String, val size: Long)

private fun queryPickedFile(context: Context, uri: Uri): PickedFile {
    var name: String? = null
    var size: Long? = null
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (nameColumn >= 0) name = cursor.getString(nameColumn)
            if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn)
        }
    }
    val safeName = name.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        .filterNot(Char::isISOControl).takeIf(String::isNotBlank) ?: "ember-file.bin"
    val fileSize = size?.takeIf { it > 0 } ?: throw IllegalArgumentException("Choose a non-empty file with a known size")
    return PickedFile(safeName, context.contentResolver.getType(uri) ?: "application/octet-stream", fileSize)
}

private fun String.safeSuggestedFileName(): String = substringAfterLast('/').substringAfterLast('\\')
    .filterNot(Char::isISOControl).takeIf(String::isNotBlank)?.take(180) ?: "ember-file.bin"
