package circuitsim.app;

import circuitsim.core.edit.History;
import circuitsim.core.model.Circuit;
import circuitsim.core.model.Component;
import circuitsim.core.model.Wire;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** The open circuit: content, undo history, selection, file and unsaved-changes state. UI thread only. */
final class Document {
    enum Change {
        /** Parts or wires were added, removed or moved: connectivity may differ. */
        STRUCTURE,
        /** A property of one part changed (component id given). */
        PROPERTY,
        /** Simulation settings changed. */
        SETTINGS,
        /** Only the selection changed. */
        SELECTION,
        /** Document was saved to disk (file/dirty state updated). */
        SAVED
    }

    interface Listener {
        void changed(Change change, String componentId);
    }

    private Circuit circuit = new Circuit();
    private final History history = new History();
    private final Set<String> selectedParts = new LinkedHashSet<>();
    private final Set<Wire> selectedWires = new LinkedHashSet<>();
    private final List<Listener> listeners = new ArrayList<>();
    private Path file;
    private boolean dirty;
    private long revision;

    Circuit circuit() { return circuit; }

    /** Increases whenever connectivity may have changed; results computed for an older revision are stale. */
    long revision() { return revision; }

    Path file() { return file; }

    boolean isDirty() { return dirty; }

    boolean canUndo() { return history.canUndo(); }

    boolean canRedo() { return history.canRedo(); }

    void addListener(Listener l) { listeners.add(l); }

    private void fire(Change c, String id) {
        for (Listener l : List.copyOf(listeners)) l.changed(c, id);
    }

    /** Replaces the whole document (new, open, example, recovery). */
    void load(Circuit c, Path file, boolean dirty) {
        this.circuit = c;
        this.file = file;
        this.dirty = dirty;
        history.clear();
        selectedParts.clear();
        selectedWires.clear();
        revision++;
        fire(Change.STRUCTURE, null);
    }

    void markSaved(Path file) {
        this.file = file;
        this.dirty = false;
        fire(Change.SAVED, null);
    }

    /** Applies an undoable structural edit. */
    void edit(Consumer<Circuit> change) {
        history.push(circuit);
        change.accept(circuit);
        dirty = true;
        revision++;
        dropStaleSelection();
        fire(Change.STRUCTURE, null);
    }

    /** Shows an in-progress edit (such as a drag) without recording it. */
    void preview(Circuit c) {
        circuit = c;
        revision++;
        fire(Change.STRUCTURE, null);
    }

    /** Records an edit previewed with {@link #preview}, given the circuit as it was before. */
    void commit(Circuit before) {
        history.push(before);
        dirty = true;
        revision++;
        dropStaleSelection();
        fire(Change.STRUCTURE, null);
    }

    void updateComponent(Component updated) {
        history.push(circuit);
        circuit.replace(updated);
        dirty = true;
        fire(Change.PROPERTY, updated.id());
    }

    void updateSettings(circuitsim.core.model.SimulationSettings s) {
        history.push(circuit);
        circuit.setSettings(s);
        dirty = true;
        fire(Change.SETTINGS, null);
    }

    void undo() {
        if (!history.canUndo()) return;
        circuit = history.undo(circuit);
        afterHistoryMove();
    }

    void redo() {
        if (!history.canRedo()) return;
        circuit = history.redo(circuit);
        afterHistoryMove();
    }

    private void afterHistoryMove() {
        dirty = true;
        revision++;
        dropStaleSelection();
        fire(Change.STRUCTURE, null);
    }

    // ------------------------------------------------------------ selection

    Set<String> selectedParts() { return Set.copyOf(selectedParts); }

    Set<Wire> selectedWires() { return Set.copyOf(selectedWires); }

    boolean isSelected(String id) { return selectedParts.contains(id); }

    boolean isSelected(Wire w) { return selectedWires.contains(w); }

    boolean hasSelection() { return !selectedParts.isEmpty() || !selectedWires.isEmpty(); }

    void select(Set<String> parts, Set<Wire> wires) {
        selectedParts.clear();
        selectedParts.addAll(parts);
        selectedWires.clear();
        selectedWires.addAll(wires);
        fire(Change.SELECTION, null);
    }

    void clearSelection() { select(Set.of(), Set.of()); }

    /** The single selected part, or null. */
    Component singleSelectedPart() {
        if (selectedParts.size() != 1 || !selectedWires.isEmpty()) return null;
        return circuit.find(selectedParts.iterator().next()).orElse(null);
    }

    private void dropStaleSelection() {
        selectedParts.removeIf(id -> circuit.find(id).isEmpty());
        selectedWires.retainAll(Set.copyOf(circuit.wires()));
    }
}
