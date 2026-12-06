package circuitsim.core.parts;

import circuitsim.engine.AdcBridge;
import circuitsim.engine.DacBridge;
import circuitsim.engine.Simulator;
import circuitsim.engine.analog.AnalogElement;
import circuitsim.engine.analog.Capacitor;
import circuitsim.engine.analog.CurrentSource;
import circuitsim.engine.analog.Diode;
import circuitsim.engine.analog.Inductor;
import circuitsim.engine.analog.OpAmp;
import circuitsim.engine.analog.Resistor;
import circuitsim.engine.analog.Switch;
import circuitsim.engine.analog.VoltageSource;
import circuitsim.engine.analog.Waveform;
import circuitsim.engine.digital.Clock;
import circuitsim.engine.digital.Counter;
import circuitsim.engine.digital.FlipFlop;
import circuitsim.engine.digital.Gate;
import circuitsim.engine.digital.LogicInput;
import circuitsim.engine.digital.TriStateBuffer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Function;

import static circuitsim.core.parts.PinDef.analog;
import static circuitsim.core.parts.PinDef.in;
import static circuitsim.core.parts.PinDef.out;
import static circuitsim.core.parts.PinDef.tristateOut;
import static circuitsim.core.parts.PropertyDef.choice;
import static circuitsim.core.parts.PropertyDef.flag;
import static circuitsim.core.parts.PropertyDef.fraction;
import static circuitsim.core.parts.PropertyDef.nonNegative;
import static circuitsim.core.parts.PropertyDef.number;
import static circuitsim.core.parts.PropertyDef.positive;

/** The catalogue of all parts. */
public final class Parts {
    public static final String GROUND = "ground";
    public static final String VOLTAGE_PROBE = "voltage-probe";
    public static final String AMMETER = "ammeter";
    public static final String LAMP = "lamp";
    public static final String LOGIC_PROBE = "logic-probe";
    public static final String HEX_DISPLAY = "hex-display";
    public static final String LED = "led";

    /** Forward-voltage of LED colours at 10 mA. */
    public static final Map<String, Double> LED_COLORS = Map.of(
            "red", 1.8, "yellow", 2.0, "green", 2.1, "blue", 3.0, "white", 3.0);

    private static final Map<String, PartDef> BY_ID = new LinkedHashMap<>();
    private static final int[][] TWO_PIN_PATH = {{0, 1}};
    private static final int[][] NO_PATH = {};
    private static final int[] TWO_PIN_BOUNDS = {0, -1, 4, 1};

    private Parts() {}

    public static Collection<PartDef> all() { return Collections.unmodifiableCollection(BY_ID.values()); }

    public static Optional<PartDef> find(String id) { return Optional.ofNullable(BY_ID.get(id)); }

    public static PartDef get(String id) {
        PartDef d = BY_ID.get(id);
        if (d == null) throw new IllegalArgumentException("Unknown part type '" + id + "'");
        return d;
    }

    /** Parts whose name, category or keywords contain the query (case-insensitive). */
    public static List<PartDef> search(String query) {
        String q = query.strip().toLowerCase(Locale.ROOT);
        List<PartDef> result = new ArrayList<>();
        for (PartDef d : BY_ID.values()) {
            String hay = (d.name() + " " + d.category() + " " + d.keywords()).toLowerCase(Locale.ROOT);
            if (q.isEmpty() || hay.contains(q)) result.add(d);
        }
        return result;
    }

    private static void register(PartDef d) {
        if (BY_ID.put(d.id(), d) != null) throw new IllegalStateException("Duplicate part " + d.id());
    }

    // ---------------------------------------------------------------- bindings

    /** Binding for an element with one live-updatable value. */
    private static <E extends AnalogElement> Binding measured(E e, BiPredicate<E, BuildContext> update) {
        return new Binding() {
            @Override public AnalogElement measured() { return e; }

            @Override public boolean update(BuildContext p, Simulator sim) {
                if (!update.test(e, p)) return false;
                if (sim.analog() != null) sim.analog().markDiscontinuity();
                return true;
            }
        };
    }

    private static Binding fixed(AnalogElement e) {
        return new Binding() {
            @Override public AnalogElement measured() { return e; }
        };
    }

