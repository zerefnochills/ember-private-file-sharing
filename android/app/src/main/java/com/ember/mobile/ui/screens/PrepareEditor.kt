package com.ember.mobile.ui.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ember.mobile.Cover
import com.ember.mobile.Stamp

/** What the person did to one picture. */
data class Preparation(val covers: List<Cover> = emptyList(), val stamp: Stamp? = null) {
    val isEmpty: Boolean get() = covers.isEmpty() && stamp == null
}

/** The work on one picture, with every step, so that each can be taken back and done again. */
@Stable
class PrepareEditor(private val start: Preparation = Preparation()) {
    private val steps = mutableStateListOf(start)
    private var at by mutableIntStateOf(0)
    private var lastKind: String? = null

    /** What a finger is changing right now. It becomes a step when the finger lifts. */
    private var moving by mutableStateOf<Preparation?>(null)

    val work: Preparation get() = moving ?: steps[at]
    var selected by mutableStateOf<Int?>(null)
    val canUndo: Boolean get() = at > 0
    val canRedo: Boolean get() = at < steps.lastIndex
    val changed: Boolean get() = steps[at] != start

    fun move(next: Preparation) {
        moving = next
    }

    fun forgetMove() {
        moving = null
    }

    /** Adds a step. Steps of the same [kind] in a row, such as typing, count as one. */
    fun change(next: Preparation, kind: String? = null) {
        moving = null
        if (next == steps[at]) return
        while (steps.lastIndex > at) steps.removeAt(steps.lastIndex)
        if (kind != null && kind == lastKind && at > 0) {
            steps[at] = next
        } else {
            steps += next
            at++
        }
        lastKind = kind
        selected = selected?.takeIf { it in next.covers.indices }
    }

    /** The next change is a step of its own, also when it is of the same kind. */
    fun seal() {
        lastKind = null
    }

    fun undo() = goTo(at - 1)

    fun redo() = goTo(at + 1)

    private fun goTo(step: Int) {
        moving = null
        lastKind = null
        selected = null
        if (step in steps.indices) at = step
    }

    fun addCover(cover: Cover) {
        change(work.copy(covers = work.covers + cover))
        selected = work.covers.lastIndex
    }

    fun removeSelected() {
        val index = selected ?: return
        change(work.copy(covers = work.covers.filterIndexed { i, _ -> i != index }))
        selected = null
    }

    /** Moves or resizes the selected cover in small steps, for precision and without drawing. */
    fun nudge(x: Int, y: Int, size: Boolean) {
        val index = selected ?: return
        val cover = work.covers.getOrNull(index) ?: return
        val dx = x * NUDGE
        val dy = y * NUDGE
        val next = if (size) {
            cover.copy(right = (cover.right + dx).coerceIn(cover.left + SMALLEST, 1f), bottom = (cover.bottom + dy).coerceIn(cover.top + SMALLEST, 1f))
        } else {
            cover.movedBy(dx, dy)
        }
        change(work.with(index, next), "nudge $index $size")
    }

    companion object {
        const val NUDGE = 0.005f
        const val SMALLEST = 0.006f
    }
}

internal fun Preparation.with(index: Int, cover: Cover) = copy(covers = covers.mapIndexed { i, old -> if (i == index) cover else old })

/** Keeps its size at the edges of the picture. */
internal fun Cover.movedBy(dx: Float, dy: Float): Cover {
    val x = dx.coerceIn(-left, 1f - right)
    val y = dy.coerceIn(-top, 1f - bottom)
    return Cover(left + x, top + y, right + x, bottom + y)
}

/** Which edges of a cover a finger holds. */
internal data class Grip(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean) {
    fun drag(cover: Cover, x: Float, y: Float) = Cover.between(
        if (left) x else cover.left, if (top) y else cover.top, if (right) x else cover.right, if (bottom) y else cover.bottom,
    )
}

/** The corner or side of [cover] at a point, within [reachX] and [reachY], or null. */
internal fun gripAt(cover: Cover, x: Float, y: Float, reachX: Float, reachY: Float): Grip? {
    if (x < cover.left - reachX || x > cover.right + reachX || y < cover.top - reachY || y > cover.bottom + reachY) return null
    fun near(a: Float, b: Float, reach: Float) = kotlin.math.abs(a - b) <= reach
    // On a small cover both sides are near. The closer one wins, so it can always be made larger.
    val left = near(x, cover.left, reachX) && x - cover.left <= cover.right - x
    val right = !left && near(x, cover.right, reachX)
    val top = near(y, cover.top, reachY) && y - cover.top <= cover.bottom - y
    val bottom = !top && near(y, cover.bottom, reachY)
    val inside = cover.contains(x, y)
    // Well inside a small cover, a finger means to move it.
    val middle = inside && minOf(x - cover.left, cover.right - x) > (cover.right - cover.left) * 0.3f && minOf(y - cover.top, cover.bottom - y) > (cover.bottom - cover.top) * 0.3f
    return if (middle || !(left || right || top || bottom)) null else Grip(left, top, right, bottom)
}
