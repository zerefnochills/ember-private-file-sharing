package com.ember.mobile

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ember.mobile.core.EmberCrypto
import com.ember.mobile.ui.TabBar
import com.ember.mobile.ui.screens.ActivityScreen
import com.ember.mobile.ui.screens.DetailsScreen
import com.ember.mobile.ui.screens.FoundScreen
import com.ember.mobile.ui.screens.LinkScreen
import com.ember.mobile.ui.screens.MessageScreen
import com.ember.mobile.ui.screens.OpenedScreen
import com.ember.mobile.ui.screens.PrepareScreen
import com.ember.mobile.ui.screens.ReceiptScreen
import com.ember.mobile.ui.screens.ReceiveScreen
import com.ember.mobile.ui.screens.RelayScreen
import com.ember.mobile.ui.screens.ScanScreen
import com.ember.mobile.ui.screens.SendScreen
import com.ember.mobile.ui.screens.SettingsItem
import com.ember.mobile.ui.screens.SettingsScreen
import com.ember.mobile.ui.screens.TicketScreen
import com.ember.mobile.ui.screens.UiFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** Connects the screens to [EmberController]. No transfer logic lives here. */
@Composable
fun EmberApp(incoming: IncomingShare?, onIncomingHandled: () -> Unit = {}, onShareLink: (String) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    // Lives longer than the screen: turning the phone or switching to dark mode must not
    // interrupt an upload or lose a file that opens once.
    val activity = checkNotNull(LocalActivity.current) as ComponentActivity
    val app = remember(activity) { ViewModelProvider(activity, EmberViewModel.factory(activity.application))[EmberViewModel::class.java].controller }
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    var chat by remember { mutableStateOf<Chat?>(null) }

    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(app, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                app.tick()
                app.refresh()
                delay(app.refreshAfterMillis)
            }
        }
    }
    LaunchedEffect(app.place) { if (app.place == Place.Receipt || app.place == Place.Activity) app.refresh() }
    LaunchedEffect(incoming, app.termsAccepted, app.busy) {
        if (incoming == null || !app.termsAccepted || app.busy) return@LaunchedEffect
        app.incoming(incoming)
        onIncomingHandled()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) app.stage(it) }
    var saving by rememberSaveable { mutableStateOf("") }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { app.save(saving, it) }
    val folderSaver = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { app.saveAll(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) app.go(Place.Scan) else app.fail(R.string.camera_denied)
    }

    fun scan() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) app.go(Place.Scan) else camera.launch(Manifest.permission.CAMERA)
    }

    /** Some phones come without Android's file picker. */
    fun choose(open: () -> Unit) {
        runCatching(open).onFailure { app.fail(R.string.no_file_picker) }
    }

    fun contact() {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BuildConfig.EMBER_GRIEVANCE_EMAIL}"))
        runCatching { context.startActivity(intent) }.onFailure { app.fail(R.string.no_email_app) }
    }

    fun back() {
        if (app.place == Place.Opened && app.hasUnsavedFile) dialog = Dialog.LeaveFile else app.back()
    }

    if (!app.termsAccepted) {
        var privacy by remember { mutableStateOf(false) }
        BackHandler(enabled = privacy) { privacy = false }
        if (privacy) {
            DocumentScreen(stringResource(R.string.settings_privacy), "privacy-policy.md") { privacy = false }
        } else {
            TermsAcceptanceScreen(app::acceptTerms, ::contact) { privacy = true }
        }
        return
    }
    chat?.let {
        ChatHost(it, app) { chat = null }
        return
    }

    BackHandler(enabled = app.place != Place.Send) { back() }
    val tabs = @androidx.compose.runtime.Composable { TabBar(app.tab, app::select) }
    val settings = { app.go(Place.Settings) }

    when (app.place) {
        Place.Send -> SendScreen(
            files = app.stagedUi(), recent = app.transfers(), notice = app.notice, busy = app.busy, tabs = tabs, onSettings = settings,
            onAddFiles = { choose { picker.launch(arrayOf("*/*")) } },
            onMessage = { app.go(Place.Message) },
            onPhotos = { choose { picker.launch(arrayOf("image/*", "video/*")) } },
            onContinue = { app.go(Place.Details) },
            onClear = app::clearStaged,
            onViewAll = { app.go(Place.Activity) },
            onOpen = { app.show(it.id) },
        )
        Place.Message -> MessageScreen(app.message, { app.message = it }, app.options, app::choose, app.notice, app.busy, ::back, app::sendMessage)
        Place.Details -> DetailsScreen(
            name = app.fileName, onName = app::rename, files = app.stagedUi(),
            facts = app.facts(app.staged.size, app.staged.sumOf { it.file.size }), options = app.options, onOptions = app::choose, notice = app.notice, busy = app.busy,
            onBack = ::back,
            onRemove = { app.unstage(it.id) },
            onPrepare = if (Features.COVER_AND_STAMP) ({ app.prepare(it.id) }) else null,
            onCreate = app::sendFiles,
            uploading = app.uploading, stopped = app.uploadStopped, onCancel = app::cancelUpload,
        )
        Place.Prepare -> app.picture?.let { picture ->
            PrepareScreen(picture, app.preparation, today(), app.notice, ::back, app::usePreparation)
        }
        Place.Ticket -> app.created?.let { made ->
            TicketScreen(
                name = made.drop.name, facts = app.facts(made.drop.files, made.drop.size), code = made.link, minutes = made.minutes,
                opensOnce = made.drop.opensOnce, locked = made.passphrase != null, printed = app.ticketPrinted, onPrinted = { app.ticketPrinted = true },
                notice = app.notice, onClose = ::back, onShare = { onShareLink(made.link) },
                onCopy = {
                    copyLink(context, made.link)
                    app.say(R.string.link_copied)
                },
                onChat = if (Features.CHAT) ({ chat = Chat(made.link, EmberCrypto.fromLink(made.link, made.passphrase), true, ThreadRole.Initiator) }) else null,
            )
        }
        Place.Receive -> ReceiveScreen(
            notice = app.notice, tabs = tabs, onSettings = settings,
            // Asking for files is only in the demo until it is built and reviewed.
            onAsk = null,
            onScan = ::scan, onPaste = { app.openLink(linkOnClipboard(context).orEmpty()) },
        )
        Place.Link -> LinkScreen(
            link = app.link, onLink = app::changeLink, broken = app.linkIsBroken, locked = app.linkInfo?.passphraseProtected == true,
            passphrase = app.linkPassphrase, onPassphrase = { app.linkPassphrase = it }, blocked = app.linkIsBlocked, onUnblock = { app.setBlocked(false) },
            notice = app.notice, busy = app.busy, onBack = ::back, onScan = ::scan, onCheck = app::checkLink,
        )
        Place.Scan -> ScanScreen(onLink = app::openLink, onError = {
            app.go(Place.Link)
            app.fail(R.string.camera_failed)
        }, onBack = ::back)
        Place.Found -> app.found?.let { drop ->
            FoundScreen(
                opensOnce = drop.metadata.burn, left = timeLeftText(resources, drop.metadata.expiresAt.toLong(), app.now),
                size = app.size(drop.metadata.size.toLong()), notice = app.notice, busy = app.busy, onBack = ::back,
                onOpen = { if (drop.metadata.burn) dialog = Dialog.OpenOnce else app.openFound() },
                onReport = { dialog = Dialog.Report }, onBlock = { dialog = Dialog.Block },
            )
        }
        Place.Opened -> OpenedScreen(
            message = app.receivedText, files = app.receivedUi(), title = app.receivedTitle, opensOnce = app.found?.metadata?.burn == true,
            facts = app.facts(app.received.size, app.received.sumOf { it.file.metadata.size.toLong() }),
            notice = app.notice, busy = app.busy, onDone = ::back,
            onSave = {
                saving = it.id
                choose { saver.launch(it.name) }
            },
            onSaveAll = { choose { folderSaver.launch(null) } },
            onReport = { dialog = Dialog.Report }, onBlock = { dialog = Dialog.Block },
            onChat = if (Features.CHAT) ({ app.found?.let { chat = Chat(app.link, it.crypto, false, ThreadRole.Responder) } }) else null,
        )
        Place.Activity -> ActivityScreen(app.transfers(), app.notice, app.busy, tabs, settings, { app.show(it.id) }, app::checkAll)
        Place.Receipt -> {
            val transfer = app.transfers().firstOrNull { it.id == app.openReceipt }
            if (transfer == null) {
                LaunchedEffect(Unit) { app.go(Place.Activity) }
            } else {
                ReceiptScreen(
                    transfer, app.notice, app.busy, ::back, { app.check(transfer.id) }, { dialog = Dialog.TakeBack(transfer.id) }, { app.forget(transfer.id) },
                )
            }
        }
        Place.Settings -> SettingsScreen(
            relay = app.relayHost,
            items = SettingsItem.entries.filter { item ->
                when (item) {
                    SettingsItem.Demo -> demoIntent(context) != null
                    SettingsItem.Vectors -> BuildConfig.DEBUG
                    else -> true
                }
            },
            version = stringResource(R.string.version, BuildConfig.VERSION_NAME), notice = app.notice, onBack = ::back,
            onItem = { item ->
                when (item) {
                    SettingsItem.Relay -> app.go(Place.Relay)
                    SettingsItem.Privacy -> app.go(Place.Privacy)
                    SettingsItem.Terms -> app.go(Place.Terms)
                    SettingsItem.Licences -> app.go(Place.Licences)
                    SettingsItem.Contact -> contact()
                    SettingsItem.Demo -> demoIntent(context)?.let(context::startActivity)
                    SettingsItem.Vectors -> app.runVectors()
                }
            },
        )
        Place.Relay -> RelayScreen(app.relayHost, ::back, app::setRelay)
        Place.Privacy -> DocumentScreen(stringResource(R.string.settings_privacy), "privacy-policy.md", ::back)
        Place.Terms -> DocumentScreen(stringResource(R.string.settings_terms), "terms-of-use.md", ::back)
        Place.Licences -> DocumentScreen(stringResource(R.string.settings_licences), "font-licenses.txt", ::back)
    }

    Dialogs(dialog, app, { dialog = null }) { dialog = it }
}