    private static Binding twoPinSource(BuildContext ctx, Function<BuildContext, Waveform> waveform, boolean current) {
        if (current) {
            CurrentSource s = new CurrentSource(ctx.name(), ctx.node(0), ctx.node(1), waveform.apply(ctx));
            ctx.add(s);
            return measured(s, (e, p) -> { e.setWaveform(waveform.apply(p)); return true; });
        }
        VoltageSource s = new VoltageSource(ctx.name(), ctx.node(0), ctx.node(1), waveform.apply(ctx));
        ctx.add(s);
        return measured(s, (e, p) -> { e.setWaveform(waveform.apply(p)); return true; });
    }

    private static Binding gate(BuildContext ctx, Gate.Type type, int inputs) {
        int[] in = new int[inputs];
        for (int i = 0; i < inputs; i++) in[i] = ctx.net(i);
        Gate g = new Gate(ctx.name(), type, in, ctx.net(inputs), ctx.number("delay"));
        ctx.add(g);
        return new Binding() {
            @Override public boolean update(BuildContext p, Simulator sim) {
                g.setDelay(p.number("delay"));
                return true;
            }
        };
    }

    private static double ledSaturationCurrent(String color) {
        double vf = LED_COLORS.getOrDefault(color, 1.8);
        return 0.01 / Math.exp(vf / (2 * 0.025852));
    }

    // ---------------------------------------------------------------- catalogue

