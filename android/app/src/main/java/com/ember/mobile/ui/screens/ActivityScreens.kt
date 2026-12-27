package com.ember.mobile.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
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
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.HomeBar
import com.ember.mobile.ui.ItemRow
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.PurposeStamp
import com.ember.mobile.ui.Rule
import com.ember.mobile.ui.Thumb
import com.ember.mobile.ui.Ticket
import com.ember.mobile.ui.TimeRing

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
)

@Composable
fun TransferRow(transfer: UiTransfer, onClick: () -> Unit) {
    val over = transfer.state.isOver
    ItemRow(
        transfer.name,
        if (over) stringResource(shortState(transfer.state)) else transfer.facts,
        onClick = onClick,
        leading = { Thumb(transfer.name, transfer.preview) },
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
    Page(
        bar = { HomeBar(onSettings) }, notice = notice, tabs = tabs,
        actions = if (transfers.isEmpty()) {
            null
        } else {
            { BlockButton(stringResource(R.string.action_check_all), onCheck, style = ButtonStyle.Outline, enabled = !busy) }
        },
    ) {
        Display(stringResource(R.string.activity_title), Modifier.padding(top = 2.dp, bottom = 16.dp))
        Rule(colors.rule)
        if (transfers.isEmpty()) {
            Text(stringResource(R.string.activity_empty), Modifier.padding(top = 18.dp), style = EmberType.title)
            Fact(stringResource(R.string.activity_empty_note), Modifier.padding(top = 6.dp))
        }
        for ((title, group) in listOf(R.string.activity_live to live, R.string.activity_over to over)) {
            if (group.isEmpty()) continue
            Fact(stringResource(title), Modifier.padding(top = 14.dp, bottom = 2.dp))
            group.forEachIndexed { index, transfer ->
                if (index > 0) Rule(modifier = Modifier.padding(start = 73.dp))
                TransferRow(transfer) { onOpen(transfer) }
            }
        }
        if (transfers.isNotEmpty()) {
            Rule(modifier = Modifier.padding(top = 14.dp))
            Fact(stringResource(R.string.activity_note), Modifier.padding(top = 10.dp))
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
                BlockButton(stringResource(R.string.action_take_back), onTakeBack, icon = EmberIcons.TakeBack, enabled = !busy)
            }
        },
    ) {
        Display(stringResource(headline(state, transfer.opensOnce)), Modifier.padding(top = 2.dp, bottom = if (state == DropState.Opened) 44.dp else 28.dp))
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
        Fact(stringResource(R.string.receipt_copies), Modifier.padding(top = 32.dp))
    }
}

private fun headline(state: DropState, opensOnce: Boolean): Int = when (state) {
    DropState.NotChecked, DropState.Waiting -> if (opensOnce) R.string.head_waiting_once else R.string.head_waiting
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
        !transfer.opensOnce -> stringResource(R.string.fact_open_unknowable)
        else -> stringResource(R.string.fact_open_none)
    }
    val copy = when (state) {
        DropState.NotChecked -> stringResource(R.string.fact_copy_unchecked)
        DropState.Waiting, DropState.Opening -> stringResource(R.string.fact_copy_kept, transfer.until)
        DropState.GoneUnexplained -> stringResource(R.string.fact_copy_gone)
        // The phone knows the time ran out by itself; the relay has not necessarily been asked.
        DropState.Expired -> stringResource(R.string.fact_copy_expired, transfer.until)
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
private fun ReceiptFact(label: Int, value: String) {
    Row(Modifier.padding(vertical = 11.dp)) {
        Text(stringResource(label), Modifier.weight(0.36f), style = EmberType.fact)
        Text(value, Modifier.weight(0.64f), style = EmberType.body)
    }
}