/** Questions that need an answer before something happens. */
private sealed interface Dialog {
    data object OpenOnce : Dialog
    data object LeaveFile : Dialog
    data object Block : Dialog
    data object Report : Dialog
    data class TakeBack(val id: String) : Dialog
}

@Composable
private fun Dialogs(dialog: Dialog?, app: EmberController, dismiss: () -> Unit, show: (Dialog) -> Unit) {
    when (dialog) {
        null -> Unit
        Dialog.OpenOnce -> Ask(R.string.ask_open_title, R.string.ask_open_note, R.string.action_open, dismiss, app::openFound)
        Dialog.LeaveFile -> Ask(R.string.ask_leave_title, R.string.ask_leave_note, R.string.action_leave, dismiss, app::back)
        Dialog.Block -> Ask(R.string.ask_block_title, R.string.ask_block_note, R.string.action_block, dismiss) { app.setBlocked(true) }
        is Dialog.TakeBack -> Ask(
            R.string.ask_take_back_title,
            if (app.transfers().any { it.id == dialog.id && it.state == DropState.Opening }) R.string.ask_take_back_note_opening else R.string.ask_take_back_note,
            R.string.action_take_back, dismiss,
        ) { app.takeBack(dialog.id) }
        Dialog.Report -> app.linkInfo?.let { info ->
            ReportFlow(
                host = info.host, targetId = info.blobId, isThread = false, text = app.receivedText.orEmpty(),
                key = app.link.substringAfter('#', "").trim(), passphraseProtected = info.passphraseProtected, onDismiss = dismiss,
            ) {
                dismiss()
                app.report(it)
            }
        }
    }
}

