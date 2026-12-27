package com.ember.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun ThreadScreen(
    state: ThreadUiState,
    onSend: (String) -> Unit,
    onClose: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    var nowSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    LaunchedEffect(state.expiryEpochSeconds) {
        while (state.expiryEpochSeconds != null) {
            nowSeconds = System.currentTimeMillis() / 1_000
            if (state.expiryEpochSeconds <= nowSeconds.toULong()) {
                onClose()
                break
            }
            delay(1_000)
        }
    }
    val byteCount = draft.toByteArray(Charsets.UTF_8).size
    val limit = ThreadCoordinator.MAX_THREAD_TEXT_BYTES
    val scroll = rememberScrollState()
    LaunchedEffect(state.messages.size) { scroll.animateScrollTo(scroll.maxValue) }

    ScreenFrame(
        stringResource(R.string.thread_title),
        scrolls = false,
        actions = {
            TextButton(onClose, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.thread_close)) }
        },
        notice = state.failure?.let { Notice(failureText(it), isError = true) }
            ?: state.progress?.let { Notice(progressText(it), busy = true) },
        bottom = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EmberTextField(
                    draft, { draft = it }, stringResource(R.string.thread_message_field),
                    Modifier.weight(1f), enabled = state.sessionReady, minLines = 1, maxLines = 5,
                    isError = byteCount > limit,
                    supporting = if (byteCount > limit * 3 / 4) {
                        stringResource(R.string.thread_message_counter, byteCount, limit)
                    } else {
                        null
                    },
                )
                FilledIconButton(
                    onClick = {
                        onSend(draft)
                        draft = ""
                    },
                    modifier = Modifier.size(56.dp),
                    enabled = state.sessionReady && draft.isNotBlank() && byteCount <= limit,
                    shape = CircleShape,
                ) { Icon(painterResource(R.drawable.ic_send), stringResource(R.string.thread_send)) }
            }
        },
    ) {
        Surface(
            Modifier.fillMaxWidth(), MaterialTheme.shapes.large,
            MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(
                            R.string.thread_peer_handle,
                            state.peerHandle.ifBlank { stringResource(R.string.thread_waiting_handle) },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (state.localHandle.isNotBlank()) {
                        Text(stringResource(R.string.thread_local_handle, state.localHandle), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        state.expiryEpochSeconds?.let { timeLeft(it.toLong(), nowSeconds) }
                            ?: stringResource(R.string.thread_expiry_unavailable),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                EmberBuddy(
                    state.expiryEpochSeconds?.let { hoursLeft(it.toLong(), nowSeconds) } ?: MAX_DROP_HOURS,
                    Modifier.width(62.dp),
                )
            }
        }
        ReportAndBlock(enabled = true, onReport, onBlock)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.messages.isEmpty()) {
                Text(stringResource(R.string.thread_empty))
                Text(stringResource(R.string.thread_memory_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.thread_relay_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            state.messages.forEach { MessageBubble(it) }
        }
    }
}

@Composable
private fun MessageBubble(message: ThreadUiMessage) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth()
            .padding(start = if (message.mine) 48.dp else 0.dp, end = if (message.mine) 0.dp else 48.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start,
    ) {
        Text(message.senderHandle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        Text(
            message.text,
            Modifier.background(if (message.mine) colors.primaryContainer else colors.surfaceContainer, MaterialTheme.shapes.medium)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            color = if (message.mine) colors.onPrimaryContainer else colors.onSurface,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun progressText(progress: ThreadProgress): String = when (progress) {
    ThreadProgress.RegisteringRendezvous -> stringResource(R.string.thread_progress_rendezvous)
    ThreadProgress.RequestingPowChallenge -> stringResource(R.string.thread_progress_pow_request)
    ThreadProgress.SolvingPow -> stringResource(R.string.thread_progress_pow_solve)
    ThreadProgress.CreatingMailbox -> stringResource(R.string.thread_progress_mailbox)
    ThreadProgress.SendingHandshake -> stringResource(R.string.thread_progress_handshake)
    ThreadProgress.WaitingForPeer -> stringResource(R.string.thread_progress_waiting)
    ThreadProgress.EstablishingSession -> stringResource(R.string.thread_progress_connecting)
}

@Composable
private fun failureText(failure: ThreadFailure): String = when (failure) {
    ThreadFailure.Relay -> stringResource(R.string.thread_error_relay)
    ThreadFailure.Handshake -> stringResource(R.string.thread_error_handshake)
    ThreadFailure.Expired -> stringResource(R.string.thread_error_expired)
    ThreadFailure.TooLong -> stringResource(R.string.thread_error_too_long)
}
