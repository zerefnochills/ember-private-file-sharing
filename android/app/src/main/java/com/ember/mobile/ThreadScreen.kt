package com.ember.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.EmberType
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.IconAction
import com.ember.mobile.ui.LineField
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.QuietAction
import com.ember.mobile.ui.Rule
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

    val colors = EmberTheme.colors

    Page(
        bar = {
            BackBar(stringResource(R.string.thread_title), onClose) {
                TextButton(onClose, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.thread_close), color = colors.accentText) }
            }
        },
        scrolls = false,
        notice = state.failure?.let { Notice(failureText(it), Notice.Kind.Error) }
            ?: state.progress?.let { Notice(progressText(it), Notice.Kind.Busy) },
        actions = {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LineField(
                    draft, { draft = it }, stringResource(R.string.thread_message_field), Modifier.weight(1f), enabled = state.sessionReady,
                    problem = if (byteCount > limit) stringResource(R.string.thread_message_counter, byteCount, limit) else null,
                )
                IconAction(
                    EmberIcons.Send, stringResource(R.string.thread_send),
                    {
                        onSend(draft)
                        draft = ""
                    },
                    enabled = state.sessionReady && draft.isNotBlank() && byteCount <= limit,
                )
            }
        },
    ) {
        Text(
            stringResource(R.string.thread_peer_handle, state.peerHandle.ifBlank { stringResource(R.string.thread_waiting_handle) }),
            style = EmberType.title,
        )
        if (state.localHandle.isNotBlank()) Fact(stringResource(R.string.thread_local_handle, state.localHandle))
        Fact(
            state.expiryEpochSeconds?.let { timeLeftText(LocalResources.current, it.toLong(), nowSeconds) }
                ?: stringResource(R.string.thread_expiry_unavailable),
        )
        Row {
            QuietAction(stringResource(R.string.action_report), EmberIcons.Flag, onReport, Modifier.padding(end = 26.dp))
            QuietAction(stringResource(R.string.action_block), EmberIcons.Block, onBlock)
        }
        Rule(colors.rule)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.messages.isEmpty()) {
                Text(stringResource(R.string.thread_empty))
                Fact(stringResource(R.string.thread_memory_note))
                Fact(stringResource(R.string.thread_relay_note))
            }
            state.messages.forEach { MessageBubble(it) }
        }
    }
}

@Composable
private fun MessageBubble(message: ThreadUiMessage) {
    val colors = EmberTheme.colors
    Column(
        Modifier.fillMaxWidth()
            .padding(start = if (message.mine) 48.dp else 0.dp, end = if (message.mine) 0.dp else 48.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start,
    ) {
        Fact(message.senderHandle)
        Text(
            message.text,
            Modifier.background(if (message.mine) colors.inkBlock else colors.raised).padding(horizontal = 14.dp, vertical = 10.dp),
            color = if (message.mine) colors.onInkBlock else colors.ink,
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
