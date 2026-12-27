package com.ember.mobile.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ember.mobile.R
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.BlockButton
import com.ember.mobile.ui.ButtonStyle
import com.ember.mobile.ui.CloseBar
import com.ember.mobile.ui.Display
import com.ember.mobile.ui.EmberIcon
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.EmberType
import com.ember.mobile.ui.ExpiryRuler
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.FolderItem
import com.ember.mobile.ui.HomeBar
import com.ember.mobile.ui.IconAction
import com.ember.mobile.ui.ItemRow
import com.ember.mobile.ui.LineField
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.Printer
import com.ember.mobile.ui.QuietAction
import com.ember.mobile.ui.Rule
import com.ember.mobile.ui.SwitchRow
import com.ember.mobile.ui.Thumb
import com.ember.mobile.ui.Ticket
import com.ember.mobile.ui.TransferFolder
import com.ember.mobile.ui.durationText
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** A file on a screen. [checked] says what Ember did to it; [warning] says what it could not do. */
data class UiFile(
    val id: String,
    val name: String,
    val size: String,
    val preview: ImageBitmap? = null,
    val checked: String? = null,
    val warning: String? = null,
    val isPicture: Boolean = false,
)

@Composable
fun SendScreen(
    files: List<UiFile>,
    recent: List<UiTransfer>,
    notice: Notice?,
    busy: Boolean,
    tabs: @Composable () -> Unit,
    onSettings: () -> Unit,
    onAddFiles: () -> Unit,
    onMessage: () -> Unit,
    onPhotos: () -> Unit,
    onContinue: () -> Unit,
    onClear: () -> Unit,
    onViewAll: () -> Unit,
    onOpen: (UiTransfer) -> Unit,
    /** True while a transfer can hold one file: a new choice then replaces it. */
    singleFile: Boolean = false,
) {
    val colors = EmberTheme.colors
    Page(bar = { HomeBar(onSettings) }, notice = notice, tabs = tabs) {
        Display(stringResource(R.string.send_title), Modifier.padding(top = 2.dp))
        TransferFolder(
            files.map { FolderItem(it.id, it.name, it.preview) },
            if (files.isEmpty()) stringResource(R.string.folder_empty) else pluralStringResource(R.plurals.folder_files, files.size, files.size),
            Modifier.padding(start = 14.dp, end = 11.dp, top = if (files.isEmpty()) 22.dp else 12.dp),
        )
        Spacer(Modifier.height(4.dp))
        if (files.isEmpty()) {
            BlockButton(stringResource(R.string.action_add_files), onAddFiles, icon = EmberIcons.Plus, enabled = !busy)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                QuietAction(stringResource(R.string.action_message), EmberIcons.Message, onMessage, Modifier.weight(1f), !busy)
                Box(Modifier.size(1.dp, 20.dp).background(colors.rule))
                QuietAction(stringResource(R.string.action_photos), EmberIcons.Photo, onPhotos, Modifier.weight(1f), !busy)
            }
        } else {
            BlockButton(stringResource(R.string.action_continue), onContinue, style = ButtonStyle.Vermilion, icon = EmberIcons.ArrowOut, iconAfter = true, enabled = !busy)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                QuietAction(stringResource(if (singleFile) R.string.action_replace else R.string.action_add_more), EmberIcons.Plus, onAddFiles, Modifier.weight(1f), !busy)
                Box(Modifier.size(1.dp, 20.dp).background(colors.rule))
                QuietAction(stringResource(R.string.action_empty_folder), EmberIcons.Close, onClear, Modifier.weight(1f), !busy)
            }
        }
        Rule(colors.rule, Modifier.padding(top = 8.dp))
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.recent_title), Modifier.weight(1f), style = EmberType.title)
            if (recent.isNotEmpty()) {
                Box(Modifier.clickable(role = Role.Button, onClick = onViewAll).heightIn(min = 44.dp), Alignment.Center) {
                    Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
                        Text(stringResource(R.string.action_view_all), style = EmberType.fact)
                        Rule(colors.rule)
                    }
                }
            }
        }
        if (recent.isEmpty()) {
            Fact(stringResource(R.string.recent_empty), Modifier.padding(top = 6.dp))
        }
        recent.take(3).forEachIndexed { index, transfer ->
            if (index > 0) Rule(modifier = Modifier.padding(start = 73.dp))
            TransferRow(transfer) { onOpen(transfer) }
        }
    }
}

