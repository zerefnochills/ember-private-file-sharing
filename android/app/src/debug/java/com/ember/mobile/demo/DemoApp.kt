package com.ember.mobile.demo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ember.mobile.DropState
import com.ember.mobile.ImagePreparer
import com.ember.mobile.R
import com.ember.mobile.today
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.BlockButton
import com.ember.mobile.ui.ButtonStyle
import com.ember.mobile.ui.DemoStrip
import com.ember.mobile.ui.Display
import com.ember.mobile.ui.EmberIcon
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.ItemRow
import com.ember.mobile.ui.Note
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.Rule
import com.ember.mobile.ui.Tab
import com.ember.mobile.ui.TabBar
import com.ember.mobile.ui.Thumb
import com.ember.mobile.ui.screens.ActivityScreen
import com.ember.mobile.ui.screens.DetailsScreen
import com.ember.mobile.ui.screens.FoundScreen
import com.ember.mobile.ui.screens.MatchCodeScreen
import com.ember.mobile.ui.screens.MessageScreen
import com.ember.mobile.ui.screens.OpenedScreen
import com.ember.mobile.ui.screens.Preparation
import com.ember.mobile.ui.screens.PrepareEditor
import com.ember.mobile.ui.screens.PrepareScreen
import com.ember.mobile.ui.screens.ReceiptScreen
import com.ember.mobile.ui.screens.ReceiveScreen
import com.ember.mobile.ui.screens.ReceivedFolderScreen
import com.ember.mobile.ui.screens.RequestEnd
import com.ember.mobile.ui.screens.RequestEndedScreen
import com.ember.mobile.ui.screens.SenderState
import com.ember.mobile.ui.screens.SendersScreen
import com.ember.mobile.ui.screens.RequestOpenScreen
import com.ember.mobile.ui.screens.RequestSetupScreen
import com.ember.mobile.ui.screens.SendOptions
import com.ember.mobile.ui.screens.SendScreen
import com.ember.mobile.ui.screens.SettingsItem
import com.ember.mobile.ui.screens.SettingsScreen
import com.ember.mobile.ui.screens.TicketScreen
import com.ember.mobile.ui.screens.UiFile
import com.ember.mobile.ui.screens.UiTransfer
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class DemoPlace { Tabs, Pick, Message, Details, Prepare, Ticket, RequestSetup, RequestOpen, Match, Folder, Found, Opened, Receipt, Settings }

/** The demo with its strip, where the situations of a request can be chosen. */
@Composable
fun Demo(onLeave: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    DemoStrip(stringResource(R.string.situations_action), { choosing = true }) {
        DemoApp(choosing = choosing, onChosen = { choosing = false }, onLeave = onLeave)
    }
}

