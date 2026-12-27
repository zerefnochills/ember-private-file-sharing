package com.ember.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
fun SentListScreen(
    drops: List<SentDrop>,
    states: Map<String, SentDropState>,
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
        if (drops.isEmpty()) Text(stringResource(R.string.sent_list_empty))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            drops.forEach { drop ->
                SentDropCard(drop, states[drop.blobId] ?: SentDropState.Unknown, nowSeconds, !busy, onTakeBack, onForget)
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
    state: SentDropState,
    nowSeconds: Long,
    enabled: Boolean,
    onTakeBack: (SentDrop) -> Unit,
    onForget: (SentDrop) -> Unit,
) {
    val gone = state == SentDropState.Gone
    val content = Indigo
    Column(
        Modifier.fillMaxWidth()
            .background(if (gone) Ash else Marigold, MaterialTheme.shapes.medium)
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 6.dp),
    ) {
        Text(
            stringResource(if (drop.isFile) R.string.home_file else R.string.home_message),
            color = content,
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            stringResource(
                when {
                    gone && drop.opensOnce -> R.string.sent_state_opened
                    gone -> R.string.sent_state_gone
                    state == SentDropState.Unknown -> R.string.sent_state_unknown
                    drop.opensOnce -> R.string.sent_state_unopened
                    else -> R.string.sent_state_available
                },
            ),
            Modifier.padding(top = 4.dp),
            color = content,
            style = MaterialTheme.typography.bodyMedium,
        )
        Matches(if (gone) 0 else hoursLeft(drop.expiresAt, nowSeconds), Modifier.padding(top = 12.dp))
        if (!gone) {
            Text(timeLeft(drop.expiresAt, nowSeconds), Modifier.padding(top = 6.dp), color = content, style = MaterialTheme.typography.titleSmall)
        }
        TextButton(
            { if (gone) onForget(drop) else onTakeBack(drop) },
            Modifier.offset(x = (-12).dp).heightIn(min = 48.dp),
            enabled,
            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = content),
        ) { Text(stringResource(if (gone) R.string.action_forget else R.string.action_take_back)) }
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