@Composable
fun MessageScreen(
    message: String,
    onMessage: (String) -> Unit,
    options: SendOptions,
    onOptions: (SendOptions) -> Unit,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onCreate: () -> Unit,
) {
    Page(
        bar = { BackBar(stringResource(R.string.message_title), onBack) },
        notice = notice,
        actions = { CreateLink(busy, message.isNotBlank() && options.isComplete, onCreate) },
    ) {
        LineField(message, onMessage, stringResource(R.string.field_message), Modifier.padding(top = 8.dp), lines = 7, enabled = !busy)
        TransferOptions(options, onOptions, !busy)
    }
}

/** Choices that apply to every transfer. */
data class SendOptions(
    val minutes: Int = 6 * 60,
    val opensOnce: Boolean = true,
    val locked: Boolean = false,
    val passphrase: String = "",
) {
    val isComplete: Boolean get() = !locked || passphrase.isNotEmpty()
    val passphraseOrNull: String? get() = passphrase.takeIf { locked && it.isNotEmpty() }
    val ttlSeconds: Long get() = minutes * 60L
}

@Composable
fun DetailsScreen(
    name: String,
    onName: (String) -> Unit,
    files: List<UiFile>,
    facts: String,
    options: SendOptions,
    onOptions: (SendOptions) -> Unit,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onRemove: (UiFile) -> Unit,
    onPrepare: ((UiFile) -> Unit)?,
    onCreate: () -> Unit,
) {
    val colors = EmberTheme.colors
    var editing by remember { mutableStateOf(false) }
    Page(
        bar = { BackBar(stringResource(R.string.details_title), onBack) },
        notice = notice,
        actions = { CreateLink(busy, files.isNotEmpty() && name.isNotBlank() && options.isComplete, onCreate) },
    ) {
        if (editing) {
            Row(verticalAlignment = Alignment.Bottom) {
                LineField(name, onName, stringResource(R.string.field_name), Modifier.weight(1f), enabled = !busy)
                IconAction(EmberIcons.Check, stringResource(R.string.action_done), { editing = false })
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f, fill = false), style = EmberType.display, maxLines = 3, overflow = TextOverflow.Ellipsis)
                IconAction(EmberIcons.Pencil, stringResource(R.string.action_rename), { editing = true }, enabled = !busy)
            }
        }
        Fact(facts, Modifier.padding(top = 4.dp, bottom = 16.dp), colors.ink)
        Rule(colors.rule)
        files.forEachIndexed { index, file ->
            if (index > 0) Rule()
            ItemRow(
                file.name, file.size, leading = { Thumb(file.name, file.preview, size = 62.dp) }, warning = file.warning,
            ) {
                if (onPrepare != null && file.isPicture) {
                    IconAction(EmberIcons.Cover, stringResource(R.string.cover_and_stamp_named, file.name), { onPrepare(file) }, enabled = !busy)
                }
                IconAction(EmberIcons.Close, stringResource(R.string.action_remove_named, file.name), { onRemove(file) }, 19.dp, !busy)
            }
        }
        files.mapNotNull { it.checked }.distinct().forEach { Fact(it, Modifier.padding(top = 4.dp, bottom = 10.dp)) }
        TransferOptions(options, onOptions, !busy, ruled = true)
    }
}

@Composable
private fun CreateLink(busy: Boolean, ready: Boolean, onCreate: () -> Unit) {
    BlockButton(
        stringResource(if (busy) R.string.action_creating else R.string.action_create_link), onCreate,
        style = ButtonStyle.Vermilion, icon = if (busy) null else EmberIcons.ArrowOut, iconAfter = true, enabled = !busy && ready,
    )
}