/** The approved flow end to end, with pretend waiting times. Nothing here talks to a relay. */
@Composable
fun DemoApp(start: DemoPlace = DemoPlace.Tabs, choosing: Boolean = false, onChosen: () -> Unit = {}, onLeave: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val data = remember { DemoData(context) }
    val scope = rememberCoroutineScope()
    var place by remember { mutableStateOf(start) }
    var tab by remember { mutableStateOf(Tab.Send) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf(emptyList<UiFile>()) }
    var name by remember { mutableStateOf("Studio assets") }
    var options by remember { mutableStateOf(SendOptions()) }
    var message by remember { mutableStateOf("") }
    var preparation by remember { mutableStateOf(Preparation()) }
    var printed by remember { mutableStateOf(false) }
    var transfers by remember { mutableStateOf(data.transfers) }
    var receipt by remember { mutableStateOf("t1") }
    var label by remember { mutableStateOf("Rental documents") }
    var minutes by remember { mutableStateOf(60) }
    val request = remember { DemoRequest(data, scope) }
    var picked by remember { mutableStateOf<String?>(null) }
    var answering by remember { mutableStateOf<String?>(null) }

    fun go(next: DemoPlace) {
        notice = null
        place = next
    }

    fun later(text: Int, wait: Long = 1_100, then: () -> Unit) {
        busy = true
        notice = Notice(resources.getString(text), Notice.Kind.Busy)
        scope.launch {
            delay(wait)
            busy = false
            notice = null
            then()
        }
    }

    fun say(text: Int) {
        notice = Notice(resources.getString(text))
    }

    if (choosing) {
        BackHandler(onBack = onChosen)
        return SituationPicker(onChosen) { situation ->
            onChosen()
            picked = null
            request.open(situation)
            go(DemoPlace.RequestOpen)
        }
    }

    fun leaveRequest() {
        request.stop()
        go(DemoPlace.Tabs)
    }

    BackHandler {
        when (place) {
            DemoPlace.Tabs -> if (tab == Tab.Send) onLeave() else tab = Tab.Send
            DemoPlace.Prepare -> go(DemoPlace.Details)
            DemoPlace.Folder -> go(DemoPlace.RequestOpen)
            DemoPlace.Match -> go(DemoPlace.RequestOpen)
            DemoPlace.RequestOpen -> leaveRequest()
            else -> go(DemoPlace.Tabs)
        }
    }
    val tabs = @Composable {
        TabBar(tab) {
            tab = it
            go(DemoPlace.Tabs)
        }
    }
    val settings = { go(DemoPlace.Settings) }
    val open: (UiTransfer) -> Unit = {
        receipt = it.id
        go(DemoPlace.Receipt)
    }

    when (place) {
        DemoPlace.Tabs -> when (tab) {
            Tab.Send -> SendScreen(
                files, transfers, notice, busy, tabs, settings,
                onAddFiles = { go(DemoPlace.Pick) }, onMessage = { go(DemoPlace.Message) }, onPhotos = { go(DemoPlace.Pick) },
                onContinue = { go(DemoPlace.Details) }, onClear = { files = emptyList() },
                onViewAll = { tab = Tab.Activity }, onOpen = open,
            )
            Tab.Receive -> ReceiveScreen(
                notice, tabs, settings, onAsk = { go(DemoPlace.RequestSetup) }, onScan = { go(DemoPlace.Found) }, onPaste = { go(DemoPlace.Found) },
            )
            Tab.Activity -> ActivityScreen(transfers, notice, busy, tabs, settings, open) { later(R.string.busy_checking) {} }
        }
        DemoPlace.Pick -> SamplePicker(data.all, files, { go(DemoPlace.Tabs) }) { chosen ->
            go(DemoPlace.Tabs)
            // One after another, so each sheet can be seen going in.
            scope.launch {
                files = files.filter { it in chosen }
                for (file in chosen.filterNot { it in files }) {
                    files = files + file
                    delay(170)
                }
            }
        }
        DemoPlace.Message -> MessageScreen(message, { message = it }, options, { options = it }, notice, busy, { go(DemoPlace.Tabs) }) {
            name = resources.getString(R.string.message_name)
            printed = false
            later(R.string.progress_encrypt_demo) { go(DemoPlace.Ticket) }
        }
        DemoPlace.Details -> DetailsScreen(
            name, { name = it }, files, facts(files), options, { options = it }, notice, busy, { go(DemoPlace.Tabs) },
            onRemove = {
                files = files - it
                if (files.isEmpty()) go(DemoPlace.Tabs)
            },
            onPrepare = { file -> if (file.id == "specimen") go(DemoPlace.Prepare) else say(R.string.demo_refused) },
            onCreate = {
                printed = false
                later(R.string.progress_encrypt_demo) { go(DemoPlace.Ticket) }
            },
        )
        // Real processing, on the sample card only.
        DemoPlace.Prepare -> PrepareScreen(data.specimenPicture, remember(place) { PrepareEditor(preparation) }, today(), notice, { go(DemoPlace.Details) }) { next ->
            preparation = next
            val copy = ImagePreparer.render(data.specimenPicture, next.covers, next.stamp).asImageBitmap()
            files = files.map { if (it.id == "specimen") it.copy(name = resources.getString(R.string.prepared_name), preview = copy) else it }
            go(DemoPlace.Details)
        }
        DemoPlace.Ticket -> TicketScreen(
            name, facts(files), DemoData.LINK, options.minutes, options.opensOnce, options.locked, printed, { printed = true }, notice,
            onClose = {
                files = emptyList()
                go(DemoPlace.Tabs)
            },
            onShare = { say(R.string.demo_shared) }, onCopy = { say(R.string.demo_link_copied) },
        )
        DemoPlace.RequestSetup -> RequestSetupScreen(label, { label = it }, minutes, { minutes = it }, { go(DemoPlace.Tabs) }) {
            picked = null
            request.open()
            go(DemoPlace.RequestOpen)
        }
        DemoPlace.RequestOpen, DemoPlace.Match, DemoPlace.Folder -> {
            val end = request.end
            val ready = request.senders.filter { it.state == SenderState.Ready }
            val again = {
                picked = null
                request.open()
                go(DemoPlace.RequestOpen)
            }

            fun compare() {
                // One person at a time gets the whole screen, and keeps it until they are answered.
                // Otherwise the screen could change under a finger that is about to say yes.
                answering = request.senders.filter { it.state == SenderState.Ready }.singleOrNull()?.id
                go(DemoPlace.Match)
            }
            val current = ready.firstOrNull { it.id == answering }
            // The first code comes up by itself, because both people are waiting for it.
            LaunchedEffect(request.senders.isEmpty(), place) {
                if (place == DemoPlace.RequestOpen && end == null && request.senders.size == 1 && ready.size == 1) {
                    delay(700)
                    compare()
                }
            }
            when {
                place == DemoPlace.Folder -> ReceivedFolderScreen(
                    label, request.senders, "20:00".takeIf { end == null }, notice, { go(DemoPlace.RequestOpen) }, { say(R.string.demo_saved) },
                ) {
                    request.close(RequestEnd.ClosedByYou)
                    go(DemoPlace.RequestOpen)
                }
                end != null -> RequestEndedScreen(end, request.senders, ::leaveRequest, { go(DemoPlace.Folder) }, again)
                place == DemoPlace.Match && current != null -> MatchCodeScreen(
                    current.code, stringResource(R.string.match_question_receiver), current.offer, if (request.offline) Notice(stringResource(R.string.request_offline), Notice.Kind.Error) else null, request.offline,
                    onMatch = { request.yes(current.id) }, onStop = { request.no(current.id) }, seconds = current.seconds, others = ready.size - 1,
                )
                place == DemoPlace.Match && ready.isNotEmpty() -> SendersScreen(
                    request.senders, request.waiting, picked, { picked = it }, notice, { go(DemoPlace.RequestOpen) },
                    onMatch = {
                        picked = null
                        request.yes(it)
                    },
                    onStop = {
                        picked = null
                        request.no(it)
                    },
                )
                else -> {
                    // Nobody is left to answer: back to the code, where the results are listed.
                    LaunchedEffect(place) { if (place == DemoPlace.Match) go(DemoPlace.RequestOpen) }
                    RequestOpenScreen(
                        label, DemoData.REQUEST, DemoData.ADDRESS, "20:00", request.senders, request.waiting, request.offline,
                        if (request.senders.isEmpty()) Notice(stringResource(R.string.demo_waiting), Notice.Kind.Busy) else notice,
                        ::leaveRequest, ::compare, { go(DemoPlace.Folder) },
                        { request.close(RequestEnd.ClosedByYou) }, request.latest,
                    )
                }
            }
        }
        DemoPlace.Found -> FoundScreen(true, "3h 40m left", "7.6 MB", notice, busy, { go(DemoPlace.Tabs) }, { later(R.string.busy_opening) { go(DemoPlace.Opened) } }, { say(R.string.demo_refused) }, { say(R.string.demo_refused) })
        DemoPlace.Opened -> OpenedScreen(
            null, listOf(data.facade), null, data.facade.size, true, notice, busy, { go(DemoPlace.Tabs) }, { say(R.string.demo_saved) }, {},
            { say(R.string.demo_refused) }, { say(R.string.demo_refused) },
        )
        DemoPlace.Receipt -> {
            val shown = transfers.first { it.id == receipt }
            fun change(state: DropState) {
                transfers = transfers.map { if (it.id == receipt) it.copy(state = state, endedAt = if (state.isOver) "14:32" else null) else it }
            }
            ReceiptScreen(
                shown, notice, busy, { go(DemoPlace.Tabs) },
                // Each question moves the pretend recipient one step on.
                onCheck = { later(R.string.busy_checking, 700) { change(if (shown.state == DropState.Waiting) DropState.Opening else DropState.Opened) } },
                onTakeBack = { later(R.string.busy_working, 700) { change(DropState.Revoked) } },
                onForget = {
                    transfers = transfers.filterNot { it.id == receipt }
                    receipt = transfers.firstOrNull()?.id.orEmpty()
                    go(DemoPlace.Tabs)
                },
            )
        }
        DemoPlace.Settings -> SettingsScreen("demo", SettingsItem.entries - SettingsItem.Demo - SettingsItem.Vectors, "Demo", notice, { go(DemoPlace.Tabs) }) { say(R.string.demo_refused) }
    }
}

