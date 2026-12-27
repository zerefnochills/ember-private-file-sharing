package com.ember.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Choices that apply to both messages and files. */
data class SendOptions(
    val hours: Int = MAX_DROP_HOURS,
    val opensOnce: Boolean = false,
    val locked: Boolean = false,
    val passphrase: String = "",
) {
    val isComplete: Boolean get() = !locked || passphrase.isNotEmpty()
    val passphraseOrNull: String? get() = passphrase.takeIf { locked && it.isNotEmpty() }
    val ttlSeconds: Long get() = hours * 3_600L
}

@Composable
fun HomeScreen(
    notice: Notice?,
    sentCount: Int,
    enabled: Boolean,
    menu: @Composable () -> Unit,
    onMessage: () -> Unit,
    onPhoto: () -> Unit,
    onFile: () -> Unit,
    onScan: () -> Unit,
    onPaste: () -> Unit,
    onSentList: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ScreenFrame(stringResource(R.string.app_name), actions = { menu() }, notice = notice) {
        MatchBox(
            stringResource(R.string.home_title),
            compact = true,
            hours = MAX_DROP_HOURS,
            timeLeft = stringResource(R.string.home_limit),
        )
        SectionTitle(stringResource(R.string.tab_send))
        ActionTile(
            stringResource(R.string.home_message), R.drawable.ic_message, onMessage,
            Modifier.fillMaxWidth(), colors.primary, colors.onPrimary, enabled = enabled,
        )
        Row(Modifier.padding(top = 10.dp).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionTile(
                stringResource(R.string.home_photo), R.drawable.ic_photo, onPhoto,
                Modifier.weight(1f).fillMaxHeight(), colors.secondaryContainer, colors.onSecondaryContainer, stacked = true, enabled = enabled,
            )
            ActionTile(
                stringResource(R.string.home_file), R.drawable.ic_file, onFile,
                Modifier.weight(1f).fillMaxHeight(), colors.secondaryContainer, colors.onSecondaryContainer, stacked = true, enabled = enabled,
            )
        }
        SectionTitle(stringResource(R.string.tab_receive))
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val border = BorderStroke(1.5.dp, colors.outline)
            ActionTile(
                stringResource(R.string.action_scan_qr), R.drawable.ic_scan, onScan,
                Modifier.weight(1f).fillMaxHeight(), Color.Transparent, colors.onSurface, border, stacked = true, enabled = enabled,
            )
            ActionTile(
                stringResource(R.string.home_paste), R.drawable.ic_paste, onPaste,
                Modifier.weight(1f).fillMaxHeight(), Color.Transparent, colors.onSurface, border, stacked = true, enabled = enabled,
            )
        }
        if (sentCount > 0) {
            TextButton(onSentList, Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 48.dp), enabled) {
                Text(stringResource(R.string.sent_list_open, sentCount))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(top = 24.dp, bottom = 10.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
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
    onSend: () -> Unit,
) {
    ScreenFrame(
        stringResource(R.string.home_message),
        onBack = onBack,
        notice = notice,
        bottom = {
            PrimaryButton(
                stringResource(if (busy) R.string.action_sending else R.string.action_encrypt_send),
                onSend,
                enabled = !busy && message.isNotBlank() && options.isComplete,
            )
        },
    ) {
        EmberTextField(message, onMessage, stringResource(R.string.field_send_text), enabled = !busy, minLines = 6)
        SendOptionsEditor(options, onOptions, enabled = !busy)
    }
}

@Composable
fun FileScreen(
    name: String,
    size: String,
    hiddenDetails: String,
    detailsRemain: Boolean,
    options: SendOptions,
    onOptions: (SendOptions) -> Unit,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onSend: () -> Unit,
) {
    ScreenFrame(
        stringResource(R.string.home_file),
        onBack = onBack,
        notice = notice,
        bottom = {
            PrimaryButton(
                stringResource(
                    when {
                        busy -> R.string.action_sending
                        detailsRemain -> R.string.action_send_without_stripping
                        else -> R.string.action_send_file
                    },
                ),
                onSend,
                enabled = !busy && options.isComplete,
            )
        },
    ) {
        FileCard(name, size)
        Text(
            hiddenDetails,
            Modifier.padding(top = 14.dp),
            color = if (detailsRemain) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
        )
        SendOptionsEditor(options, onOptions, enabled = !busy)
    }
}

@Composable
fun FileCard(name: String, size: String) {
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_file), null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(size, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SendOptionsEditor(options: SendOptions, onChange: (SendOptions) -> Unit, enabled: Boolean) {
    Column(
        Modifier.padding(top = 20.dp).fillMaxWidth()
            .background(Marigold, MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Text(
            pluralStringResource(R.plurals.lasts_hours, options.hours, options.hours),
            color = Indigo,
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(14.dp))
        Matches(options.hours, onSelect = if (enabled) { hours -> onChange(options.copy(hours = hours)) } else null)
        Text(
            stringResource(R.string.matches_hint),
            Modifier.padding(top = 8.dp),
            color = Indigo,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Spacer(Modifier.height(10.dp))
    SwitchRow(
        stringResource(R.string.burn_after_view), stringResource(R.string.burn_after_view_note),
        options.opensOnce, enabled,
    ) { onChange(options.copy(opensOnce = it)) }
    SwitchRow(
        stringResource(R.string.passphrase_switch), stringResource(R.string.passphrase_note),
        options.locked, enabled,
    ) { onChange(options.copy(locked = it, passphrase = if (it) options.passphrase else "")) }
    if (options.locked) {
        EmberTextField(
            options.passphrase, { onChange(options.copy(passphrase = it)) },
            stringResource(R.string.field_send_passphrase),
            Modifier.padding(top = 4.dp), enabled = enabled, password = true,
        )
    }
}

@Composable
fun SentScreen(
    link: String,
    opensOnce: Boolean,
    hours: Int,
    timeLeft: String,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onChat: () -> Unit,
    onTakeBack: () -> Unit,
) {
    ScreenFrame(
        stringResource(R.string.label_share_link),
        onBack = onBack,
        notice = notice,
        bottom = {
            PrimaryButton(stringResource(R.string.action_share_link), onShare, !busy, R.drawable.ic_share)
            SecondaryButton(stringResource(R.string.thread_start), onChat, !busy, R.drawable.ic_message)
        },
    ) {
        MatchBox(
            stringResource(if (opensOnce) R.string.sent_title_once else R.string.sent_title),
            hours = hours,
            timeLeft = timeLeft,
        )
        LinkQrCode(link)
        SelectionContainer {
            Text(link, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onTakeBack, Modifier.padding(top = 8.dp).heightIn(min = 48.dp), !busy) {
            Text(stringResource(R.string.action_take_back))
        }
    }
}

@Composable
private fun LinkQrCode(link: String) {
    val bitmap = remember(link) {
        runCatching {
            // One pixel per module; the image view scales it up without blurring.
            val matrix = QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
            val pixels = IntArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) 0xFF000000.toInt() else -1
            }
            Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }
    if (bitmap == null) {
        Text(stringResource(R.string.qr_too_long), Modifier.padding(vertical = 16.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.qr_link_description),
            modifier = Modifier.size(232.dp),
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.None,
        )
        Text(
            stringResource(R.string.qr_hint),
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
