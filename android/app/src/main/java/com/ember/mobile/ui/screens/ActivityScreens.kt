package com.ember.mobile.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ember.mobile.DropState
import com.ember.mobile.R
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.BlockButton
import com.ember.mobile.ui.ButtonStyle
import com.ember.mobile.ui.Display
import com.ember.mobile.ui.EmberIcon
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.EmberType
import com.ember.mobile.ui.FactRow
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.HomeBar
import com.ember.mobile.ui.ItemRow
import com.ember.mobile.ui.Note
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.PurposeStamp
import com.ember.mobile.ui.Rule
import com.ember.mobile.ui.TextAction
import com.ember.mobile.ui.Thumb
import com.ember.mobile.ui.Ticket
import com.ember.mobile.ui.TimeRing
import com.ember.mobile.ui.TransferSlip

/** A transfer in a list or on a receipt. */
data class UiTransfer(
    val id: String,
    val name: String,
    val facts: String,
    val state: DropState,
    val opensOnce: Boolean,
    /** Words such as "4h left", while the time limit is running. */
    val left: String? = null,
    val fractionLeft: Float = 0f,
    /** Clock time of the end, such as "14:32". */
    val endedAt: String? = null,
    /** Clock time of the limit. */
    val until: String = "",
    val received: Boolean = false,
    val preview: ImageBitmap? = null,
    /** False when only the phone's own clock says that the time is up. */
    val confirmed: Boolean = true,
    /** Clock time of the relay's last answer, or null when it has not answered yet. */
    val checkedAt: String? = null,
    /** It ended after someone had begun to open it, so they may have part or all of it. */
    val openingStarted: Boolean = false,
) {
    /** Only while the transfer lasts. Afterwards the list shows a plain sheet. */
    val picture: ImageBitmap? get() = preview.takeUnless { state.isOver }
}

@Composable
fun TransferRow(transfer: UiTransfer, onClick: () -> Unit) {
    val over = transfer.state.isOver
    ItemRow(
        transfer.name,
        if (over) null else transfer.facts,
        note = if (over) stringResource(shortState(transfer.state)) else null,
        onClick = onClick,
        leading = { Thumb(transfer.name, transfer.picture) },
    ) {
        if (transfer.received) EmberIcon(EmberIcons.Receive, stringResource(R.string.received), size = 18.dp, tint = EmberTheme.colors.inkSoft)
        if (!over && transfer.left != null) {
            TimeRing(transfer.fractionLeft, Modifier.padding(end = 9.dp))
            Fact(transfer.left, color = EmberTheme.colors.accentText)
        }
    }
}

/** One or two words for a list. "Opened" appears only for a confirmed opening. */
fun shortState(state: DropState): Int = when (state) {
    DropState.NotChecked, DropState.Waiting -> R.string.short_on_relay
    DropState.Opening -> R.string.short_opening
    DropState.Opened -> R.string.short_opened
    DropState.OpeningLapsed -> R.string.short_lapsed
    DropState.Expired -> R.string.short_expired
    DropState.Revoked -> R.string.short_revoked
    DropState.Removed -> R.string.short_removed
    DropState.GoneUnexplained -> R.string.short_gone
}

@Composable
fun ActivityScreen(
    transfers: List<UiTransfer>,
    notice: Notice?,
    busy: Boolean,
    tabs: @Composable () -> Unit,
    onSettings: () -> Unit,
    onOpen: (UiTransfer) -> Unit,
    onCheck: () -> Unit,
) {
    val colors = EmberTheme.colors
    val (over, live) = transfers.partition { it.state.isOver }
    Page(bar = { HomeBar(onSettings) }, notice = notice, tabs = tabs) {
        Display(stringResource(R.string.activity_title), Modifier.padding(top = 4.dp, bottom = 10.dp))
        if (transfers.isEmpty()) {
            Text(stringResource(R.string.activity_empty), Modifier.padding(top = 6.dp), style = EmberType.title)
            Note(stringResource(R.string.activity_empty_note), Modifier.padding(top = 8.dp))
        }
        for ((title, group) in listOf(R.string.activity_live to live, R.string.activity_over to over)) {
            if (group.isEmpty()) continue
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(title), Modifier.weight(1f).semantics { heading() }, style = EmberType.title)
                if (group === live) TextAction(stringResource(R.string.action_check_all), onCheck, !busy)
            }
            group.forEach { transfer ->
                key(transfer.id) { TransferSlip(transfer, { onOpen(transfer) }, Modifier.padding(bottom = 12.dp)) }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (transfers.isNotEmpty()) {
            Note(stringResource(R.string.activity_note), Modifier.padding(top = 2.dp))
        }
    }
}

/**
 * Everything known about one transfer, and who says so. The ticket tears only for a
 * confirmed opening; other endings are stamped.
 */
