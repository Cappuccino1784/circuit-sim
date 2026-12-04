package circuitsim.core.examples;

import circuitsim.core.edit.Edits;
import circuitsim.core.model.Circuit;
import circuitsim.core.model.Component;
import circuitsim.core.model.Point;
import circuitsim.core.model.SimulationSettings;
import circuitsim.core.model.Wire;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The example circuit library shown on the start screen. */
public final class Examples {
    /** An example: a title, a short description of what to try, and the circuit. */
    public record Example(String title, String description, Circuit circuit) {}

    private Examples() {}

    public static List<Example> all() {
        List<Example> list = new ArrayList<>();
        list.add(make("Voltage divider", "Two resistors split 9 V. The probe reads 9 × 2k / (1k + 2k) = 6 V.",
                0, 1e-3, 1e-4, b -> {
                    b.part("dc-voltage", 4, 4, 1, "voltage", "9");
                    b.part("resistor", 8, 2, 0, "resistance", "1k");
                    b.part("resistor", 16, 4, 1, "resistance", "2k");
                    b.part("voltage-probe", 18, 2, 0);
                    b.wire(4, 4, 4, 2, 8, 2);
                    b.wire(12, 2, 16, 2, 16, 4);
                    b.wire(16, 2, 18, 2);
                    b.groundRail(4, 8, 16, 8, 10);
                }));
        list.add(make("RC charging", "A square wave charges and discharges a capacitor through a resistor. "
                        + "Time constant RC = 10 ms.",
                0, 1e-4, 0.05, b -> {
                    b.part("square-voltage", 4, 4, 1, "low", "0", "high", "5", "frequency", "20");
                    b.part("resistor", 8, 2, 0, "resistance", "1k");
                    b.part("capacitor", 16, 4, 1, "capacitance", "10u");
                    b.part("voltage-probe", 4, 0, 0);
                    b.part("voltage-probe", 18, 2, 0);
                    b.wire(4, 4, 4, 2, 8, 2);
                    b.wire(4, 2, 4, 0);
                    b.wire(12, 2, 16, 2, 16, 4);
                    b.wire(16, 2, 18, 2);
                    b.groundRail(4, 8, 16, 8, 10);
                }));
        list.add(make("RL circuit", "The current through an inductor rises and falls exponentially. "
                        + "Time constant L/R = 1 ms; the current probe shows it.",
                0, 1e-5, 0.01, b -> {
                    b.part("square-voltage", 4, 4, 1, "low", "0", "high", "5", "frequency", "100");
                    b.part("resistor", 8, 2, 0, "resistance", "100");
                    b.part("ammeter", 12, 2, 0);
                    b.part("inductor", 20, 4, 1, "inductance", "100m");
                    b.part("voltage-probe", 22, 2, 0);
                    b.wire(4, 4, 4, 2, 8, 2);
                    b.wire(16, 2, 20, 2, 20, 4);
                    b.wire(20, 2, 22, 2);
                    b.groundRail(4, 8, 20, 8, 10);
                }));
        list.add(make("RLC ringing", "A series RLC circuit rings at about 5 kHz after each step and slowly settles.",
                0, 1e-6, 2e-3, b -> {
                    b.part("square-voltage", 4, 4, 1, "low", "0", "high", "1", "frequency", "500");
                    b.part("resistor", 8, 2, 0, "resistance", "10");
                    b.part("inductor", 14, 2, 0, "inductance", "1m");
                    b.part("capacitor", 22, 4, 1, "capacitance", "1u");
                    b.part("voltage-probe", 24, 2, 0);
                    b.wire(4, 4, 4, 2, 8, 2);
                    b.wire(12, 2, 14, 2);
                    b.wire(18, 2, 22, 2, 22, 4);
                    b.wire(22, 2, 24, 2);
                    b.groundRail(4, 8, 22, 8, 10);
                }));
        list.add(make("Half-wave rectifier", "A diode passes only the positive half of a 10 V, 50 Hz sine; "
                        + "the capacitor smooths the output.",
                0, 5e-5, 0.05, b -> {
                    b.part("ac-voltage", 4, 4, 1, "amplitude", "10", "frequency", "50");
                    b.part("diode", 8, 2, 0);
                    b.part("capacitor", 16, 4, 1, "capacitance", "100u");
                    b.part("resistor", 20, 4, 1, "resistance", "1k");
                    b.part("voltage-probe", 4, 0, 0);
                    b.part("voltage-probe", 22, 2, 0);
                    b.wire(4, 4, 4, 2, 8, 2);
                    b.wire(4, 2, 4, 0);
                    b.wire(12, 2, 16, 2, 16, 4);
                    b.wire(16, 2, 20, 2, 20, 4);
                    b.wire(20, 2, 22, 2);
                    b.groundRail(4, 8, 20, 8, 10);
                    b.wire(16, 8, 16, 10);
                }));
        list.add(make("LED and switch", "Click the switch while the simulation runs to light the LED. "
                        + "The resistor limits the current to about 15 mA.",
                0, 1e-4, 0.1, b -> {
                    b.part("dc-voltage", 4, 4, 1, "voltage", "5");
                    b.part("switch", 8, 2, 0);
                    b.part("ammeter", 12, 2, 0);
                    b.part("resistor", 16, 2, 0, "resistance", "220");
                    b.part("led", 24, 4, 1, "color", "red");
                    b.wire(4, 4, 4, 2, 8, 2);
                    b.wire(20, 2, 24, 2, 24, 4);
                    b.groundRail(4, 8, 24, 8, 10);
                }));
        list.add(make("RC low-pass filter", "At its cut-off frequency of 1 kHz the filter passes 71% of the "
                        + "input amplitude, delayed by an eighth of a period.",
                0, 1e-5, 2e-3, b -> {
                    b.part("ac-voltage", 4, 4, 1, "amplitude", "1", "frequency", "1k");
                    b.part("resistor", 8, 2, 0, "resistance", "1k");
                    b.part("capacitor", 16, 4, 1, "capacitance", "159n");
                    b.part("voltage-probe", 4, 0, 0);
                    b.part("voltage-probe", 18, 2, 0);
                    b.wire(4, 4, 4, 2, 8, 2);
                    b.wire(4, 2, 4, 0);
                    b.wire(12, 2, 16, 2, 16, 4);
                    b.wire(16, 2, 18, 2);
                    b.groundRail(4, 8, 16, 8, 10);
                }));
        list.add(make("Non-inverting amplifier", "An op-amp amplifies a 1 V sine by 1 + 22k/10k = 3.2.",
                0, 1e-5, 2e-3, b -> {
                    b.part("ac-voltage", 4, 5, 1, "amplitude", "1", "frequency", "1k");
                    b.part("opamp", 12, 4, 0);
                    b.part("resistor", 10, 7, 1, "resistance", "10k");
                    b.part("resistor", 12, 8, 0, "resistance", "22k");
                    b.part("voltage-probe", 8, 1, 0);
                    b.part("voltage-probe", 18, 4, 0);
                    b.wire(4, 5, 4, 3, 12, 3);
                    b.wire(8, 3, 8, 1);
                    b.wire(12, 5, 10, 5, 10, 7);
                    b.wire(12, 8, 12, 5);
                    b.wire(16, 8, 16, 4);
                    b.wire(16, 4, 18, 4);
                    b.wire(4, 9, 4, 11, 7, 11);
                    b.ground(7, 11);
                    b.wire(7, 11, 10, 11);
                }));
        list.add(make("Comparator driving logic", "An op-amp compares a slow sine with 2.5 V. An A→D bridge turns "
                        + "its output into a logic signal that drives a lamp and an inverter.",
                0, 1e-3, 1, b -> {
                    b.part("ac-voltage", 4, 5, 1, "amplitude", "2.5", "frequency", "0.5", "offset", "2.5");
                    b.part("dc-voltage", 10, 7, 1, "voltage", "2.5");
                    b.part("opamp", 14, 4, 0, "vPos", "5", "vNeg", "0");
                    b.part("adc", 20, 4, 0);
                    b.part("lamp", 26, 4, 0);
                    b.part("not", 26, 8, 0);
                    b.part("lamp", 32, 8, 0);
                    b.part("voltage-probe", 4, 1, 0);
                    b.part("voltage-probe", 18, 2, 0);
                    b.wire(4, 5, 4, 3, 14, 3);
                    b.wire(4, 3, 4, 1);
                    b.wire(10, 7, 10, 5, 14, 5);
                    b.wire(4, 9, 4, 11, 7, 11);
                    b.ground(7, 11);
                    b.wire(7, 11, 10, 11);
                    b.wire(18, 4, 20, 4);
                    b.wire(18, 4, 18, 2);
                    b.wire(24, 4, 26, 4);
                    b.wire(24, 4, 24, 8, 26, 8);
                    b.wire(30, 8, 32, 8);
                }));
        list.add(make("Logic gates", "Click the switches A and B to check the AND, OR and XOR truth tables.",
                0, 1e-3, 1, b -> {
                    b.part("logic-switch", 2, 2, 0);
                    b.part("logic-switch", 2, 6, 0);
                    b.part("and", 10, 3, 0);
                    b.part("or", 10, 9, 0);
                    b.part("xor", 10, 15, 0);
                    b.part("lamp", 16, 3, 0);
                    b.part("lamp", 16, 9, 0);
                    b.part("lamp", 16, 15, 0);
                    b.wire(4, 2, 10, 2);
                    b.wire(6, 2, 6, 8, 10, 8);
                    b.wire(6, 8, 6, 14, 10, 14);
                    b.wire(4, 6, 8, 6);
                    b.wire(8, 6, 8, 4, 10, 4);
                    b.wire(8, 6, 8, 10, 10, 10);
                    b.wire(8, 10, 8, 16, 10, 16);
                    b.wire(14, 3, 16, 3);
                    b.wire(14, 9, 16, 9);
                    b.wire(14, 15, 16, 15);
                }));
        list.add(make("Half adder", "Adds two bits: XOR gives the sum, AND gives the carry.",
                0, 1e-3, 1, b -> {
                    b.part("logic-switch", 2, 2, 0);
                    b.part("logic-switch", 2, 6, 0);
                    b.part("xor", 10, 3, 0);
                    b.part("and", 10, 9, 0);
                    b.part("lamp", 16, 3, 0);
                    b.part("lamp", 16, 9, 0);
                    b.wire(4, 2, 10, 2);
                    b.wire(6, 2, 6, 8, 10, 8);
                    b.wire(4, 6, 8, 6);
                    b.wire(8, 6, 8, 4, 10, 4);
                    b.wire(8, 6, 8, 10, 10, 10);
                    b.wire(14, 3, 16, 3);
                    b.wire(14, 9, 16, 9);
                }));
        list.add(make("Full adder", "Adds A, B and a carry-in. Try all eight combinations of the switches.",
                0, 1e-3, 1, b -> {
                    b.part("logic-switch", 2, 2, 0);
                    b.part("logic-switch", 2, 6, 0);
                    b.part("logic-switch", 2, 24, 0);
                    b.part("xor", 10, 3, 0);
                    b.part("and", 10, 17, 0);
                    b.part("xor", 20, 4, 0);
                    b.part("and", 20, 11, 0);
                    b.part("or", 28, 14, 0);
                    b.part("lamp", 30, 4, 0);
                    b.part("lamp", 34, 14, 0);
                    b.wire(4, 2, 10, 2);
                    b.wire(6, 2, 6, 16, 10, 16);
                    b.wire(4, 6, 8, 6);
                    b.wire(8, 6, 8, 4, 10, 4);
                    b.wire(8, 6, 8, 18, 10, 18);
                    b.wire(4, 24, 17, 24, 17, 12, 20, 12);
                    b.wire(17, 12, 17, 5, 20, 5);
                    b.wire(14, 3, 20, 3);
                    b.wire(16, 3, 16, 10, 20, 10);
                    b.wire(14, 17, 26, 17, 26, 15, 28, 15);
                    b.wire(24, 11, 25, 11, 25, 13, 28, 13);
                    b.wire(24, 4, 30, 4);
                    b.wire(32, 14, 34, 14);
                }));
        list.add(make("D flip-flop divider", "Q̅ is fed back to D, so Q toggles on every rising clock edge: "
                        + "the output runs at half the clock frequency. Watch the logic analyzer.",
                0, 1e-3, 1, b -> {
                    b.part("clock", 2, 4, 0, "frequency", "2");
                    b.part("dff", 8, 2, 0);
                    b.part("logic-probe", 5, 0, 0);
                    b.part("lamp", 17, 2, 0);
                    b.wire(4, 4, 8, 4);
                    b.wire(5, 4, 5, 0);
                    b.wire(13, 4, 15, 4, 15, 7, 6, 7, 6, 2, 8, 2);
                    b.wire(13, 2, 17, 2);
                }));
        list.add(make("Counter and display", "A clock drives a 4-bit counter; the display shows the count in hex. "
                        + "Turn on RST to clear it.",
                0, 1e-3, 1, b -> {
                    b.part("clock", 2, 2, 0, "frequency", "2");
                    b.part("logic-switch", 2, 6, 0);
                    b.part("counter", 8, 2, 0);
                    b.part("hex-display", 17, 2, 0);
                    b.part("logic-probe", 5, 0, 0);
                    b.wire(4, 2, 8, 2);
                    b.wire(5, 2, 5, 0);
                    b.wire(4, 6, 6, 6, 6, 4, 8, 4);
                    for (int k = 2; k <= 5; k++) b.wire(13, k, 17, k);
                }));
        list.add(make("Clock driving an RC circuit", "A D→A bridge turns a 10 Hz logic clock into a 0–5 V signal "
                        + "that charges a capacitor (time constant 47 ms).",
                0, 1e-4, 0.2, b -> {
                    b.part("clock", 2, 2, 0, "frequency", "10");
                    b.part("dac", 6, 2, 0);
                    b.part("resistor", 12, 2, 0, "resistance", "10k");
                    b.part("capacitor", 18, 4, 1, "capacitance", "4.7u");
                    b.part("voltage-probe", 10, 0, 0);
                    b.part("voltage-probe", 20, 2, 0);
                    b.wire(4, 2, 6, 2);
                    b.wire(10, 2, 12, 2);
                    b.wire(10, 2, 10, 0);
                    b.wire(16, 2, 18, 2, 18, 4);
                    b.wire(18, 2, 20, 2);
                    b.wire(18, 8, 18, 10);
                    b.ground(18, 10);
                }));
        return list;
    }

