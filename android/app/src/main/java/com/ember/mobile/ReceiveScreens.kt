package com.ember.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

@Composable
fun LinkScreen(
    link: String,
    onLink: (String) -> Unit,
    linkIsBroken: Boolean,
    needsPassphrase: Boolean,
    passphrase: String,
    onPassphrase: (String) -> Unit,
    blocked: Boolean,
    onUnblock: () -> Unit,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onScan: () -> Unit,
    onCheck: () -> Unit,
) {
    ScreenFrame(
        stringResource(R.string.receive_title),
        onBack = onBack,
        notice = notice,
        bottom = {
            PrimaryButton(
                stringResource(R.string.action_check_link), onCheck,
                enabled = !busy && !blocked && !linkIsBroken && link.isNotBlank() &&
                    (!needsPassphrase || passphrase.isNotEmpty()),
            )
            SecondaryButton(stringResource(R.string.action_scan_qr), onScan, !busy, R.drawable.ic_scan)
        },
    ) {
        Text(stringResource(R.string.receive_hint), Modifier.padding(bottom = 16.dp))
        EmberTextField(
            link, onLink, stringResource(R.string.field_receive_link),
            enabled = !busy, minLines = 3, maxLines = 6,
            isError = linkIsBroken,
            supporting = if (linkIsBroken) stringResource(R.string.link_incomplete) else null,
        )
        if (needsPassphrase) {
            EmberTextField(
                passphrase, onPassphrase, stringResource(R.string.field_receive_passphrase),
                Modifier.padding(top = 12.dp), enabled = !busy, password = true,
                supporting = stringResource(R.string.drop_locked),
            )
        }
        if (blocked) {
            Text(
                stringResource(R.string.blocked_drop_notice),
                Modifier.padding(top = 16.dp),
                style = MaterialTheme.typography.titleSmall,
            )
            TextButton(onUnblock, Modifier.heightIn(min = 48.dp), !busy) { Text(stringResource(R.string.action_unblock_drop)) }
        }
    }
}

@Composable
fun ScanScreen(onLink: (String) -> Unit, onError: () -> Unit, onBack: () -> Unit) {
    ScreenFrame(stringResource(R.string.action_scan_qr), onBack = onBack, scrolls = false) {
        Text(stringResource(R.string.scan_hint), Modifier.padding(bottom = 16.dp))
        QrScanner(onLink, onError, Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium))
    }
}

/** What the relay knows about a drop, before anything is opened. */
@Composable
fun DropScreen(
    opensOnce: Boolean,
    hours: Int,
    timeLeft: String,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onOpen: () -> Unit,
    onChat: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
) {
    ScreenFrame(
        stringResource(R.string.receive_title),
        onBack = onBack,
        notice = notice,
        bottom = {
            PrimaryButton(stringResource(if (busy) R.string.action_receiving else R.string.action_open_drop), onOpen, !busy)
            SecondaryButton(stringResource(R.string.thread_join), onChat, !busy, R.drawable.ic_message)
        },
    ) {
        MatchBox(
            stringResource(if (opensOnce) R.string.drop_opens_once else R.string.drop_waiting),
            hours = hours,
            timeLeft = timeLeft,
        )
        if (opensOnce) {
            Text(
                stringResource(R.string.drop_once_warning),
                Modifier.padding(top = 18.dp),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Spacer(Modifier.height(14.dp))
        ReportAndBlock(!busy, onReport, onBlock)
    }
}

/** An opened drop: the message or file sits in the tray that slid out of the box. */
@Composable
fun OpenedScreen(
    message: String?,
    fileName: String?,
    fileSize: String,
    opensOnce: Boolean,
    saved: Boolean,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onChat: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
) {
    ScreenFrame(
        stringResource(R.string.receive_title),
        onBack = onBack,
        notice = notice,
        bottom = {
            if (message == null && !saved) {
                PrimaryButton(stringResource(R.string.action_choose_save_location), onSave, !busy, R.drawable.ic_file)
            }
            if (message != null || saved) PrimaryButton(stringResource(R.string.action_done), onBack, !busy)
            SecondaryButton(stringResource(R.string.thread_join), onChat, !busy, R.drawable.ic_message)
        },
    ) {
        MatchBox(
            stringResource(
                when {
                    message != null -> R.string.message_title
                    saved -> R.string.status_file_saved
                    else -> R.string.file_title
                },
            ),
            Modifier.zIndex(1f),
            hours = if (opensOnce) 0 else null,
            timeLeft = if (opensOnce) stringResource(R.string.relay_deleted) else null,
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp).offset(y = (-4).dp)
                .background(
                    MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp),
                )
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 20.dp),
        ) {
            if (message != null) {
                SelectionContainer { Text(message, style = MaterialTheme.typography.bodyLarge) }
            } else {
                Text(fileName.orEmpty(), style = MaterialTheme.typography.titleMedium)
                Text(fileSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(14.dp))
        ReportAndBlock(!busy, onReport, onBlock)
    }
}

@Composable
internal fun ReportAndBlock(enabled: Boolean, onReport: () -> Unit, onBlock: () -> Unit) {
    Row(Modifier.offset(x = (-12).dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onReport, Modifier.heightIn(min = 48.dp), enabled) { Text(stringResource(R.string.action_report_drop)) }
        TextButton(onBlock, Modifier.heightIn(min = 48.dp), enabled) { Text(stringResource(R.string.action_block_drop)) }
    }
}

@Composable
fun RelayDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var host by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.menu_relay)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.relay_dialog_note))
                EmberTextField(host, { host = it }, stringResource(R.string.field_relay_host))
            }
        },
        confirmButton = {
            TextButton({ onSave(host) }, Modifier.heightIn(min = 48.dp), host.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
