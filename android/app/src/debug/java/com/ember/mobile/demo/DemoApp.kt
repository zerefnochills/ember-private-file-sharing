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

/** The approved flow end to end, with pretend waiting times. Nothing here talks to a relay. */
@Composable
fun DemoApp(start: DemoPlace = DemoPlace.Tabs, onLeave: () -> Unit) {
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
    var minutes by remember { mutableStateOf(360) }
    var received by remember { mutableStateOf(emptyList<UiFile>()) }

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

    BackHandler {
        when (place) {
            DemoPlace.Tabs -> if (tab == Tab.Send) onLeave() else tab = Tab.Send
            DemoPlace.Prepare -> go(DemoPlace.Details)
            DemoPlace.Folder -> go(DemoPlace.RequestOpen)
            DemoPlace.Match -> go(DemoPlace.RequestOpen)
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
            received = emptyList()
            go(DemoPlace.RequestOpen)
        }
        DemoPlace.RequestOpen -> {
            if (received.isEmpty()) {
                LaunchedEffect(Unit) {
                    notice = Notice(resources.getString(R.string.demo_waiting), Notice.Kind.Busy)
                    delay(3_200)
                    notice = Notice(resources.getString(R.string.demo_connecting))
                    delay(700)
                    go(DemoPlace.Match)
                }
            }
            RequestOpenScreen(label, DemoData.REQUEST, "20:00", received.size, notice, { go(DemoPlace.Tabs) }, { go(DemoPlace.Folder) }) { go(DemoPlace.Tabs) }
        }
        DemoPlace.Match -> MatchCodeScreen(
            DemoData.MATCH, stringResource(R.string.match_question_receiver), stringResource(R.string.demo_offer), notice, busy,
            onMatch = {
                later(R.string.progress_download_demo, 1_400) {
                    go(DemoPlace.Folder)
                    scope.launch {
                        for (file in listOf(data.specimen, data.brief)) {
                            received = received + file
                            delay(260)
                        }
                    }
                }
            },
            onStop = { go(DemoPlace.Tabs) },
        )
        DemoPlace.Folder -> ReceivedFolderScreen(label, received, "20:00", notice, { go(DemoPlace.RequestOpen) }, { say(R.string.demo_saved) }) { go(DemoPlace.Tabs) }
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
