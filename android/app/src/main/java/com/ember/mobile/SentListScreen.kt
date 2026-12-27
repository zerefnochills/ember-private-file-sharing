package com.ember.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
fun SentListScreen(
    drops: List<SentDrop>,
    nowSeconds: Long,
    notice: Notice?,
    busy: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onTakeBack: (SentDrop) -> Unit,
    onForget: (SentDrop) -> Unit,
) {
    ScreenFrame(
        stringResource(R.string.sent_list_title),
        onBack = onBack,
        notice = notice,
        bottom = { SecondaryButton(stringResource(R.string.action_check_again), onRefresh, !busy && drops.isNotEmpty()) },
    ) {
        if (drops.isEmpty()) {
            EmberBuddy(0, Modifier.width(130.dp).align(Alignment.CenterHorizontally).padding(vertical = 20.dp))
            Text(stringResource(R.string.sent_list_empty))
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            drops.forEach { drop ->
                SentDropCard(drop, drop.receiptAt(nowSeconds).state, nowSeconds, !busy, onTakeBack, onForget)
            }
        }
        Text(
            stringResource(R.string.sent_list_note),
            Modifier.padding(top = 20.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SentDropCard(
    drop: SentDrop,
    state: DropState,
    nowSeconds: Long,
    enabled: Boolean,
    onTakeBack: (SentDrop) -> Unit,
    onForget: (SentDrop) -> Unit,
) {
    val gone = state.isOver
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            EmberBuddy(if (gone) 0 else hoursLeft(drop.expiresAt, nowSeconds), Modifier.width(78.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (drop.isFile) R.string.home_file else R.string.home_message),
                    style = MaterialTheme.typography.titleMedium,
                )
                Chip(
                    when {
                        state == DropState.Opened -> stringResource(R.string.chip_opened)
                        gone -> stringResource(R.string.chip_gone)
                        else -> timeLeft(drop.expiresAt, nowSeconds)
                    },
                    lit = !gone,
                    Modifier.padding(vertical = 4.dp),
                )
                Text(
                    stringResource(
                        when (state) {
                            DropState.NotChecked -> R.string.state_not_checked
                            DropState.Waiting -> if (drop.opensOnce) R.string.state_waiting_once else R.string.state_waiting
                            DropState.Opening -> R.string.state_opening
                            DropState.Opened -> R.string.state_opened
                            DropState.OpeningLapsed -> R.string.state_opening_lapsed
                            DropState.Expired -> R.string.state_expired
                            DropState.Revoked -> R.string.state_revoked
                            DropState.Removed -> R.string.state_removed
                            DropState.GoneUnexplained -> R.string.state_gone
                        },
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    { if (gone) onForget(drop) else onTakeBack(drop) },
                    Modifier.offset(x = (-12).dp).heightIn(min = 48.dp),
                    enabled,
                ) { Text(stringResource(if (gone) R.string.action_forget else R.string.action_take_back)) }
            }
        }
    }
}

@Composable
fun timeLeft(expiresAtSeconds: Long, nowSeconds: Long): String {
    val minutes = (expiresAtSeconds - nowSeconds).coerceAtLeast(0) / 60
    return if (minutes >= 60) {
        stringResource(R.string.time_left_hours, minutes / 60, minutes % 60)
    } else {
        stringResource(R.string.time_left_minutes, minutes)
    }
}
