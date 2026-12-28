package com.ember.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ember.mobile.QrScanner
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
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.FolderItem
import com.ember.mobile.ui.HomeBar
import com.ember.mobile.ui.ItemRow
import com.ember.mobile.ui.LineField
import com.ember.mobile.ui.Note
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.QuietAction
import com.ember.mobile.ui.QuietPair
import com.ember.mobile.ui.ReceiveFolder
import com.ember.mobile.ui.Rule
import com.ember.mobile.ui.Thumb
import com.ember.mobile.ui.Ticket
import com.ember.mobile.ui.TransferFolder
import com.ember.mobile.ui.folderInset

/**
 * Asking for files is the point of this screen. Opening a ticket someone sent comes second.
 * [onAsk] is null in builds where asking is not ready; then opening takes the first place.
 */
@Composable
fun ReceiveScreen(
    notice: Notice?,
    tabs: @Composable () -> Unit,
    onSettings: () -> Unit,
    onAsk: (() -> Unit)?,
    onScan: () -> Unit,
    onPaste: () -> Unit,
) {
    val colors = EmberTheme.colors
    Page(bar = { HomeBar(onSettings) }, notice = notice, tabs = tabs) {
        Display(stringResource(R.string.receive_title), Modifier.padding(top = 4.dp))
        ReceiveFolder(stringResource(R.string.receive_folder), Modifier.padding(horizontal = folderInset() / 2))
        Spacer(Modifier.height(10.dp))
        if (onAsk != null) {
            BlockButton(stringResource(R.string.action_ask), onAsk, icon = EmberIcons.ArrowOut, iconAfter = true, large = true)
            QuietPair(
                { QuietAction(stringResource(R.string.action_scan), EmberIcons.Scan, onScan, it) },
                { QuietAction(stringResource(R.string.action_paste), EmberIcons.Link, onPaste, it) },
                Modifier.padding(top = 8.dp),
            )
            Rule(colors.rule, Modifier.padding(top = 10.dp, bottom = 20.dp))
            Text(stringResource(R.string.ask_how), Modifier.padding(bottom = 6.dp).semantics { heading() }, style = EmberType.title)
            for ((number, step) in listOf(R.string.ask_step_show, R.string.ask_step_compare, R.string.ask_step_arrive).withIndex()) {
                Row(Modifier.padding(vertical = 11.dp)) {
                    Fact("${number + 1}", Modifier.width(34.dp).padding(top = 1.dp), colors.accentText)
                    Text(stringResource(step), style = EmberType.body)
                }
            }
        } else {
            BlockButton(stringResource(R.string.action_scan), onScan, icon = EmberIcons.Scan, large = true)
            QuietAction(stringResource(R.string.action_paste), EmberIcons.Link, onPaste, Modifier.fillMaxWidth().padding(top = 8.dp))
            Rule(colors.rule, Modifier.padding(top = 10.dp, bottom = 18.dp))
            Note(stringResource(R.string.open_note))
        }
    }
}

@Composable
fun LinkScreen(
    link: String,
    onLink: (String) -> Unit,
    broken: Boolean,
    locked: Boolean,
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
    val colors = EmberTheme.colors
    Page(
        bar = { BackBar(stringResource(R.string.open_title), onBack) },
        notice = notice,
        actions = {
            BlockButton(
                stringResource(R.string.action_check_link), onCheck,
                enabled = !busy && !blocked && !broken && link.isNotBlank() && (!locked || passphrase.isNotEmpty()),
            )
            BlockButton(stringResource(R.string.action_scan), onScan, style = ButtonStyle.Outline, icon = EmberIcons.Scan, enabled = !busy)
        },
    ) {
        Display(stringResource(R.string.link_title), Modifier.padding(bottom = 22.dp))
        LineField(
            link, onLink, stringResource(R.string.field_link), lines = 3, mono = true, enabled = !busy,
            problem = if (broken) stringResource(R.string.link_incomplete) else null,
        )
        if (locked) {
            LineField(passphrase, onPassphrase, stringResource(R.string.field_sender_passphrase), Modifier.padding(top = 22.dp), password = true, enabled = !busy)
        }
        if (blocked) {
            Rule(colors.rule, Modifier.padding(top = 22.dp))
            ItemRow(stringResource(R.string.blocked_title), null, note = stringResource(R.string.blocked_note), leading = { EmberIcon(EmberIcons.Block, null) }) {
                QuietAction(stringResource(R.string.action_unblock), EmberIcons.Check, onUnblock)
            }
        }
    }
}

@Composable
fun ScanScreen(onLink: (String) -> Unit, onError: () -> Unit, onBack: () -> Unit) {
    Page(bar = { BackBar(stringResource(R.string.action_scan), onBack) }, scrolls = false) {
        Display(stringResource(R.string.scan_title), Modifier.padding(bottom = 18.dp))
        QrScanner(onLink, onError, Modifier.fillMaxSize().background(EmberTheme.colors.raised))
    }
}