@Composable
private fun facts(files: List<UiFile>): String =
    if (files.isEmpty()) "0.1 kB" else LocalResources.current.getQuantityString(R.plurals.files_and_size, files.size, files.size, DemoData.total(files))

@Composable
fun SamplePicker(all: List<UiFile>, chosen: List<UiFile>, onBack: () -> Unit, onAdd: (List<UiFile>) -> Unit) {
    val colors = EmberTheme.colors
    var marked by remember { mutableStateOf(chosen.ifEmpty { all.take(3) }) }
    Page(
        bar = { BackBar("", onBack) },
        actions = { BlockButton(stringResource(R.string.demo_pick_action), { onAdd(all.filter { it in marked }) }, style = ButtonStyle.Vermilion, icon = EmberIcons.Folder, enabled = marked.isNotEmpty()) },
    ) {
        Display(stringResource(R.string.demo_pick_title))
        Note(stringResource(R.string.demo_pick_note), Modifier.padding(top = 6.dp, bottom = 16.dp))
        Rule(colors.rule)
        all.forEachIndexed { index, file ->
            if (index > 0) Rule(modifier = Modifier.padding(start = 73.dp))
            ItemRow(file.name, file.size, onClick = { marked = if (file in marked) marked - file else marked + file }, leading = { Thumb(file.name, file.preview) }) {
                Box(Modifier.size(24.dp).border(1.6.dp, colors.ink), Alignment.Center) { if (file in marked) EmberIcon(EmberIcons.Check, null, size = 18.dp) }
            }
        }
    }
}

@Composable
private fun SituationPicker(onBack: () -> Unit, onPick: (Situation) -> Unit) {
    Page(bar = { BackBar(stringResource(R.string.situations_action), onBack) }) {
        Display(stringResource(R.string.situations_title))
        Note(stringResource(R.string.situations_note), Modifier.padding(top = 6.dp, bottom = 16.dp))
        Rule(EmberTheme.colors.rule)
        for (situation in Situation.entries) {
            ItemRow(stringResource(situation.title), null, note = stringResource(situation.note), onClick = { onPick(situation) })
            Rule()
        }
    }
}