@Composable
fun ReceiptScreen(
    transfer: UiTransfer,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onTakeBack: () -> Unit,
    onForget: () -> Unit,
) {
    val state = transfer.state
    Page(
        bar = { BackBar(stringResource(R.string.receipt_title), onBack) },
        notice = notice,
        actions = {
            if (state.isOver) {
                BlockButton(stringResource(R.string.action_forget), onForget, style = ButtonStyle.Outline, enabled = !busy)
            } else {
                BlockButton(stringResource(R.string.action_check), onCheck, style = ButtonStyle.Outline, enabled = !busy)
                BlockButton(stringResource(R.string.action_take_back), onTakeBack, icon = EmberIcons.Close, enabled = !busy)
            }
        },
    ) {
        Display(stringResource(headline(state, transfer.opensOnce)), Modifier.padding(top = 2.dp, bottom = if (state == DropState.Opened) 46.dp else 28.dp))
        Box {
            Ticket(
                torn = state == DropState.Opened,
                onPaper = true,
                modifier = Modifier.padding(horizontal = 6.dp),
                stub = { TicketStub(transfer.name, transfer.facts) },
                body = { ReceiptFacts(transfer) },
            )
            val mark = when (state) {
                DropState.Revoked -> R.string.stamp_taken_back
                DropState.Expired -> R.string.stamp_expired
                DropState.Removed -> R.string.stamp_removed
                else -> null
            }
            if (mark != null) {
                PurposeStamp(stringResource(mark), transfer.endedAt.orEmpty(), Modifier.align(Alignment.BottomEnd).padding(bottom = 24.dp, end = 14.dp), 15.sp)
            }
        }
        // Until there is a final answer, it matters how old the last one is.
        if (!state.isOver || !transfer.confirmed) {
            Note(
                transfer.checkedAt?.let { stringResource(R.string.receipt_checked, it) } ?: stringResource(R.string.receipt_unanswered),
                Modifier.padding(top = 32.dp), EmberTheme.colors.ink,
            )
        }
        if (state == DropState.Opened) Note(stringResource(R.string.receipt_report_limits), Modifier.padding(top = 32.dp), EmberTheme.colors.ink)
        val copies = when {
            state == DropState.Opened -> R.string.receipt_no_longer
            state.isOver -> R.string.receipt_copies
            transfer.opensOnce -> R.string.receipt_cancel_until
            else -> R.string.receipt_cancel_until_many
        }
        Note(stringResource(copies), Modifier.padding(top = if (!state.isOver || !transfer.confirmed || state == DropState.Opened) 8.dp else 32.dp))
    }
}

private fun headline(state: DropState, opensOnce: Boolean): Int = when (state) {
    DropState.NotChecked -> if (opensOnce) R.string.head_waiting_once else R.string.head_unchecked
    DropState.Waiting -> if (opensOnce) R.string.head_waiting_once else R.string.head_waiting
    DropState.Opening -> R.string.head_opening
    DropState.Opened -> R.string.head_opened
    DropState.OpeningLapsed -> R.string.head_lapsed
    DropState.Expired -> R.string.head_expired
    DropState.Revoked -> R.string.head_revoked
    DropState.Removed -> R.string.head_removed
    DropState.GoneUnexplained -> R.string.head_gone
}

@Composable
private fun ReceiptFacts(transfer: UiTransfer) {
    val state = transfer.state
    val at = transfer.endedAt?.let { ", $it" }.orEmpty()
    val opening = when {
        state == DropState.Opened -> stringResource(R.string.fact_open_confirmed) + at
        state == DropState.Opening -> stringResource(R.string.fact_open_started)
        state == DropState.OpeningLapsed -> stringResource(R.string.fact_open_unfinished)
        transfer.openingStarted -> stringResource(R.string.fact_open_cut_short)
        !transfer.opensOnce -> stringResource(R.string.fact_open_unknowable)
        else -> stringResource(R.string.fact_open_none)
    }
    val copy = when (state) {
        DropState.NotChecked -> stringResource(R.string.fact_copy_unchecked)
        DropState.Waiting, DropState.Opening -> stringResource(R.string.fact_copy_kept, transfer.until)
        DropState.GoneUnexplained -> stringResource(R.string.fact_copy_gone)
        // The phone knows by itself that the time ran out. Deletion is only reported by the relay.
        DropState.Expired -> if (transfer.confirmed) stringResource(R.string.fact_copy_deleted) + at else stringResource(R.string.fact_copy_expired, transfer.until)
        else -> stringResource(R.string.fact_copy_deleted) + at
    }
    Column(Modifier.fillMaxWidth()) {
        ReceiptFact(R.string.fact_opening, opening)
        Rule(EmberTheme.colors.ticketInk.copy(alpha = 0.22f))
        ReceiptFact(R.string.fact_copy, copy)
        Rule(EmberTheme.colors.ticketInk.copy(alpha = 0.22f))
        ReceiptFact(R.string.fact_limit, stringResource(R.string.fact_limit_until, transfer.until))
    }
}

@Composable
private fun ReceiptFact(label: Int, value: String) = FactRow(stringResource(label), value, 0.36f, Modifier.padding(vertical = 13.dp))
