package com.prokhat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The studio's sets, and which set and pen are on show, so Undo goes back to where a change was made. */
internal data class StudioBrushes(val sets: List<CalligraphyBrushSetUi>, val set: String?, val pen: String?) {
    /** The pen Apply takes. None in an empty set. */
    val shown get() = sets.firstOrNull { it.id == set }?.brushes?.firstOrNull { it.id == pen }

    companion object {
        /** [sets] with [pen] on show, or the first there is. */
        fun at(sets: List<CalligraphyBrushSetUi>, pen: String): StudioBrushes {
            val set = sets.firstOrNull { s -> s.brushes.any { it.id == pen } }
            return if (set != null) StudioBrushes(sets, set.id, pen)
            else StudioBrushes(sets, sets.firstOrNull()?.id, sets.firstOrNull()?.brushes?.firstOrNull()?.id)
        }
    }
}

/** A value with its own Undo and Redo, [limit] steps back at most. */
internal class History<T>(first: T, private val limit: Int = 60) {
    var now by mutableStateOf(first)
        private set
    private val before = mutableStateListOf<T>()
    private val after = mutableStateListOf<T>()
    /** What is being dragged. Its changes are one step until [settle]. */
    private var held: Any? = null
    val canUndo: Boolean get() = before.isNotEmpty()
    val canRedo: Boolean get() = after.isNotEmpty()

    fun change(next: T, holding: Any? = null) {
        if (next == now) return
        if (holding == null || holding != held) {
            before.add(now)
            if (before.size > limit) before.removeAt(0)
        }
        held = holding
        after.clear()
        now = next
    }

    /** [next] in place of what is now, without a step to undo. */
    fun amend(next: T) { now = next }

    fun settle() { held = null }

    fun undo() = step(before, after)
    fun redo() = step(after, before)

    private fun step(from: MutableList<T>, to: MutableList<T>) {
        if (from.isEmpty()) return
        settle()
        to.add(now)
        now = from.removeAt(from.lastIndex)
    }
}
