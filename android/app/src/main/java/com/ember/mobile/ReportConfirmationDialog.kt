package com.ember.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ember.mobile.ui.LineField

internal data class PendingReport(
    val host: String,
    val targetId: String,
    val targetType: String,
    val reason: String,
    val notes: String?,
    val content: String?,
    val linkKey: String?,
    val isThread: Boolean,
)

internal fun buildPendingReport(
    host: String,
    targetId: String,
    targetType: String,
    reason: String,
    notes: String?,
    decryptedText: String,
    availableLinkKey: String?,
    passphraseProtected: Boolean,
    isThread: Boolean,
    includeText: Boolean = false,
    includeKey: Boolean = false,
): PendingReport = PendingReport(
    host = host,
    targetId = targetId,
    targetType = targetType,
    reason = reason.trim(),
    notes = notes?.takeIf(String::isNotBlank),
    content = decryptedText.take(RelayClient.MAX_REPORT_TEXT_CHARS).takeIf { includeText },
    linkKey = availableLinkKey.takeIf { includeKey && !passphraseProtected && !it.isNullOrBlank() },
    isThread = isThread,
)

@Composable
internal fun ReportConfirmationDialog(
    report: PendingReport,
    onConfirm: () -> Unit,
    onReview: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onReview,
        title = { Text(stringResource(R.string.report_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (report.isThread) {
                    R.string.report_confirm_thread_message
                } else {
                    R.string.report_confirm_message
                }))
                Text(stringResource(R.string.report_reason) + ": " + report.reason)
                report.notes?.let { Text(stringResource(R.string.report_note) + ": " + it) }
                if (report.content != null) {
                    Text(stringResource(R.string.thread_report_preview, report.content.length))
                }
                if (report.linkKey != null) Text(stringResource(R.string.report_include_key))
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = onConfirm) {
                Text(stringResource(R.string.report_confirm_send))
            }
        },
        dismissButton = {
            TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = onReview) {
                Text(stringResource(R.string.report_cancel))
            }
        },
    )
}

/** What the person filling in a report chose; nothing optional is on by default. */
internal data class ReportDraft(
    val reason: String,
    val notes: String = "",
    val includeText: Boolean = false,
    val includeKey: Boolean = false,
)

@Composable
internal fun ReportDialog(
    draft: ReportDraft,
    onChange: (ReportDraft) -> Unit,
    canIncludeText: Boolean,
    canIncludeKey: Boolean,
    passphraseProtected: Boolean,
    enabled: Boolean,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.report_fields_notice))
                LineField(draft.reason, { onChange(draft.copy(reason = it.take(80))) }, stringResource(R.string.report_reason))
                LineField(draft.notes, { onChange(draft.copy(notes = it.take(2_000))) }, stringResource(R.string.report_note), lines = 2)
                if (canIncludeText) {
                    CheckRow(
                        stringResource(R.string.report_include_text, RelayClient.MAX_REPORT_TEXT_CHARS), draft.includeText,
                    ) { onChange(draft.copy(includeText = it)) }
                }
                if (canIncludeKey) {
                    CheckRow(stringResource(R.string.report_include_key_accessibility), draft.includeKey) {
                        onChange(draft.copy(includeKey = it))
                    }
                } else if (passphraseProtected) {
                    Text(stringResource(R.string.report_protected_link))
                }
            }
        },
        confirmButton = {
            TextButton(onContinue, Modifier.heightIn(min = 48.dp), enabled && draft.reason.isNotBlank()) {
                Text(stringResource(R.string.action_send_report))
            }
        },
        dismissButton = {
            TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(text)
    }
}

/** A short question with one action and a way out. */
@Composable
internal fun ConfirmDialog(title: String, message: String, confirm: String, dismiss: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onConfirm, Modifier.heightIn(min = 48.dp)) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(dismiss) } },
    )
}

/** Fill in, then confirm. Nothing is sent, and nothing optional is included, without both. */
@Composable
internal fun ReportFlow(
    host: String,
    targetId: String,
    isThread: Boolean,
    text: String,
    key: String,
    passphraseProtected: Boolean,
    onDismiss: () -> Unit,
    onSend: (PendingReport) -> Unit,
) {
    val reason = stringResource(R.string.default_report_reason)
    var draft by remember { mutableStateOf(ReportDraft(reason)) }
    var pending by remember { mutableStateOf<PendingReport?>(null) }
    val ready = pending
    if (ready != null) {
        ReportConfirmationDialog(ready, onConfirm = { onSend(ready) }, onReview = { pending = null })
        return
    }
    ReportDialog(
        draft = draft, onChange = { draft = it }, canIncludeText = text.isNotBlank(), canIncludeKey = !passphraseProtected && key.isNotEmpty(),
        passphraseProtected = passphraseProtected, enabled = true,
        onContinue = {
            pending = buildPendingReport(
                host = host, targetId = targetId, targetType = if (isThread) "mailbox" else "blob", reason = draft.reason, notes = draft.notes.trim(),
                decryptedText = text, availableLinkKey = key, passphraseProtected = passphraseProtected, isThread = isThread,
                includeText = draft.includeText, includeKey = draft.includeKey,
            )
        },
        onDismiss = onDismiss,
    )
}
