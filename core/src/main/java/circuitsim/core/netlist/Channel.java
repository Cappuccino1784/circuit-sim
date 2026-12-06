package circuitsim.core.netlist;

import circuitsim.engine.digital.Logic;

/**
 * A measured signal shown on the oscilloscope (analog) or logic analyzer (digital).
 *
 * @param net  net measured by a voltage or logic probe, or -1 for a current probe
 * @param unit "V", "A" or "" for logic
 */
public record Channel(String componentId, boolean digital, int net, String unit) {
    /** Reads the channel from a snapshot. Logic values map to 0, 1, 2 (X) and 3 (Z). */
    public double read(Snapshot s) {
        if (digital) {
            var v = s.logic(net);
            return v == null ? Logic.Z.ordinal() : v.ordinal();
        }
        return net >= 0 ? s.voltage(net) : s.current(componentId);
    }
}
