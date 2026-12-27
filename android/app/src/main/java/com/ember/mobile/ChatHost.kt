package com.ember.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ember.mobile.core.EmberCrypto
import com.ember.mobile.core.inspectLink

class Chat(val link: String, val crypto: EmberCrypto, val ownsCrypto: Boolean, val role: ThreadRole)

/** Runs a 1:1 chat for as long as it is on screen. Reached only when [Features.CHAT] is on. */
@Composable
internal fun ChatHost(chat: Chat, app: EmberController, onClose: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val info = remember(chat) { inspectLink(chat.link.trim()) }
    var state by remember(chat) { mutableStateOf(ThreadUiState()) }
    var reporting by remember { mutableStateOf(false) }
    val coordinator = remember(chat) {
        ThreadCoordinator(chat.crypto, chat.ownsCrypto, RelayClient.fromRelayHost(info.host), chat.role) { state = it }
    }
    DisposableEffect(coordinator, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> coordinator.setVisible(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> coordinator.setVisible(false)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        coordinator.setVisible(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            owner.lifecycle.removeObserver(observer)
            coordinator.close()
        }
    }
    BackHandler(onBack = onClose)
    ThreadScreen(state, { coordinator.send(it) }, onClose, { reporting = true }) {
        app.setBlocked(true)
        onClose()
    }
    if (reporting) {
        ReportFlow(
            host = info.host, targetId = state.rendezvousMailboxId, isThread = true,
            text = state.messages.joinToString("\n") { "${it.senderHandle}: ${it.text}" },
            key = chat.link.substringAfter('#', "").trim(), passphraseProtected = info.passphraseProtected, onDismiss = { reporting = false },
        ) {
            reporting = false
            app.report(it)
        }
    }
}
