package circuitsim.core.io;

import circuitsim.core.model.Circuit;
import circuitsim.core.model.Component;
import circuitsim.core.model.Point;
import circuitsim.core.model.SimulationSettings;
import circuitsim.core.model.Wire;
import circuitsim.core.parts.Parts;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes .csim files: versioned JSON holding components, wires (with probes as components) and
 * simulation settings. Files contain data only, never executable code.
 */
public final class CircuitFile {
    public static final int VERSION = 1;
    public static final String EXTENSION = ".csim";
    private static final String FORMAT = "circuitsim";
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private CircuitFile() {}

    /** A file that cannot be opened, with a message for the user. */
    public static final class FormatException extends Exception {
        public FormatException(String message) { super(message); }
    }

    /** Saves via a temporary file, so a failure never leaves a half-written circuit behind. */
    public static void save(Circuit circuit, Path path) throws IOException {
        Path dir = path.toAbsolutePath().getParent();
        if (dir != null) Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, ".circuitsim-", ".tmp");
        try {
            Files.writeString(tmp, toJson(circuit), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public static Circuit load(Path path) throws IOException, FormatException {
        return fromJson(Files.readString(path, StandardCharsets.UTF_8));
    }

    public static String toJson(Circuit c) {
        ObjectNode root = JSON.createObjectNode();
        root.put("format", FORMAT);
        root.put("version", VERSION);
        ObjectNode s = root.putObject("settings");
        s.put("timeStep", c.settings().timeStep());
        s.put("stopTime", c.settings().stopTime());
        s.put("speed", c.settings().speed());
        s.put("integration", c.settings().trapezoidal() ? "trapezoidal" : "backward-euler");
        ArrayNode comps = root.putArray("components");
        for (Component comp : c.components()) {
            ObjectNode o = comps.addObject();
            o.put("id", comp.id());
            o.put("type", comp.type());
            o.put("x", comp.x());
            o.put("y", comp.y());
            o.put("rotation", comp.rotation() * 90);
            ObjectNode props = o.putObject("properties");
            comp.properties().forEach(props::put);
        }
        ArrayNode wires = root.putArray("wires");
        for (Wire w : c.wires()) {
            ArrayNode pts = wires.addObject().putArray("points");
            for (Point p : w.points()) pts.addArray().add(p.x()).add(p.y());
        }
        try {
            return JSON.writeValueAsString(root) + System.lineSeparator();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Circuit fromJson(String text) throws FormatException {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (JsonProcessingException e) {
            throw new FormatException("The file is damaged or is not a CircuitSim circuit (" + e.getOriginalMessage() + ").");
        }
        if (root == null || !root.isObject() || !FORMAT.equals(root.path("format").asText())) {
            throw new FormatException("This is not a CircuitSim circuit file.");
        }
        int version = root.path("version").asInt(-1);
        if (version < 1) throw new FormatException("The file has no valid format version.");
        if (version > VERSION) {
            throw new FormatException("This circuit was saved by a newer version of CircuitSim (file format "
                    + version + "). Please update the app to open it.");
        }
        root = migrate((ObjectNode) root, version);
        try {
            JsonNode s = root.path("settings");
            SimulationSettings d = SimulationSettings.DEFAULT;
            SimulationSettings settings = new SimulationSettings(
                    s.path("timeStep").asDouble(d.timeStep()),
                    s.path("stopTime").asDouble(d.stopTime()),
                    s.path("speed").asDouble(d.speed()),
                    !"backward-euler".equals(s.path("integration").asText("trapezoidal")));
            List<Component> comps = new ArrayList<>();
            for (JsonNode o : root.path("components")) {
                String type = required(o, "type");
                if (Parts.find(type).isEmpty()) {
                    throw new FormatException("The circuit uses a part this version does not know: '" + type + "'.");
                }
                Map<String, String> props = new LinkedHashMap<>(Parts.get(type).defaultProperties());
                for (Iterator<Map.Entry<String, JsonNode>> it = o.path("properties").fields(); it.hasNext(); ) {
                    Map.Entry<String, JsonNode> e = it.next();
                    props.put(e.getKey(), e.getValue().asText());
                }
                int degrees = o.path("rotation").asInt(0);
                if (degrees % 90 != 0) throw new FormatException("Part " + required(o, "id") + " has an invalid rotation.");
                comps.add(new Component(required(o, "id"), type, o.path("x").asInt(), o.path("y").asInt(), degrees / 90, props));
            }
            List<Wire> wires = new ArrayList<>();
            for (JsonNode w : root.path("wires")) {
                List<Point> pts = new ArrayList<>();
                for (JsonNode p : w.path("points")) {
                    if (!p.isArray() || p.size() != 2) throw new FormatException("A wire point is invalid.");
                    pts.add(new Point(p.get(0).asInt(), p.get(1).asInt()));
                }
                if (pts.size() >= 2) wires.add(new Wire(pts));
            }
            return new Circuit(comps, wires, settings);
        } catch (IllegalArgumentException e) {
            throw new FormatException("The file contains an invalid value: " + e.getMessage());
        }
    }

    private static String required(JsonNode o, String key) throws FormatException {
        JsonNode v = o.get(key);
        if (v == null || !v.isTextual() || v.asText().isBlank()) throw new FormatException("A part is missing its '" + key + "'.");
        return v.asText();
    }

    /** Upgrades older file versions step by step to the current one. */
    private static ObjectNode migrate(ObjectNode root, int version) {
        // Version 1 is the first format. Add "if (version == 1) { …; version = 2; }" steps here as it evolves.
        root.put("version", VERSION);
        return root;
    }
}
