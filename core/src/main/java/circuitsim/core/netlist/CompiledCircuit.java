package circuitsim.core.netlist;

import circuitsim.core.model.Component;
import circuitsim.core.model.SimulationSettings;
import circuitsim.core.parts.Binding;
import circuitsim.core.parts.PartDef;
import circuitsim.core.parts.Parts;
import circuitsim.core.parts.PropertyDef;
import circuitsim.engine.SimulationException;
import circuitsim.engine.Simulator;
import circuitsim.engine.analog.AnalogElement;
import circuitsim.engine.digital.Logic;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A circuit turned into a ready-to-run simulator, with the mapping back to parts and nets. */
public final class CompiledCircuit {
    private final Simulator simulator;
    private final Connectivity connectivity;
    private final int[] analogNode;
    private final int[] digitalNet;
    private final Map<String, Binding> bindings;
    private final Map<String, String> partTypes;
    private final List<Channel> scopeChannels;
    private final List<Channel> logicChannels;
    private final SimulationSettings settings;

    CompiledCircuit(Simulator simulator, Connectivity connectivity, int[] analogNode, int[] digitalNet,
                    Map<String, Binding> bindings, Map<String, String> partTypes,
                    List<Channel> scopeChannels, List<Channel> logicChannels,
                    SimulationSettings settings) {
        this.simulator = simulator;
        this.connectivity = connectivity;
        this.analogNode = analogNode;
        this.digitalNet = digitalNet;
        this.bindings = new LinkedHashMap<>(bindings);
        this.partTypes = new LinkedHashMap<>(partTypes);
        this.scopeChannels = List.copyOf(scopeChannels);
        this.logicChannels = List.copyOf(logicChannels);
        this.settings = settings;
        if (simulator.analog() != null) simulator.analog().setTrapezoidal(settings.trapezoidal());
    }

    public Simulator simulator() { return simulator; }

    public Connectivity connectivity() { return connectivity; }

    public SimulationSettings settings() { return settings; }

    /** Up to 4 analog channels for the oscilloscope: voltage and current probes in placement order. */
    public List<Channel> scopeChannels() { return scopeChannels; }

    /** Up to 8 logic channels for the logic analyzer: logic probes, then lamps. */
    public List<Channel> logicChannels() { return logicChannels; }

    public double time() { return simulator.time(); }

    /** Name of a net as used in messages: "ground", "N3" for analog nodes, "logic net 2" for digital ones. */
    public String netName(int net) {
        if (analogNode[net] == 0) return "ground";
        if (analogNode[net] > 0) return "N" + analogNode[net];
        if (digitalNet[net] >= 0) return "logic net " + (digitalNet[net] + 1);
        return "unconnected";
    }

    public boolean isAnalog(int net) { return analogNode[net] >= 0; }

    public void reset() { simulator.reset(); }

    public void solveOperatingPoint() throws SimulationException { simulator.solveOperatingPoint(); }

    /** Advances by one time step from the settings. */
    public void step() throws SimulationException { simulator.step(settings.timeStep()); }

    public boolean isToggleable(String componentId) {
        Binding b = bindings.get(componentId);
        return b != null && b.toggleable();
    }

    public void toggle(String componentId) {
        Binding b = bindings.get(componentId);
        if (b != null && b.toggleable()) b.toggle(simulator);
    }

    /**
     * Applies a part's edited properties to the running simulation.
     * @return false if the part cannot change while running and the simulation must restart
     */
    public boolean update(Component updated) {
        Binding b = bindings.get(updated.id());
        if (b == null || !updated.type().equals(partTypes.get(updated.id()))) return false;
        PartDef def = Parts.get(updated.type());
        for (PropertyDef p : def.properties()) {
            String value = updated.properties().getOrDefault(p.key(), p.defaultValue());
            if (p.validate(value) != null) return false;
        }
        try {
            if (CircuitCompiler.validateCrossProperties(def, updated) != null) return false;
            return b.update(new CircuitCompiler.PropertyReader(def, updated), simulator);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public Snapshot snapshot() {
        int n = connectivity.netCount();
        double[] volts = new double[n];
        Logic[] logic = new Logic[n];
        Arrays.fill(volts, Double.NaN);
        for (int net = 0; net < n; net++) {
            if (analogNode[net] == 0) volts[net] = 0.0;
            else if (analogNode[net] > 0 && simulator.analog() != null) volts[net] = simulator.analog().voltage(analogNode[net]);
            if (digitalNet[net] >= 0) logic[net] = simulator.digital().value(digitalNet[net]);
        }
        Map<String, Double> currents = new HashMap<>();
        Map<String, Boolean> switches = new HashMap<>();
        for (Map.Entry<String, Binding> e : bindings.entrySet()) {
            AnalogElement m = e.getValue().measured();
            if (m != null) currents.put(e.getKey(), simulator.analog().current(m));
            if (e.getValue().toggleable()) switches.put(e.getKey(), e.getValue().isOn());
        }
        return new Snapshot(simulator.time(), volts, logic, currents, switches);
    }
}
