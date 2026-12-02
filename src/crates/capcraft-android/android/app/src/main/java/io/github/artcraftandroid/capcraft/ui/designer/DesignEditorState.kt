package io.github.artcraftandroid.capcraft.ui.designer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The design being edited, with undo and redo. Changes come two ways: [commit] makes one step of
 * history; [preview] follows a finger or a slider without history until [settle] records the whole
 * gesture as one step.
 */
class DesignEditorState(initial: Design) {
    var design by mutableStateOf(initial)
        private set
    var selectedId by mutableStateOf<String?>(null)
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private val undoStack = ArrayDeque<Design>()
    private val redoStack = ArrayDeque<Design>()
    /** The design before the gesture under way, if one is. */
    private var pending: Design? = null

    val selected: Layer? get() = design.layer(selectedId)

    fun preview(d: Design) {
        if (pending == null) pending = design
        design = d
    }

    fun settle() {
        val before = pending ?: return
        pending = null
        if (before != design) push(before)
    }

    fun commit(d: Design) {
        settle()
        if (d == design) return
        push(design)
        design = d
    }

    private fun push(d: Design) {
        undoStack.addLast(d)
        while (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
        flags()
    }

    private fun flags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    fun undo() {
        settle()
        val d = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(design)
        design = d
        if (design.layer(selectedId) == null) selectedId = null
        flags()
    }

    fun redo() {
        settle()
        val d = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(design)
        design = d
        if (design.layer(selectedId) == null) selectedId = null
        flags()
    }

    // -----------------------------------------------------------------------------------------
    // Layers

    fun updateLayer(id: String, live: Boolean = false, f: (Layer) -> Layer) {
        val d = design.copy(layers = design.layers.map { if (it.id == id) f(it) else it })
        if (live) preview(d) else commit(d)
    }

    /** Changes the selected layer when it is of type [T]. */
    inline fun <reified T : Layer> edit(live: Boolean = false, crossinline f: (T) -> Layer) {
        val id = selectedId ?: return
        updateLayer(id, live) { if (it is T) f(it) else it }
    }

    fun add(l: Layer) {
        commit(design.copy(layers = design.layers + l))
        selectedId = l.id
    }

    fun delete(id: String) {
        commit(design.copy(layers = design.layers.filterNot { it.id == id }))
        if (selectedId == id) selectedId = null
    }

    fun duplicate(id: String) {
        val l = design.layer(id) ?: return
        val shift = design.width * 0.04f
        val copy = l.withId(newId()).withBase(t = l.t.copy(cx = l.t.cx + shift, cy = l.t.cy + shift), locked = false)
        val i = design.layers.indexOfFirst { it.id == id }
        val list = design.layers.toMutableList()
        list.add(i + 1, copy)
        commit(design.copy(layers = list))
        selectedId = copy.id
    }

    /** Moves a layer [by] places up (towards the front) or down the stack. */
    fun move(id: String, by: Int) {
        val list = design.layers.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        val j = (i + by).coerceIn(0, list.lastIndex)
        if (i == j) return
        val l = list.removeAt(i)
        list.add(j, l)
        commit(design.copy(layers = list))
    }

    fun toFront(id: String) = move(id, design.layers.size)
    fun toBack(id: String) = move(id, -design.layers.size)

    fun setBackground(live: Boolean = false, f: (Background) -> Background) {
        val d = design.copy(bg = f(design.bg))
        if (live) preview(d) else commit(d)
    }

    fun resize(w: Int, h: Int) {
        if (w == design.width && h == design.height) return
        commit(design.resized(w, h))
    }
}