/** What the relay says about a transfer before anything is opened. */
@Composable
fun FoundScreen(
    opensOnce: Boolean,
    left: String,
    size: String,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onOpen: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
) {
    Page(
        bar = { BackBar(stringResource(R.string.open_title), onBack) },
        notice = notice,
        actions = {
            BlockButton(stringResource(if (busy) R.string.action_opening else R.string.action_open), onOpen, style = ButtonStyle.Vermilion, enabled = !busy)
        },
    ) {
        Display(stringResource(if (opensOnce) R.string.found_once else R.string.found_many), Modifier.padding(bottom = 22.dp))
        Ticket(
            torn = false,
            onPaper = true,
            modifier = Modifier.padding(horizontal = 6.dp),
            stub = { TicketStub(stringResource(R.string.found_name), stringResource(R.string.found_size, size)) },
            body = {
                Column {
                    TicketFact(EmberIcons.Clock, left)
                    Rule(EmberTheme.colors.ticketInk.copy(alpha = 0.22f))
                    TicketFact(EmberIcons.Eye, stringResource(if (opensOnce) R.string.found_once_fact else R.string.found_many_fact))
                }
            },
        )
        Note(stringResource(if (opensOnce) R.string.found_once_note else R.string.found_many_note), Modifier.padding(top = 26.dp), EmberTheme.colors.ink)
        ReportActions(!busy, onReport, onBlock)
    }
}

/** An opened transfer: a [message], one file, or several files that the sender called [title]. */
@Composable
fun OpenedScreen(
    message: String?,
    files: List<UiFile>,
    title: String?,
    facts: String,
    opensOnce: Boolean,
    notice: Notice?,
    busy: Boolean,
    onDone: () -> Unit,
    onSave: (UiFile) -> Unit,
    onSaveAll: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
    onChat: (() -> Unit)? = null,
) {
    val colors = EmberTheme.colors
    val single = files.singleOrNull()?.takeIf { title == null }
    val waiting = files.filterNot { it.saved }
    Page(
        bar = { CloseBar(onDone) },
        notice = notice,
        actions = {
            when {
                waiting.isEmpty() -> BlockButton(stringResource(R.string.action_done), onDone, enabled = !busy)
                single != null -> BlockButton(stringResource(R.string.action_save_file), { onSave(single) }, style = ButtonStyle.Vermilion, icon = EmberIcons.Receive, enabled = !busy)
                else -> BlockButton(
                    if (waiting.size == files.size) stringResource(R.string.action_save_all) else pluralStringResource(R.plurals.action_save_rest, waiting.size, waiting.size),
                    onSaveAll, style = ButtonStyle.Vermilion, icon = EmberIcons.Folder, enabled = !busy,
                )
            }
            onChat?.let { BlockButton(stringResource(R.string.thread_join), it, style = ButtonStyle.Outline, icon = EmberIcons.Message, enabled = !busy) }
        },
    ) {
        Display(
            title ?: stringResource(if (message != null) R.string.opened_message else if (waiting.isEmpty()) R.string.opened_saved else R.string.opened_file),
            Modifier.padding(bottom = if (title == null) 20.dp else 4.dp),
        )
        if (title != null) Fact(facts, Modifier.padding(bottom = 14.dp), colors.ink)
        if (message != null) {
            Rule(colors.rule)
            SelectionContainer { Text(message, Modifier.padding(vertical = 18.dp), style = EmberType.item.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, lineHeight = EmberType.title.lineHeight * 1.12f)) }
            Rule(colors.rule)
        } else {
            TransferFolder(
                files.map { FolderItem(it.id, it.name, it.preview) }, pluralStringResource(R.plurals.folder_files, files.size, files.size),
                Modifier.padding(horizontal = 34.dp + folderInset() / 2),
            )
            Rule(colors.rule, Modifier.padding(top = 16.dp))
            files.forEachIndexed { index, file ->
                if (index > 0) Rule(modifier = Modifier.padding(start = 73.dp))
                ItemRow(file.name, file.size, leading = { Thumb(file.name, file.preview) }) {
                    when {
                        single != null -> Unit
                        file.saved -> SavedMark()
                        else -> QuietAction(stringResource(R.string.action_save), EmberIcons.Receive, { onSave(file) }, enabled = !busy)
                    }
                }
            }
            if (single == null) Rule()
        }
        Note(stringResource(if (opensOnce) R.string.opened_once_note else R.string.opened_many_note), Modifier.padding(top = 14.dp))
        ReportActions(!busy, onReport, onBlock)
    }
}

@Composable
private fun SavedMark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        EmberIcon(EmberIcons.Check, null, Modifier.padding(end = 8.dp), 18.dp)
        Text(stringResource(R.string.opened_saved), style = EmberType.body)
    }
}

@Composable
private fun ReportActions(enabled: Boolean, onReport: () -> Unit, onBlock: () -> Unit) {
    Row(Modifier.padding(top = 16.dp)) {
        QuietAction(stringResource(R.string.action_report), EmberIcons.Flag, onReport, Modifier.padding(end = 26.dp), enabled)
        QuietAction(stringResource(R.string.action_block), EmberIcons.Block, onBlock, enabled = enabled)
    }
}