    static {
        PropertyDef delay = positive("delay", "Delay", "10n", "s");

        // Analog
        register(new PartDef("resistor", "Resistor", "Analog", "R ohm", "R",
                List.of(analog("a", 0, 0), analog("b", 4, 0)),
                List.of(positive("resistance", "Resistance", "1k", "Ω")),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, false, "resistance", ctx -> {
                    Resistor r = new Resistor(ctx.name(), ctx.node(0), ctx.node(1), ctx.number("resistance"));
                    ctx.add(r);
                    return measured(r, (e, p) -> { e.setResistance(p.number("resistance")); return true; });
                }));
        register(new PartDef("capacitor", "Capacitor", "Analog", "C farad", "C",
                List.of(analog("a", 0, 0), analog("b", 4, 0)),
                List.of(positive("capacitance", "Capacitance", "1u", "F"),
                        number("initialVoltage", "Initial voltage", "0", "V")),
                TWO_PIN_BOUNDS, NO_PATH, false, "capacitance", ctx -> {
                    double initV = ctx.number("initialVoltage");
                    Capacitor c = new Capacitor(ctx.name(), ctx.node(0), ctx.node(1),
                            ctx.number("capacitance"), initV);
                    ctx.add(c);
                    return measured(c, (e, p) -> {
                        if (Double.compare(p.number("initialVoltage"), initV) != 0) return false;
                        e.setCapacitance(p.number("capacitance"));
                        return true;
                    });
                }));
        register(new PartDef("inductor", "Inductor", "Analog", "L coil henry", "L",
                List.of(analog("a", 0, 0), analog("b", 4, 0)),
                List.of(positive("inductance", "Inductance", "1m", "H"),
                        number("initialCurrent", "Initial current", "0", "A")),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, false, "inductance", ctx -> {
                    double initI = ctx.number("initialCurrent");
                    Inductor l = new Inductor(ctx.name(), ctx.node(0), ctx.node(1),
                            ctx.number("inductance"), initI);
                    ctx.add(l);
                    return measured(l, (e, p) -> {
                        if (Double.compare(p.number("initialCurrent"), initI) != 0) return false;
                        e.setInductance(p.number("inductance"));
                        return true;
                    });
                }));
        register(new PartDef("dc-voltage", "DC voltage source", "Sources", "battery supply V", "V",
                List.of(analog("+", 0, 0), analog("−", 4, 0)),
                List.of(number("voltage", "Voltage", "5", "V")),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, true, "voltage",
                ctx -> twoPinSource(ctx, p -> new Waveform.Dc(p.number("voltage")), false)));
        register(new PartDef("ac-voltage", "AC (sine) source", "Sources", "sine wave signal generator V", "V",
                List.of(analog("+", 0, 0), analog("−", 4, 0)),
                List.of(positive("amplitude", "Amplitude", "1", "V"),
                        positive("frequency", "Frequency", "1k", "Hz"),
                        number("offset", "DC offset", "0", "V")),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, true, "frequency",
                ctx -> twoPinSource(ctx, p -> new Waveform.Sine(
                        p.number("amplitude"), p.number("frequency"), p.number("offset")), false)));
        register(new PartDef("square-voltage", "Square-wave source", "Sources", "pulse signal generator V", "V",
                List.of(analog("+", 0, 0), analog("−", 4, 0)),
                List.of(number("low", "Low level", "0", "V"),
                        number("high", "High level", "5", "V"),
                        positive("frequency", "Frequency", "1k", "Hz"),
                        fraction("duty", "Duty cycle", "0.5")),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, true, "frequency",
                ctx -> twoPinSource(ctx, p -> new Waveform.Square(
                        p.number("low"), p.number("high"), p.number("frequency"), p.number("duty")), false)));
        register(new PartDef("dc-current", "DC current source", "Sources", "I ampere", "I",
                List.of(analog("in", 0, 0), analog("out", 4, 0)),
                List.of(number("current", "Current", "1m", "A")),
                TWO_PIN_BOUNDS, NO_PATH, false, "current",
                ctx -> twoPinSource(ctx, p -> new Waveform.Dc(p.number("current")), true)));
        register(new PartDef(GROUND, "Ground", "Sources", "GND 0V earth common", "GND",
                List.of(analog("gnd", 0, 0)), List.of(),
                new int[] {-1, 0, 1, 2}, new int[][] {{0, -1}}, false, null, ctx -> Binding.NONE));
        register(new PartDef("switch", "Switch", "Analog", "SPST toggle button", "S",
                List.of(analog("a", 0, 0), analog("b", 4, 0)),
                List.of(flag("closed", "Closed", false)),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, false, null, ctx -> {
                    Switch s = new Switch(ctx.name(), ctx.node(0), ctx.node(1), ctx.flag("closed"));
                    ctx.add(s);
                    return new Binding() {
                        @Override public AnalogElement measured() { return s; }
                        @Override public boolean toggleable() { return true; }
                        @Override public boolean isOn() { return s.isClosed(); }
                        @Override public void toggle(Simulator sim) {
                            s.setClosed(!s.isClosed());
                            sim.analog().markDiscontinuity();
                        }
                        @Override public boolean update(BuildContext p, Simulator sim) {
                            s.setInitiallyClosed(p.flag("closed"));
                            sim.analog().markDiscontinuity();
                            return true;
                        }
                    };
                }));
        register(new PartDef("diode", "Diode", "Analog", "D rectifier silicon", "D",
                List.of(analog("anode", 0, 0), analog("cathode", 4, 0)),
                List.of(positive("is", "Saturation current", "10f", "A"),
                        positive("n", "Emission coefficient", "1", "")),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, false, null, ctx -> {
                    Diode d = new Diode(ctx.name(), ctx.node(0), ctx.node(1), ctx.number("is"), ctx.number("n"));
                    ctx.add(d);
                    return fixed(d);
                }));
        register(new PartDef(LED, "LED", "Analog", "light emitting diode lamp", "D",
                List.of(analog("anode", 0, 0), analog("cathode", 4, 0)),
                List.of(choice("color", "Colour", List.of("red", "green", "yellow", "blue", "white"))),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, false, "color", ctx -> {
                    Diode d = new Diode(ctx.name(), ctx.node(0), ctx.node(1), ledSaturationCurrent(ctx.text("color")), 2);
                    ctx.add(d);
                    return fixed(d);
                }));
        register(new PartDef("opamp", "Op-amp (ideal)", "Analog", "operational amplifier comparator", "U",
                List.of(analog("+", 0, -1), analog("−", 0, 1), analog("out", 4, 0)),
                List.of(positive("gain", "Open-loop gain", "100k", ""),
                        number("vPos", "Positive rail", "15", "V"),
                        number("vNeg", "Negative rail", "-15", "V")),
                new int[] {0, -2, 4, 2}, new int[][] {{2, -1}}, false, null, ctx -> {
                    OpAmp op = new OpAmp(ctx.name(), ctx.node(0), ctx.node(1), ctx.node(2),
                            ctx.number("gain"), ctx.number("vPos"), ctx.number("vNeg"));
                    ctx.add(op);
                    return fixed(op);
                }));
        register(new PartDef(AMMETER, "Current probe (ammeter)", "Measure", "current meter A probe", "A",
                List.of(analog("in", 0, 0), analog("out", 4, 0)), List.of(),
                TWO_PIN_BOUNDS, TWO_PIN_PATH, true, null, ctx -> {
                    VoltageSource s = new VoltageSource(ctx.name(), ctx.node(0), ctx.node(1), new Waveform.Dc(0));
                    ctx.add(s);
                    return fixed(s);
                }));
        register(new PartDef(VOLTAGE_PROBE, "Voltage probe", "Measure", "voltmeter scope channel P", "P",
                List.of(analog("in", 0, 0)), List.of(),
                new int[] {0, -2, 2, 0}, NO_PATH, false, null, ctx -> Binding.NONE));

        // Digital
        for (Gate.Type t : List.of(Gate.Type.AND, Gate.Type.OR, Gate.Type.NAND, Gate.Type.NOR, Gate.Type.XOR, Gate.Type.XNOR)) {
            register(new PartDef(t.name().toLowerCase(Locale.ROOT), t.name() + " gate", "Logic", "logic gate", "G",
                    List.of(in("A", 0, -1), in("B", 0, 1), out("Y", 4, 0)), List.of(delay),
                    new int[] {0, -2, 4, 2}, NO_PATH, false, null, ctx -> gate(ctx, t, 2)));
        }
        register(new PartDef("not", "NOT gate (inverter)", "Logic", "inverter logic gate", "G",
                List.of(in("A", 0, 0), out("Y", 4, 0)), List.of(delay),
                TWO_PIN_BOUNDS, NO_PATH, false, null, ctx -> gate(ctx, Gate.Type.NOT, 1)));
        register(new PartDef("buffer", "Buffer", "Logic", "logic gate", "G",
                List.of(in("A", 0, 0), out("Y", 4, 0)), List.of(delay),
                TWO_PIN_BOUNDS, NO_PATH, false, null, ctx -> gate(ctx, Gate.Type.BUFFER, 1)));
        register(new PartDef("tristate", "Tri-state buffer", "Logic", "enable high impedance Z bus", "G",
                List.of(in("A", 0, 0), in("EN", 2, -2), tristateOut("Y", 4, 0)), List.of(delay),
                new int[] {0, -2, 4, 1}, NO_PATH, false, null, ctx -> {
                    TriStateBuffer b = new TriStateBuffer(ctx.name(), ctx.net(0), ctx.net(1), ctx.net(2), ctx.number("delay"));
                    ctx.add(b);
                    return Binding.NONE;
                }));
        register(new PartDef("logic-switch", "Logic switch", "Logic", "input toggle 0 1 button", "SW",
                List.of(out("Y", 2, 0)), List.of(flag("on", "On (1)", false)),
                new int[] {-1, -1, 2, 1}, NO_PATH, false, null, ctx -> {
                    LogicInput in = new LogicInput(ctx.name(), ctx.net(0), ctx.flag("on"));
                    ctx.add(in);
                    return new Binding() {
                        @Override public boolean toggleable() { return true; }
                        @Override public boolean isOn() { return in.isHigh(); }
                        @Override public void toggle(Simulator sim) { in.set(sim.digital(), !in.isHigh()); }
                        @Override public boolean update(BuildContext p, Simulator sim) {
                            in.setInitial(sim.digital(), p.flag("on"));
                            return true;
                        }
                    };
                }));
        register(new PartDef("clock", "Clock", "Logic", "oscillator square pulse timer", "CLK",
                List.of(out("Y", 2, 0)), List.of(positive("frequency", "Frequency", "1", "Hz")),
                new int[] {-1, -1, 2, 1}, NO_PATH, false, "frequency", ctx -> {
                    Clock c = new Clock(ctx.name(), ctx.net(0), ctx.number("frequency"));
                    ctx.add(c);
                    return new Binding() {
                        @Override public boolean update(BuildContext p, Simulator sim) {
                            c.setFrequency(p.number("frequency"), sim.digital());
                            return true;
                        }
                    };
                }));
        register(new PartDef(LAMP, "Lamp", "Logic", "output light indicator", "L",
                List.of(in("A", 0, 0)), List.of(),
                new int[] {0, -1, 3, 1}, NO_PATH, false, null, ctx -> Binding.NONE));
        register(new PartDef(LOGIC_PROBE, "Logic probe", "Measure", "logic analyzer channel state", "LP",
                List.of(in("A", 0, 0)), List.of(),
                new int[] {0, -1, 3, 1}, NO_PATH, false, null, ctx -> Binding.NONE));
        register(new PartDef(HEX_DISPLAY, "7-segment display (hex)", "Logic", "seven segment digit decoder", "DSP",
                List.of(in("D0", 0, 0), in("D1", 0, 1), in("D2", 0, 2), in("D3", 0, 3)), List.of(),
                new int[] {0, -1, 4, 4}, NO_PATH, false, null, ctx -> Binding.NONE));
        register(new PartDef("dff", "D flip-flop", "Logic", "register latch memory edge", "FF",
                List.of(in("D", 0, 0), in("CLK", 0, 2), out("Q", 5, 0), out("Q̅", 5, 2)), List.of(delay),
                new int[] {0, -1, 5, 3}, NO_PATH, false, null, ctx -> {
                    ctx.add(new FlipFlop(ctx.name(), FlipFlop.Type.D, new int[] {ctx.net(0), ctx.net(1)},
                            ctx.net(2), ctx.net(3), ctx.number("delay")));
                    return Binding.NONE;
                }));
        register(new PartDef("jkff", "JK flip-flop", "Logic", "toggle register memory edge", "FF",
                List.of(in("J", 0, 0), in("CLK", 0, 1), in("K", 0, 2), out("Q", 5, 0), out("Q̅", 5, 2)), List.of(delay),
                new int[] {0, -1, 5, 3}, NO_PATH, false, null, ctx -> {
                    ctx.add(new FlipFlop(ctx.name(), FlipFlop.Type.JK, new int[] {ctx.net(0), ctx.net(1), ctx.net(2)},
                            ctx.net(3), ctx.net(4), ctx.number("delay")));
                    return Binding.NONE;
                }));
        register(new PartDef("counter", "4-bit counter", "Logic", "binary count register", "CNT",
                List.of(in("CLK", 0, 0), in("RST", 0, 2),
                        out("Q0", 5, 0), out("Q1", 5, 1), out("Q2", 5, 2), out("Q3", 5, 3)), List.of(delay),
                new int[] {0, -1, 5, 4}, NO_PATH, false, null, ctx -> {
                    ctx.add(new Counter(ctx.name(), ctx.net(0), ctx.net(1),
                            new int[] {ctx.net(2), ctx.net(3), ctx.net(4), ctx.net(5)}, ctx.number("delay")));
                    return Binding.NONE;
                }));

        // Mixed signal
        register(new PartDef("adc", "A→D bridge", "Mixed", "analog to digital threshold comparator converter", "B",
                List.of(analog("in", 0, 0), out("out", 4, 0)),
                List.of(number("vLow", "Low threshold", "1.5", "V"), number("vHigh", "High threshold", "3.5", "V")),
                TWO_PIN_BOUNDS, NO_PATH, false, null, ctx -> {
                    AdcBridge b = new AdcBridge(ctx.name(), ctx.node(0), ctx.net(1), ctx.number("vLow"), ctx.number("vHigh"));
                    ctx.addAdc(b);
                    return new Binding() {
                        @Override public boolean update(BuildContext p, Simulator sim) {
                            b.setThresholds(p.number("vLow"), p.number("vHigh"));
                            return true;
                        }
                    };
                }));
        register(new PartDef("dac", "D→A bridge", "Mixed", "digital to analog driver converter", "B",
                List.of(in("in", 0, 0), analog("out", 4, 0)),
                List.of(number("vLow", "Low output", "0", "V"), number("vHigh", "High output", "5", "V"),
                        positive("resistance", "Output resistance", "100", "Ω"),
                        nonNegative("riseTime", "Rise time", "1u", "s")),
                TWO_PIN_BOUNDS, new int[][] {{1, -1}}, false, null, ctx -> {
                    DacBridge b = new DacBridge(ctx.name(), ctx.node(1), ctx.number("vLow"), ctx.number("vHigh"),
                            ctx.number("resistance"), ctx.number("riseTime"));
                    ctx.addDac(b, 0);
                    return measured(b, (e, p) -> {
                        e.configure(p.number("vLow"), p.number("vHigh"), p.number("resistance"), p.number("riseTime"));
                        return true;
                    });
                }));
    }
}
