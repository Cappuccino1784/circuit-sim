package circuitsim.core.edit;

import circuitsim.core.model.Circuit;

import java.util.ArrayDeque;
import java.util.Deque;

/** Undo and redo by snapshots. Parts and wires are immutable, so each snapshot is cheap. */
public final class History {
    public static final int LIMIT = 200;

    private final Deque<Circuit> undo = new ArrayDeque<>();
    private final Deque<Circuit> redo = new ArrayDeque<>();

    /** Call before every edit with the circuit as it was. */
    public void push(Circuit before) {
        undo.push(before.copy());
        if (undo.size() > LIMIT) undo.removeLast();
        redo.clear();
    }

    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean canRedo() { return !redo.isEmpty(); }

    /** Returns the circuit to show after undoing, given the current one. */
    public Circuit undo(Circuit current) {
        if (undo.isEmpty()) return current;
        redo.push(current.copy());
        return undo.pop();
    }

    public Circuit redo(Circuit current) {
        if (redo.isEmpty()) return current;
        undo.push(current.copy());
        return redo.pop();
    }

    public void clear() {
        undo.clear();
        redo.clear();
    }
}
