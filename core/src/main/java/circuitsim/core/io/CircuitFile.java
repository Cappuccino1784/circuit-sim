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
import java.nio.file.AccessDeniedException;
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
    private static final int MAX_COORD = 1_000_000;
    private static final long MAX_FILE_BYTES = 16L * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private CircuitFile() {}

    /** A file that cannot be opened, with a message for the user. */
    public static final class FormatException extends Exception {
        public FormatException(String message) { super(message); }
    }

    /** Saves via a temporary file, so a failure never leaves a half-written circuit behind. */
    public static void save(Circuit circuit, Path path) throws IOException {
        Path abs = path.toAbsolutePath();
        Path dir = abs.getParent();
        if (dir == null) throw new IOException("Target path has no parent directory: " + path);
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, ".circuitsim-", ".tmp");
        Throwable primary = null;
        try {
            Files.writeString(tmp, toJson(circuit), StandardCharsets.UTF_8);
            moveWithRetry(tmp, abs);
        } catch (IOException | RuntimeException | Error t) {
            primary = t;
            throw t;
        } finally {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException cleanupEx) {
                if (primary != null) primary.addSuppressed(cleanupEx);
            }
        }
    }

    private static void moveWithRetry(Path tmp, Path target) throws IOException {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AccessDeniedException e) {
                if (attempt == 2) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    public static Circuit load(Path path) throws IOException, FormatException {
        if (Files.size(path) > MAX_FILE_BYTES) {
            throw new FormatException("The circuit file is too large to open.");
        }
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
        if (text == null) throw new FormatException("This is not a CircuitSim circuit file.");
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (JsonProcessingException e) {
            throw new FormatException("The file is damaged or is not a CircuitSim circuit (" + e.getOriginalMessage() + ").");
        }
        if (root == null || !root.isObject() || !FORMAT.equals(root.path("format").asText())) {
            throw new FormatException("This is not a CircuitSim circuit file.");
        }
        JsonNode verNode = root.get("version");
        if (verNode == null || !verNode.isIntegralNumber()) {
            throw new FormatException("The file has no valid format version.");
        }
        if (!verNode.canConvertToInt()) {
            if (verNode.asText().startsWith("-")) throw new FormatException("The file has no valid format version.");
            throw new FormatException("This circuit was saved by a newer version of CircuitSim (file format "
                    + verNode.asText() + "). Please update the app to open it.");
        }
        int version = verNode.asInt();
        if (version < 1) throw new FormatException("The file has no valid format version.");
        if (version > VERSION) {
            throw new FormatException("This circuit was saved by a newer version of CircuitSim (file format "
                    + version + "). Please update the app to open it.");
        }
        root = migrate((ObjectNode) root, version);
        try {
            SimulationSettings settings = parseSettings(root.get("settings"));
            List<Component> comps = new ArrayList<>();
            JsonNode compsNode = root.get("components");
            if (compsNode != null) {
                if (!compsNode.isArray()) throw new FormatException("'components' must be an array.");
                for (JsonNode o : compsNode) {
                    if (!o.isObject()) throw new FormatException("A component entry is invalid.");
                    String id = required(o, "id");
                    String type = required(o, "type");
                    if (Parts.find(type).isEmpty()) {
                        throw new FormatException("The circuit uses a part this version does not know: '" + type + "'.");
                    }
                    Map<String, String> props = new LinkedHashMap<>(Parts.get(type).defaultProperties());
                    JsonNode propsNode = o.get("properties");
                    if (propsNode != null) {
                        if (!propsNode.isObject()) throw new FormatException("Part " + id + " has invalid properties.");
                        for (Iterator<Map.Entry<String, JsonNode>> it = propsNode.fields(); it.hasNext(); ) {
                            Map.Entry<String, JsonNode> e = it.next();
                            if (!e.getValue().isTextual()) {
                                throw new FormatException("Part " + id + " property '" + e.getKey() + "' must be text.");
                            }
                            props.put(e.getKey(), e.getValue().asText());
                        }
                    }
                    int x = intField(o, "x", 0, "Part " + id + " has an invalid coordinate.");
                    int y = intField(o, "y", 0, "Part " + id + " has an invalid coordinate.");
                    int degrees = intField(o, "rotation", 0, "Part " + id + " has an invalid rotation.");
                    if (degrees % 90 != 0) throw new FormatException("Part " + id + " has an invalid rotation.");
                    comps.add(new Component(id, type, x, y, degrees / 90, props));
                }
            }
            List<Wire> wires = new ArrayList<>();
            JsonNode wiresNode = root.get("wires");
            if (wiresNode != null) {
                if (!wiresNode.isArray()) throw new FormatException("'wires' must be an array.");
                for (JsonNode w : wiresNode) {
                    if (!w.isObject()) throw new FormatException("A wire entry is invalid.");
                    JsonNode ptsNode = w.get("points");
                    if (ptsNode == null || !ptsNode.isArray()) throw new FormatException("A wire is missing its points.");
                    List<Point> pts = new ArrayList<>();
                    for (JsonNode p : ptsNode) {
                        if (!p.isArray() || p.size() != 2
                                || !p.get(0).isIntegralNumber() || !p.get(0).canConvertToInt()
                                || !p.get(1).isIntegralNumber() || !p.get(1).canConvertToInt()) {
                            throw new FormatException("A wire point is invalid.");
                        }
                        int px = checkedCoord(p.get(0).asInt(), "A wire point is out of range.");
                        int py = checkedCoord(p.get(1).asInt(), "A wire point is out of range.");
                        pts.add(new Point(px, py));
                    }
                    if (pts.size() < 2) throw new FormatException("A wire needs at least two points.");
                    wires.add(new Wire(pts));
                }
            }
            return new Circuit(comps, wires, settings);
        } catch (IllegalArgumentException e) {
            throw new FormatException("The file contains an invalid value: " + e.getMessage());
        }
    }

    private static SimulationSettings parseSettings(JsonNode s) throws FormatException {
        SimulationSettings d = SimulationSettings.DEFAULT;
        if (s == null || s.isMissingNode()) return d;
        if (!s.isObject()) throw new FormatException("Simulation settings are invalid.");
        double timeStep = doubleField(s, "timeStep", d.timeStep());
        double stopTime = doubleField(s, "stopTime", d.stopTime());
        double speed = doubleField(s, "speed", d.speed());
        boolean trapezoidal = true;
        JsonNode integ = s.get("integration");
        if (integ != null) {
            if (!integ.isTextual()) throw new FormatException("Invalid integration method.");
            String mode = integ.asText();
            if ("backward-euler".equals(mode)) trapezoidal = false;
            else if (!"trapezoidal".equals(mode)) throw new FormatException("Unknown integration method: '" + mode + "'.");
        }
        return new SimulationSettings(timeStep, stopTime, speed, trapezoidal);
    }

    private static double doubleField(JsonNode o, String key, double def) throws FormatException {
        JsonNode n = o.get(key);
        if (n == null) return def;
        if (!n.isNumber()) throw new FormatException("Setting '" + key + "' must be a number.");
        double v = n.asDouble();
        if (!Double.isFinite(v)) throw new FormatException("Setting '" + key + "' must be finite.");
        return v;
    }

    private static int intField(JsonNode o, String key, int def, String err) throws FormatException {
        JsonNode n = o.get(key);
        if (n == null) return def;
        if (!n.isIntegralNumber() || !n.canConvertToInt()) throw new FormatException(err);
        return checkedCoord(n.asInt(), err);
    }

    private static int checkedCoord(int v, String err) throws FormatException {
        if (v < -MAX_COORD || v > MAX_COORD) throw new FormatException(err);
        return v;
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