    private static Example make(String title, String description, double stop, double dt, double speed,
                                Consumer<Builder> body) {
        Builder b = new Builder();
        b.circuit.setSettings(new SimulationSettings(dt, stop, speed, true));
        body.accept(b);
        return new Example(title, description, b.circuit);
    }

    /** Small helper for laying out circuits in code. */
    static final class Builder {
        final Circuit circuit = new Circuit();

        Component part(String type, int x, int y, int rotation, String... keyValues) {
            Component c = Edits.place(circuit, type, x, y, rotation);
            for (int i = 0; i + 1 < keyValues.length; i += 2) c = c.withProperty(keyValues[i], keyValues[i + 1]);
            circuit.replace(c);
            return c;
        }

        void wire(int... xy) {
            List<Point> pts = new ArrayList<>();
            for (int i = 0; i + 1 < xy.length; i += 2) pts.add(new Point(xy[i], xy[i + 1]));
            Wire w = Wire.route(pts);
            if (w == null) throw new IllegalArgumentException("empty wire");
            circuit.wires().add(w);
        }

        void ground(int x, int y) { part("ground", x, y, 0); }

        /** Bottom rail from (x1,y1) and (x2,y2) down to y, with a ground symbol in the middle. */
        void groundRail(int x1, int y1, int x2, int y2, int y) {
            int mid = (x1 + x2) / 2;
            wire(x1, y1, x1, y, mid, y);
            ground(mid, y);
            wire(mid, y, x2, y, x2, y2);
        }
    }
}
