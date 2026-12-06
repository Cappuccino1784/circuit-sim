package circuitsim.app;

import circuitsim.core.edit.Edits;
import circuitsim.core.model.Circuit;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentTest {
    @Test
    void markSavedFiresSavedChangeWithoutSelectionRebuild() {
        Document doc = new Document();
        List<Document.Change> changes = new ArrayList<>();
        doc.addListener((c, id) -> changes.add(c));

        doc.edit(c -> Edits.place(c, "resistor", 0, 0, 0));
        assertTrue(doc.isDirty());
        long rev = doc.revision();

        changes.clear();
        doc.markSaved(Path.of("test.csim"));
        assertFalse(doc.isDirty());
        assertEquals(List.of(Document.Change.SAVED), changes);
        assertEquals(rev, doc.revision());
    }

    @Test
    void undoRedoAndSelectionStayConsistent() {
        Document doc = new Document();
        doc.edit(c -> Edits.place(c, "resistor", 0, 0, 0));
        doc.select(Set.of("R1"), Set.of());
        assertEquals("R1", doc.singleSelectedPart().id());
        doc.undo();
        assertTrue(doc.circuit().components().isEmpty());
        assertFalse(doc.hasSelection());
        doc.redo();
        assertEquals(1, doc.circuit().components().size());
        assertTrue(doc.canUndo());
    }
}
