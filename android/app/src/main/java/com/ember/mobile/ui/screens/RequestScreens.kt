package com.ember.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.ember.mobile.ui.FactRow
import com.ember.mobile.ui.FolderItem
import com.ember.mobile.ui.ItemRow
import com.ember.mobile.ui.LineField
import com.ember.mobile.ui.Note
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.Progress
import com.ember.mobile.ui.QuietAction
import com.ember.mobile.ui.Rule
import com.ember.mobile.ui.roomForText
import com.ember.mobile.ui.Thumb
import com.ember.mobile.ui.Ticket
import com.ember.mobile.ui.TransferFolder
import com.ember.mobile.ui.folderInset

/** What is known about one sender of an open request. */
enum class SenderState {
    /** Both screens show a code. Nobody has confirmed yet. */
    Ready,
    WaitingForThem,
    Arriving,
    Arrived,
    NeverArrived,

    // Nothing was sent in any of these.
    YouStopped,
    TheyStopped,
    CodesDiffer,
    TimedOut,
    Lost,
    RequestClosed,

    /** Taken back after it had arrived on the relay. */
    Cancelled,
    ;

    /** Something the person has to act on, or can still expect. */
    val isLive: Boolean get() = this == Ready || this == WaitingForThem || this == Arriving
}

/** One sender. Senders never see each other; only the person who asked sees this list. */
@Immutable
data class UiSender(
    val id: String,
    val code: String,
    /** Number, size and kinds of files. Never names or previews before the codes are confirmed. */
    val offer: String,
    val state: SenderState,
    /** Seconds left to compare. */
    val seconds: Int = 0,
    val progress: Float = 0f,
    /** Until when this sender lets their files be opened. Has nothing to do with the request. */
    val until: String = "",
    val files: List<UiFile> = emptyList(),
)

enum class RequestEnd { Expired, ClosedByYou, TooManyTries }

@Composable
fun RequestSetupScreen(
    label: String,
    onLabel: (String) -> Unit,
    minutes: Int,
    onMinutes: (Int) -> Unit,
    onBack: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = EmberTheme.colors
    Page(
        bar = { BackBar(stringResource(R.string.ask_title), onBack) },
        actions = {
            BlockButton(stringResource(R.string.action_open_request), onOpen, style = ButtonStyle.Vermilion, icon = EmberIcons.ArrowOut, iconAfter = true, enabled = label.isNotBlank())
        },
    ) {
        Display(stringResource(R.string.request_setup_title), Modifier.padding(top = 4.dp, bottom = 26.dp))
        LineField(label, onLabel, stringResource(R.string.field_request_label), hint = stringResource(R.string.field_request_hint))
        Note(stringResource(R.string.request_label_note), Modifier.padding(top = 10.dp, bottom = 26.dp))
        Rule(colors.rule)
        ExpiryRuler(stringResource(R.string.request_open_for), minutes, onMinutes, Modifier.padding(top = 20.dp))
        Note(stringResource(R.string.request_two_times), Modifier.padding(top = 4.dp, bottom = 16.dp))
        Rule(colors.rule)
        RequestTerm(R.string.request_accepts, R.string.request_accepts_value)
        Rule()
        RequestTerm(R.string.request_control, R.string.request_control_value)
        Rule()
        RequestTerm(R.string.request_check, R.string.request_check_value)
        Rule()
    }
}

@Composable
private fun RequestTerm(label: Int, value: Int) =
    FactRow(stringResource(label), stringResource(value), 0.32f, Modifier.padding(vertical = 16.dp), EmberTheme.colors.inkSoft)

