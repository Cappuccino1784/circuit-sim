package circuitsim.core.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A placed part. Immutable: edits create a new instance, which makes undo snapshots cheap.
 * Property values keep the text the user typed (for example "4.7k").
 */
public record Component(String id, String type, int x, int y, int rotation, Map<String, String> properties) {
    public Component {
        Objects.requireNonNull(id);
        Objects.requireNonNull(type);
        rotation = Math.floorMod(rotation, 4);
        properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
    }

    public Point position() { return new Point(x, y); }

    public String property(String key) { return properties.get(key); }

    public Component withPosition(int nx, int ny) { return new Component(id, type, nx, ny, rotation, properties); }

    public Component withRotation(int r) { return new Component(id, type, x, y, r, properties); }

    public Component withId(String newId) { return new Component(newId, type, x, y, rotation, properties); }

    public Component withProperty(String key, String value) {
        Map<String, String> p = new LinkedHashMap<>(properties);
        p.put(key, value);
        return new Component(id, type, x, y, rotation, p);
    }
}