@Composable
private fun TransferOptions(options: SendOptions, onChange: (SendOptions) -> Unit, enabled: Boolean, ruled: Boolean = false) {
    val colors = EmberTheme.colors
    if (ruled) Rule(colors.rule) else Spacer(Modifier.height(10.dp))
    ExpiryRuler(stringResource(R.string.expires_in), options.minutes, { onChange(options.copy(minutes = it)) }, Modifier.padding(top = 16.dp), enabled)
    Rule(colors.rule, Modifier.padding(top = 8.dp))
    SwitchRow(stringResource(R.string.open_once), options.opensOnce, { onChange(options.copy(opensOnce = it)) }, stringResource(R.string.open_once_note), enabled)
    Rule()
    SwitchRow(
        stringResource(R.string.passphrase), options.locked,
        { onChange(options.copy(locked = it, passphrase = if (it) options.passphrase else "")) }, stringResource(R.string.passphrase_note), enabled,
    )
    AnimatedVisibility(options.locked) {
        LineField(
            options.passphrase, { onChange(options.copy(passphrase = it)) }, stringResource(R.string.field_passphrase),
            Modifier.padding(bottom = 10.dp), password = true, enabled = enabled,
        )
    }
    if (!options.locked) Rule()
}

/** One fact on a ticket, with its icon. */
@Composable
fun TicketFact(icon: ImageVector, text: String) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        EmberIcon(icon, null, Modifier.padding(end = 16.dp), 20.dp)
        Text(text, style = EmberType.fact)
    }
}

@Composable
fun TicketStub(name: String, facts: String, icon: ImageVector = EmberIcons.Folder) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        EmberIcon(icon, null, Modifier.padding(end = 14.dp), 40.dp)
        Column {
            Text(name, style = EmberType.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(facts, Modifier.padding(top = 2.dp), style = EmberType.fact)
        }
    }
}

@Composable
fun TicketScreen(
    name: String,
    facts: String,
    code: String,
    minutes: Int,
    opensOnce: Boolean,
    locked: Boolean,
    printed: Boolean,
    onPrinted: () -> Unit,
    notice: Notice?,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onChat: (() -> Unit)? = null,
) {
    val colors = EmberTheme.colors
    Page(
        bar = { CloseBar(onClose) },
        signal = true,
        notice = notice,
        actions = {
            BlockButton(stringResource(R.string.action_share_link), onShare, style = ButtonStyle.SignalInk, icon = EmberIcons.Share)
            BlockButton(stringResource(R.string.action_copy_link), onCopy, style = ButtonStyle.SignalOutline, icon = EmberIcons.Copy)
            onChat?.let { BlockButton(stringResource(R.string.thread_start), it, style = ButtonStyle.SignalOutline, icon = EmberIcons.Message) }
        },
    ) {
        Display(stringResource(R.string.ticket_title), Modifier.padding(bottom = 20.dp))
        Printer(printed, onPrinted, Modifier.padding(horizontal = 8.dp)) {
            Ticket(
                torn = false,
                modifier = Modifier.padding(horizontal = 10.dp),
                stub = { TicketStub(name, facts) },
                body = {
                    Column {
                        QrCode(code, stringResource(R.string.qr_link), Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.68f))
                        Spacer(Modifier.height(18.dp))
                        TicketFact(EmberIcons.Clock, stringResource(R.string.ticket_expires, durationText(minutes)))
                        Rule(colors.ticketInk.copy(alpha = 0.22f))
                        TicketFact(EmberIcons.Eye, stringResource(if (opensOnce) R.string.ticket_once else R.string.ticket_many))
                        if (locked) {
                            Rule(colors.ticketInk.copy(alpha = 0.22f))
                            TicketFact(EmberIcons.Lock, stringResource(R.string.ticket_locked))
                        }
                    }
                },
            )
        }
        Text(stringResource(R.string.ticket_warning), Modifier.padding(top = 22.dp), style = EmberType.fact)
    }
}

/** A QR code in ink on paper, drawn one pixel per module and scaled without blur. */
@Composable
fun QrCode(content: String, description: String, modifier: Modifier = Modifier) {
    val bitmap = remember(content) {
        runCatching {
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
            val pixels = IntArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) 0xFF0D0D0D.toInt() else 0
            }
            android.graphics.Bitmap.createBitmap(pixels, matrix.width, matrix.height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap == null) {
        Text(stringResource(R.string.qr_too_long), modifier, style = EmberType.fact)
    } else {
        Image(bitmap, description, modifier.aspectRatio(1f), filterQuality = FilterQuality.None)
    }
}
