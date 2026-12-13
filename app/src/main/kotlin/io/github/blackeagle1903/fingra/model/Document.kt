package io.github.blackeagle1903.fingra.model

/**
 * The drawing: an ordered list of strokes, the saved view position and an undo/redo history.
 *
 * The history is kept in memory only (it is not written to disk).
 */
class Document {

    val strokes = ArrayList<Stroke>()

    // Saved view (so the app reopens exactly where the user left off).
    var viewScale = 1f
    var viewTx = 0f
    var viewTy = 0f

    private sealed class Action {
        class Add(val index: Int, val stroke: Stroke) : Action()
        /** [items] are (index, stroke) pairs sorted by ascending index. */
        class Remove(val items: List<Pair<Int, Stroke>>) : Action()
    }

    private val undoStack = ArrayDeque<Action>()
    private val redoStack = ArrayDeque<Action>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun addStroke(stroke: Stroke) {
        strokes.add(stroke)
        push(Action.Add(strokes.size - 1, stroke))
    }

    fun removeStrokes(toRemove: Collection<Stroke>) {
        if (toRemove.isEmpty()) return
        val set = HashSet(toRemove) // Stroke uses identity equality.
        val items = ArrayList<Pair<Int, Stroke>>()
        for (i in strokes.indices) {
            if (strokes[i] in set) items.add(Pair(i, strokes[i]))
        }
        if (items.isEmpty()) return
        strokes.removeAll(set)
        push(Action.Remove(items))
    }

    fun clearAll() {
        removeStrokes(ArrayList(strokes))
    }

    fun undo(): Boolean {
        val action = undoStack.removeLastOrNull() ?: return false
        when (action) {
            is Action.Add -> strokes.remove(action.stroke)
            is Action.Remove -> for ((index, stroke) in action.items) {
                strokes.add(minOf(index, strokes.size), stroke)
            }
        }
        redoStack.addLast(action)
        return true
    }

    fun redo(): Boolean {
        val action = redoStack.removeLastOrNull() ?: return false
        when (action) {
            is Action.Add -> strokes.add(minOf(action.index, strokes.size), action.stroke)
            is Action.Remove -> for ((_, stroke) in action.items) strokes.remove(stroke)
        }
        undoStack.addLast(action)
        return true
    }

    private fun push(action: Action) {
        undoStack.addLast(action)
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
    }

    private companion object {
        const val MAX_HISTORY = 500
    }
}