/** The screen that is held up to someone. Everything else is out of the way. */
@Composable
fun RequestOpenScreen(
    label: String,
    code: String,
    /** The relay's address. Comparing it is the main protection against a copied website. */
    address: String,
    until: String,
    senders: List<UiSender>,
    waiting: Int,
    offline: Boolean,
    notice: Notice?,
    onLeave: () -> Unit,
    onCompare: () -> Unit,
    onFolder: () -> Unit,
    onCloseRequest: () -> Unit,
    /** Whose answer changed last. It is said above the buttons, because the list is below the QR code. */
    latest: UiSender? = null,
) {
    val colors = EmberTheme.colors
    val ready = senders.count { it.state == SenderState.Ready }
    val arrived = senders.count { it.state == SenderState.Arrived }
    // On a small screen, or with large text, the address and the code go before everything else.
    val short = roomForText() < 640
    val close = @Composable { BlockButton(stringResource(R.string.action_close_request), onCloseRequest, style = ButtonStyle.SignalOutline) }
    Page(
        bar = { CloseBar(onLeave) },
        signal = true,
        notice = when {
            offline -> Notice(stringResource(R.string.request_offline), Notice.Kind.Error)
            latest != null && latest.state != SenderState.Ready -> senderNotice(latest)
            else -> notice
        },
        actions = {
            if (ready > 0 && !offline) {
                BlockButton(pluralStringResource(R.plurals.action_compare, ready, ready), onCompare, style = ButtonStyle.SignalInk, icon = EmberIcons.Eye)
            } else if (arrived > 0) {
                BlockButton(stringResource(R.string.action_open_received), onFolder, style = ButtonStyle.SignalInk, icon = EmberIcons.Folder)
            }
            if (!short) close()
        },
    ) {
        if (short) {
            Text(stringResource(R.string.request_open_title), Modifier.padding(bottom = 14.dp).semantics { heading() }, style = EmberType.title)
        } else {
            Display(stringResource(R.string.request_open_title), Modifier.padding(bottom = 22.dp))
        }
        val facts = @Composable { TicketStub(label, stringResource(R.string.request_until, until), EmberIcons.Receive) }
        val compared = @Composable {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                // In one piece, because people compare it.
                Text(stringResource(R.string.request_address), style = EmberType.label)
                BasicText(
                    address, Modifier.padding(top = 1.dp), EmberType.title.copy(color = colors.ticketInk),
                    maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(12.sp, EmberType.title.fontSize),
                )
            }
        }
        // Under the QR code, unless the screen is so short that it would be cut off there.
        val addressFirst = roomForText() < 420
        Ticket(
            torn = false,
            modifier = Modifier.padding(horizontal = 10.dp),
            stub = { if (addressFirst) compared() else facts() },
            body = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (short && !addressFirst) Box(Modifier.padding(bottom = 14.dp)) { compared() }
                    QrCode(code, stringResource(R.string.qr_request), Modifier.fillMaxWidth(0.86f))
                    if (!short) Box(Modifier.padding(top = 14.dp)) { compared() }
                    if (addressFirst) Box(Modifier.padding(top = 16.dp)) { facts() }
                }
            },
        )
        if (senders.isNotEmpty() || waiting > 0) {
            Column(Modifier.padding(top = 22.dp), Arrangement.spacedBy(10.dp)) {
                for (sender in senders.sortedBy { !it.state.isLive }) SenderCard(sender)
                if (waiting > 0) Text(pluralStringResource(R.plurals.senders_waiting, waiting, waiting), Modifier.padding(top = 4.dp), style = EmberType.note)
            }
        }
        if (short) Box(Modifier.padding(top = 28.dp)) { close() }
    }
}

/** A slip for one sender: the code they read out, and what is known in words. */
@Composable
fun SenderCard(sender: UiSender, modifier: Modifier = Modifier, selected: Boolean? = null, onSelect: () -> Unit = {}) {
    val colors = EmberTheme.colors
    val spoken = sender.code.filter(Char::isDigit).toList().joinToString(" ")
    val faded = !sender.state.isLive && sender.state != SenderState.Arrived
    Column(
        modifier.fillMaxWidth().background(colors.ticket)
            .border(if (selected == true) 2.5.dp else 1.dp, if (selected == true) colors.vermilion else colors.ticketInk.copy(alpha = 0.3f))
            .then(if (selected == null) Modifier.semantics(mergeDescendants = true) {} else Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect))
            .padding(horizontal = 16.dp, vertical = 13.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.ticketInk.copy(alpha = if (faded) 0.66f else 1f)) {
            Text(sender.code, Modifier.semantics { contentDescription = spoken }, style = EmberType.fact.copy(fontSize = if (selected == null) 21.sp else 34.sp, lineHeight = if (selected == null) 26.sp else 40.sp))
            Text(senderWords(sender), style = EmberType.body)
            if (sender.state == SenderState.Ready) {
                Text(sender.offer, style = EmberType.note)
                Text(stringResource(R.string.sender_seconds, sender.seconds / 60, sender.seconds % 60), Modifier.clearAndSetSemantics {}, style = EmberType.fact)
            }
            if (sender.state == SenderState.Arriving) Progress(sender.progress, colors.ticketInk)
        }
    }
}

@Composable
private fun senderNotice(sender: UiSender) = Notice(
    stringResource(R.string.sender_notice, sender.code, senderWords(sender)),
    when (sender.state) {
        SenderState.WaitingForThem, SenderState.Arriving -> Notice.Kind.Busy
        SenderState.Ready, SenderState.Arrived -> Notice.Kind.Info
        else -> Notice.Kind.Error
    },
    sender.progress.takeIf { sender.state == SenderState.Arriving },
)

