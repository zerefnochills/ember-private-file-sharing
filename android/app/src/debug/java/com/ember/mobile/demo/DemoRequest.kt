package com.ember.mobile.demo

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ember.mobile.R
import com.ember.mobile.ui.screens.RequestEnd
import com.ember.mobile.ui.screens.SenderState
import com.ember.mobile.ui.screens.UiSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the pretend senders do. Each shows screens that need other people to reach. */
enum class Situation(val title: Int, val note: Int) {
    OnePerson(R.string.situation_one, R.string.situation_one_note),
    Several(R.string.situation_several, R.string.situation_several_note),
    CodesDiffer(R.string.situation_differ, R.string.situation_differ_note),
    TheyStop(R.string.situation_stop, R.string.situation_stop_note),
    NoAnswer(R.string.situation_timeout, R.string.situation_timeout_note),
    TheyGoOffline(R.string.situation_lost, R.string.situation_lost_note),
    YouGoOffline(R.string.situation_offline, R.string.situation_offline_note),
    NeverArrives(R.string.situation_never, R.string.situation_never_note),
    CancelledLater(R.string.situation_cancelled, R.string.situation_cancelled_note),
    RequestExpires(R.string.situation_expires, R.string.situation_expires_note),
    TooManyTries(R.string.situation_paused, R.string.situation_paused_note),
}

/**
 * A play with fixed parts. It has no relay, no keys and no codes that mean anything: the numbers
 * are written below, and "senders" are entries in a list.
 */
@Stable
class DemoRequest(private val data: DemoData, private val scope: CoroutineScope) {
    var situation by mutableStateOf(Situation.OnePerson)
        private set
    var senders by mutableStateOf(emptyList<UiSender>())
        private set
    var waiting by mutableIntStateOf(0)
        private set
    var offline by mutableStateOf(false)
        private set
    var end by mutableStateOf<RequestEnd?>(null)
        private set
    private var changed by mutableStateOf<String?>(null)
    val latest: UiSender? get() = senders.firstOrNull { it.id == changed }
    private var play: Job? = null

    private val cast = listOf(
        UiSender("a", "482 193", "2 files, 6.9 MB: a picture and a PDF", SenderState.Ready, FULL_TIME, until = "01:55", files = listOf(data.specimen, data.brief)),
        UiSender("b", "017 554", "1 file, 7.6 MB: a picture", SenderState.Ready, FULL_TIME, until = "21:30", files = listOf(data.facade)),
        UiSender("c", "906 341", "1 file, 5.1 MB: a picture", SenderState.Ready, FULL_TIME, until = "18:45", files = listOf(data.poster)),
    )

    fun open(next: Situation = situation) {
        stop()
        situation = next
        senders = emptyList()
        waiting = 0
        offline = false
        end = null
        changed = null
        play = scope.launch {
            launch { countDown() }
            delay(1_800)
            when (next) {
                Situation.Several -> {
                    arrive(0)
                    delay(1_100)
                    arrive(1)
                    delay(1_100)
                    arrive(2)
                    waiting = 2
                }
                Situation.NoAnswer -> arrive(0, seconds = 7)
                Situation.TheyStop -> {
                    arrive(0)
                    delay(4_000)
                    change("a", SenderState.TheyStopped, SenderState.Ready)
                }
                Situation.YouGoOffline -> {
                    arrive(0)
                    delay(2_500)
                    offline = true
                    delay(4_500)
                    offline = false
                    change("a", SenderState.Lost, SenderState.Ready)
                }
                Situation.RequestExpires -> {
                    senders = listOf(cast[1].copy(state = SenderState.Arrived))
                    changed = "b"
                    delay(1_200)
                    arrive(0)
                    delay(5_000)
                    close(RequestEnd.Expired)
                }
                Situation.TooManyTries -> {
                    arrive(0)
                    delay(900)
                    change("a", SenderState.TheyStopped)
                    arrive(1)
                    delay(900)
                    change("b", SenderState.TheyStopped)
                    delay(900)
                    close(RequestEnd.TooManyTries)
                }
                else -> arrive(0)
            }
        }
    }

    fun stop() {
        play?.cancel()
    }

    fun close(reason: RequestEnd) {
        waiting = 0
        senders = senders.map { if (it.state == SenderState.Ready || it.state == SenderState.WaitingForThem) it.copy(state = SenderState.RequestClosed) else it }
        end = reason
    }

    fun no(id: String) {
        change(id, SenderState.YouStopped)
        next()
    }

    fun yes(id: String) {
        change(id, SenderState.WaitingForThem)
        val playing = play
        scope.launch {
            delay(1_200)
            if (playing != play) return@launch
            when (situation) {
                Situation.CodesDiffer -> return@launch change(id, SenderState.CodesDiffer)
                Situation.TheyGoOffline -> return@launch change(id, SenderState.Lost)
                else -> Unit
            }
            next()
            for (step in 0..10) {
                if (playing != play) return@launch
                senders = senders.map { if (it.id == id) it.copy(state = SenderState.Arriving, progress = step / 10f) else it }
                if (situation == Situation.NeverArrives && step == 6) {
                    delay(1_500)
                    return@launch change(id, SenderState.NeverArrived)
                }
                delay(170)
            }
            change(id, SenderState.Arrived)
            if (situation == Situation.CancelledLater) {
                delay(5_000)
                if (playing == play) change(id, SenderState.Cancelled)
            }
        }
    }

    private fun next() {
        if (waiting > 0) waiting--
    }

    private fun arrive(index: Int, seconds: Int = FULL_TIME) {
        senders = senders + cast[index].copy(seconds = seconds)
    }

    private fun change(id: String, to: SenderState, onlyFrom: SenderState? = null) {
        changed = id
        senders = senders.map { if (it.id == id && (onlyFrom == null || it.state == onlyFrom)) it.copy(state = to) else it }
    }

    private suspend fun CoroutineScope.countDown() {
        while (isActive) {
            delay(1_000)
            if (offline) continue
            senders.firstOrNull { it.state == SenderState.Ready && it.seconds <= 1 }?.let { changed = it.id }
            senders = senders.map {
                if (it.state != SenderState.Ready) it else if (it.seconds <= 1) it.copy(state = SenderState.TimedOut, seconds = 0) else it.copy(seconds = it.seconds - 1)
            }
        }
    }

    private companion object {
        const val FULL_TIME = 120
    }
}