@Composable
private fun Ask(title: Int, note: Int, action: Int, dismiss: () -> Unit, onYes: () -> Unit) = ConfirmDialog(
    stringResource(title), stringResource(note), stringResource(action), stringResource(R.string.action_cancel),
    onConfirm = {
        dismiss()
        onYes()
    },
    onDismiss = dismiss,
)

@Composable
private fun EmberController.stagedUi(): List<UiFile> = staged.map { item ->
    val file = item.file
    val summary = file.summary
    UiFile(
        // One file carries the name of the transfer. Several keep their own.
        id = item.id, name = if (staged.size == 1) fileName else file.name, size = size(file.size), preview = item.preview,
        checked = if (summary.requiresExplicitPassThrough) null else metadataSummaryMessage(LocalResources.current, summary),
        warning = if (summary.requiresExplicitPassThrough) metadataSummaryMessage(LocalResources.current, summary) else null,
        isPicture = file.mime.startsWith("image/"),
    )
}

internal fun today(): String = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date())

/** The demo activity exists in debug builds only. */
private fun demoIntent(context: Context): Intent? =
    Intent("com.ember.mobile.action.DEMO").setPackage(context.packageName).takeIf { it.resolveActivity(context.packageManager) != null }

/** Reads the clipboard only when the user asks to paste, and ignores anything but an Ember link. */
private fun linkOnClipboard(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text ?: return null
    return IncomingShare.findLink(text.toString())
}

/** The link holds the key, so Android is told not to show it in clipboard previews. */
private fun copyLink(context: Context, link: String) {
    val clip = ClipData.newPlainText(context.getString(R.string.wordmark), link)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}