@Composable
fun senderWords(sender: UiSender): String = when (sender.state) {
    SenderState.Ready -> stringResource(R.string.sender_ready)
    SenderState.WaitingForThem -> stringResource(R.string.sender_waiting)
    SenderState.Arriving -> stringResource(R.string.sender_arriving)
    SenderState.Arrived -> stringResource(R.string.sender_arrived, sender.until)
    SenderState.NeverArrived -> stringResource(R.string.sender_never)
    SenderState.YouStopped -> stringResource(R.string.sender_you_stopped)
    SenderState.TheyStopped -> stringResource(R.string.sender_they_stopped)
    SenderState.CodesDiffer -> stringResource(R.string.sender_differ)
    SenderState.TimedOut -> stringResource(R.string.sender_timed_out)
    SenderState.Lost -> stringResource(R.string.sender_lost)
    SenderState.RequestClosed -> stringResource(R.string.sender_request_closed)
    SenderState.Cancelled -> stringResource(R.string.sender_cancelled)
}

/** Both people compare the code before anything is sent. */
@Composable
fun MatchCodeScreen(
    code: String,
    question: String,
    offer: String,
    notice: Notice?,
    busy: Boolean,
    onMatch: () -> Unit,
    onStop: () -> Unit,
    seconds: Int? = null,
    /** Others who are ready. This screen stays on one person until they are answered. */
    others: Int = 0,
) {
    val colors = EmberTheme.colors
    val spoken = code.filter(Char::isDigit).toList().joinToString(" ")
    val short = roomForText() < 420
    Page(
        notice = notice,
        // The code has to be read before anyone says yes, so the buttons come after it.
        actionsFollow = short,
        actions = {
            BlockButton(stringResource(R.string.action_match), onMatch, style = ButtonStyle.Vermilion, icon = EmberIcons.Check, enabled = !busy)
            BlockButton(stringResource(R.string.action_no_match), onStop, style = ButtonStyle.Outline, enabled = !busy)
        },
    ) {
        Display(question, Modifier.padding(top = if (short) 14.dp else 58.dp, bottom = if (short) 14.dp else 26.dp))
        Rule(colors.rule)
        // One line whatever the text size: a code that breaks is hard to compare.
        BasicText(
            code, Modifier.padding(vertical = if (short) 12.dp else 26.dp).semantics { contentDescription = spoken }, EmberType.code.copy(color = colors.ink),
            maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(20.sp, EmberType.code.fontSize),
        )
        Rule(colors.rule)
        Text(offer, Modifier.padding(top = 22.dp), style = EmberType.item)
        if (seconds != null) Fact(stringResource(R.string.sender_seconds, seconds / 60, seconds % 60), Modifier.padding(top = 4.dp).clearAndSetSemantics {})
        Row(Modifier.padding(top = 16.dp)) {
            EmberIcon(EmberIcons.Alert, null, Modifier.padding(end = 10.dp, top = 1.dp), 19.dp, colors.accentText)
            Note(stringResource(R.string.match_warning), color = colors.ink)
        }
        if (others > 0) Note(pluralStringResource(R.plurals.match_others, others, others), Modifier.padding(top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** Several people are ready. Each reads out their code, and the matching card is answered. */
@Composable
fun SendersScreen(
    senders: List<UiSender>,
    waiting: Int,
    selected: String?,
    onSelect: (String) -> Unit,
    notice: Notice?,
    onBack: () -> Unit,
    onMatch: (String) -> Unit,
    onStop: (String) -> Unit,
) {
    val ready = senders.filter { it.state == SenderState.Ready }
    val others = senders - ready.toSet()
    val chosen = ready.firstOrNull { it.id == selected }
    Page(
        bar = { BackBar(stringResource(R.string.senders_title), onBack) },
        notice = notice,
        actionsFollow = roomForText() < 420,
        actions = {
            BlockButton(
                if (chosen == null) stringResource(R.string.action_pick_code) else stringResource(R.string.action_match_named, chosen.code),
                { chosen?.let { onMatch(it.id) } }, style = ButtonStyle.Vermilion, icon = if (chosen == null) null else EmberIcons.Check, enabled = chosen != null,
            )
            BlockButton(stringResource(R.string.action_no_match), { chosen?.let { onStop(it.id) } }, style = ButtonStyle.Outline, enabled = chosen != null)
        },
    ) {
        Display(stringResource(R.string.senders_question), Modifier.padding(top = 4.dp))
        Note(stringResource(R.string.senders_note), Modifier.padding(top = 10.dp, bottom = 20.dp))
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(12.dp)) {
            for (sender in ready) SenderCard(sender, selected = sender.id == selected, onSelect = { onSelect(sender.id) })
        }
        if (waiting > 0) Note(pluralStringResource(R.plurals.senders_waiting, waiting, waiting), Modifier.padding(top = 14.dp))
        if (others.isNotEmpty()) {
            Text(stringResource(R.string.senders_answered), Modifier.padding(top = 26.dp, bottom = 10.dp).semantics { heading() }, style = EmberType.title)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (sender in others) SenderCard(sender) }
        }
    }
}

/** Nobody can start sending any more. What has arrived is not affected. */
@Composable
fun RequestEndedScreen(end: RequestEnd, senders: List<UiSender>, onBack: () -> Unit, onFolder: () -> Unit, onNew: () -> Unit) {
    val arrived = senders.count { it.state == SenderState.Arrived || it.state == SenderState.Arriving }
    Page(
        bar = { BackBar(stringResource(R.string.ask_title), onBack) },
        actions = {
            if (arrived > 0) BlockButton(stringResource(R.string.action_open_received), onFolder, icon = EmberIcons.Folder)
            BlockButton(stringResource(R.string.action_new_code), onNew, style = if (arrived > 0) ButtonStyle.Outline else ButtonStyle.Vermilion)
        },
    ) {
        Display(
            stringResource(
                when (end) {
                    RequestEnd.Expired -> R.string.request_expired
                    RequestEnd.ClosedByYou -> R.string.request_closed
                    RequestEnd.TooManyTries -> R.string.request_paused
                },
            ),
            Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        Note(stringResource(if (end == RequestEnd.TooManyTries) R.string.request_paused_note else R.string.request_ended_note), color = EmberTheme.colors.ink)
        if (arrived > 0) Note(stringResource(R.string.request_ended_files), Modifier.padding(top = 10.dp))
        if (senders.isNotEmpty()) {
            Column(Modifier.padding(top = 24.dp), Arrangement.spacedBy(10.dp)) { for (sender in senders) SenderCard(sender) }
        }
    }
}

/** What has arrived, kept apart by sender, because each chose their own time limit. */
@Composable
fun ReceivedFolderScreen(
    label: String,
    senders: List<UiSender>,
    until: String?,
    notice: Notice?,
    onBack: () -> Unit,
    onSave: (UiFile) -> Unit,
    onCloseRequest: () -> Unit,
) {
    val colors = EmberTheme.colors
    val arrived = senders.filter { it.state == SenderState.Arrived }
    val files = arrived.flatMap { it.files }
    Page(
        bar = { BackBar(stringResource(R.string.folder_title), onBack) },
        notice = notice,
        actions = if (until == null) null else ({ BlockButton(stringResource(R.string.action_close_request), onCloseRequest, style = ButtonStyle.Outline) }),
    ) {
        Display(label)
        Fact(if (until == null) stringResource(R.string.request_closed) else stringResource(R.string.request_until, until), Modifier.padding(top = 4.dp), colors.ink)
        TransferFolder(
            files.map { FolderItem(it.id, it.name, it.preview) },
            if (files.isEmpty()) stringResource(R.string.folder_empty) else pluralStringResource(R.plurals.folder_files, files.size, files.size),
            Modifier.padding(start = 34.dp, end = 34.dp, top = 14.dp).padding(horizontal = folderInset() / 2),
        )
        Rule(colors.rule, Modifier.padding(top = 16.dp))
        if (files.isEmpty()) {
            Text(stringResource(R.string.folder_waiting), Modifier.padding(top = 16.dp), style = EmberType.title)
            Note(stringResource(R.string.folder_waiting_note), Modifier.padding(top = 6.dp))
        }
        for (sender in arrived) {
            Text(stringResource(R.string.folder_from, sender.code), Modifier.padding(top = 20.dp).semantics { heading() }, style = EmberType.title)
            Fact(stringResource(R.string.folder_until, sender.until), Modifier.padding(top = 2.dp, bottom = 8.dp), colors.accentText)
            for (file in sender.files) {
                Rule(modifier = Modifier)
                ItemRow(file.name, file.size, leading = { Thumb(file.name, file.preview) }) {
                    QuietAction(stringResource(R.string.action_save), EmberIcons.Receive, { onSave(file) })
                }
            }
            Rule(colors.rule)
        }
        if (files.isNotEmpty()) Note(stringResource(R.string.folder_note), Modifier.padding(top = 14.dp))
        for (sender in senders.filter { it.state == SenderState.Cancelled }) SenderCard(sender, Modifier.padding(top = 14.dp))
    }
}
