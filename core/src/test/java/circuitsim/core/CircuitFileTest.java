package circuitsim.core;

import circuitsim.core.examples.Examples;
import circuitsim.core.io.CircuitFile;
import circuitsim.core.model.Circuit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CircuitFileTest {
    @Test
    void reopenedCircuitIsIdentical(@TempDir Path dir) throws Exception {
        for (Examples.Example e : Examples.all()) {
            Path file = dir.resolve("x" + CircuitFile.EXTENSION);
            CircuitFile.save(e.circuit(), file);
            Circuit back = CircuitFile.load(file);
            assertEquals(e.circuit(), back, e.title());
        }
    }

    @Test
    void refusesNewerVersion() {
        var ex = assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":99,\"components\":[],\"wires\":[]}"));
        assertTrue(ex.getMessage().contains("newer version"));
    }

    @Test
    void refusesUnknownPartAndGarbage() {
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":1,\"components\":[{\"id\":\"X1\",\"type\":\"flux\"}],\"wires\":[]}"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson("not json"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson("{\"version\":1}"));
    }

    @Test
    void missingPropertiesGetDefaults() throws Exception {
        Circuit c = CircuitFile.fromJson("{\"format\":\"circuitsim\",\"version\":1,"
                + "\"components\":[{\"id\":\"R1\",\"type\":\"resistor\",\"x\":1,\"y\":2,\"rotation\":90}],\"wires\":[]}");
        assertEquals("1k", c.components().getFirst().property("resistance"));
        assertEquals(1, c.components().getFirst().rotation());
    }

    @Test
    void rejectsMalformedFieldsAndDiagonalWires() {
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(null));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":true,\"components\":[],\"wires\":[]}"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":1,\"settings\":{\"timeStep\":\"Infinity\"},\"components\":[],\"wires\":[]}"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":1,\"components\":[],\"wires\":[{\"points\":[[0,0],[3,4]]}]}"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":1,\"components\":[],\"wires\":[{\"points\":[[0,0]]}]}"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":1,\"components\":[{\"id\":\"R1\",\"type\":\"resistor\",\"x\":\"abc\",\"y\":0}],\"wires\":[]}"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":4294967297,\"components\":[],\"wires\":[]}"));
        assertThrows(CircuitFile.FormatException.class, () -> CircuitFile.fromJson(
                "{\"format\":\"circuitsim\",\"version\":1,\"components\":[],\"wires\":[{\"points\":[[4294967296,0],[1,0]]}]}"));
    }
}
