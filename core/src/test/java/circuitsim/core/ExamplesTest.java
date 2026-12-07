package circuitsim.core;

import circuitsim.core.examples.Examples;
import circuitsim.core.model.Circuit;
import circuitsim.core.netlist.CircuitCompiler;
import circuitsim.core.netlist.CompiledCircuit;
import circuitsim.core.netlist.Connectivity;
import circuitsim.core.netlist.Snapshot;
import circuitsim.core.parts.Parts;
import circuitsim.core.sim.TraceRecorder;
import circuitsim.engine.digital.Logic;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The release criteria's reference circuits, run through the whole model → netlist → engine path. */
class ExamplesTest {
    private static Examples.Example example(String title) {
        return Examples.all().stream().filter(e -> e.title().equals(title)).findFirst().orElseThrow();
    }

    private static CompiledCircuit compile(String title) {
        Circuit c = example(title).circuit();
        var r = CircuitCompiler.compile(c);
        assertTrue(r.ok(), title + ": " + r.problems());
        assertTrue(r.problems().isEmpty(), title + " should have no warnings: " + r.problems());
        return r.compiled();
    }

    private static void runUntil(CompiledCircuit cc, double t) throws Exception {
        while (cc.time() < t - cc.settings().timeStep() / 2) cc.step();
    }

    private static double probe(CompiledCircuit cc, Snapshot s, int index) {
        return cc.scopeChannels().get(index).read(s);
    }

    private static Logic lamp(CompiledCircuit cc, Snapshot s, String id) {
        Connectivity con = cc.connectivity();
        return s.logic(con.netOf(id, 0));
    }

    @Test
    void thereAreFifteenExamplesAndAllCompileCleanly() throws Exception {
        List<Examples.Example> all = Examples.all();
        assertEquals(15, all.size());
        for (Examples.Example e : all) {
            CompiledCircuit cc = compile(e.title());
            for (int i = 0; i < 50; i++) cc.step();
        }
    }

    @Test
    void voltageDivider() throws Exception {
        CompiledCircuit cc = compile("Voltage divider");
        cc.solveOperatingPoint();
        assertEquals(6.0, probe(cc, cc.snapshot(), 0), 0.06);
    }

    @Test
    void rcCharge() throws Exception {
        CompiledCircuit cc = compile("RC charging");
        runUntil(cc, 0.010); // one time constant into the high half-period
        assertEquals(5 * (1 - Math.exp(-1)), probe(cc, cc.snapshot(), 1), 0.05 * 0.632 * 5 / 5);
    }

    @Test
    void rlcRinging() throws Exception {
        CompiledCircuit cc = compile("RLC ringing");
        double r = 10, l = 1e-3, c = 1e-6, alpha = r / (2 * l), w0 = 1 / Math.sqrt(l * c), wd = Math.sqrt(w0 * w0 - alpha * alpha);
        runUntil(cc, 1e-4);
        double t = cc.time();
        double expected = 1 - Math.exp(-alpha * t) * (Math.cos(wd * t) + alpha / wd * Math.sin(wd * t));
        assertEquals(expected, probe(cc, cc.snapshot(), 0), 0.01);
    }

    @Test
    void rectifierOutputStaysPositive() throws Exception {
        CompiledCircuit cc = compile("Half-wave rectifier");
        double min = 0, max = 0;
        while (cc.time() < 0.1) {
            cc.step();
            double v = probe(cc, cc.snapshot(), 1);
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        assertTrue(min > -0.01, "min " + min);
        assertTrue(max > 9.0 && max < 9.5, "peak about 10 V minus a diode drop, got " + max);
    }

    @Test
    void ledLightsWhenSwitchCloses() throws Exception {
        CompiledCircuit cc = compile("LED and switch");
        runUntil(cc, 1e-3);
        assertEquals(0, cc.snapshot().current("A1"), 1e-6);
        cc.toggle("S1");
        runUntil(cc, 2e-3);
        double i = cc.snapshot().current("A1");
        assertTrue(i > 0.012 && i < 0.016, "LED current " + i);
    }

    @Test
    void lowPassFilterAt71Percent() throws Exception {
        CompiledCircuit cc = compile("RC low-pass filter");
        double peak = 0;
        while (cc.time() < 0.010) {
            cc.step();
            if (cc.time() > 0.005) peak = Math.max(peak, probe(cc, cc.snapshot(), 1));
        }
        assertEquals(1 / Math.sqrt(2), peak, 0.01);
    }

    @Test
    void nonInvertingAmplifierGain() throws Exception {
        CompiledCircuit cc = compile("Non-inverting amplifier");
        runUntil(cc, 0.25e-3); // sine peak
        Snapshot s = cc.snapshot();
        assertEquals(3.2 * probe(cc, s, 0), probe(cc, s, 1), 0.032);
    }

    @Test
    void comparatorDrivesLogic() throws Exception {
        CompiledCircuit cc = compile("Comparator driving logic");
        runUntil(cc, 0.5); // sine at its peak (5 V)
        Snapshot s = cc.snapshot();
        assertEquals(Logic.HIGH, lamp(cc, s, "L1"));
        assertEquals(Logic.LOW, lamp(cc, s, "L2"));
        runUntil(cc, 1.5); // sine at its minimum (0 V)
        s = cc.snapshot();
        assertEquals(Logic.LOW, lamp(cc, s, "L1"));
        assertEquals(Logic.HIGH, lamp(cc, s, "L2"));
    }

    @Test
    void fullAdderTruthTable() throws Exception {
        CompiledCircuit cc = compile("Full adder");
        boolean[] state = new boolean[3];
        String[] sw = {"SW1", "SW2", "SW3"};
        for (int v = 0; v < 8; v++) {
            for (int b = 0; b < 3; b++) {
                boolean want = (v >> b & 1) == 1;
                if (state[b] != want) {
                    cc.toggle(sw[b]);
                    state[b] = want;
                }
            }
            for (int i = 0; i < 3; i++) cc.step();
            Snapshot s = cc.snapshot();
            int ones = Integer.bitCount(v);
            assertEquals(Logic.of((ones & 1) == 1), lamp(cc, s, "L1"), "sum for " + v);
            assertEquals(Logic.of(ones >= 2), lamp(cc, s, "L2"), "carry for " + v);
        }
    }

    @Test
    void counterCountsAndDisplays() throws Exception {
        CompiledCircuit cc = compile("Counter and display");
        runUntil(cc, 3.1); // 2 Hz clock: rising edges at 0.25, 0.75, …, 2.75 s -> 6 edges
        Snapshot s = cc.snapshot();
        int count = 0;
        for (int i = 0; i < 4; i++) if (s.logic(cc.connectivity().netOf("DSP1", i)) == Logic.HIGH) count |= 1 << i;
        assertEquals(6, count);
        cc.toggle("SW1");
        cc.step();
        s = cc.snapshot();
        for (int i = 0; i < 4; i++) assertEquals(Logic.LOW, s.logic(cc.connectivity().netOf("DSP1", i)));
    }

    @Test
    void dacDrivesRc() throws Exception {
        CompiledCircuit cc = compile("Clock driving an RC circuit");
        runUntil(cc, 0.05 + 0.047); // clock rises at 50 ms; one time constant later
        double v = probe(cc, cc.snapshot(), 1);
        // The 100 Ω bridge output resistance adds to the 10k resistor.
        assertEquals(5 * (1 - Math.exp(-0.047 / (10_100 * 4.7e-6))), v, 0.05);
    }

    @Test
    void tracesExportAsCsv() throws Exception {
        CompiledCircuit cc = compile("D flip-flop divider");
        TraceRecorder rec = new TraceRecorder(cc.logicChannels(), 64);
        for (int i = 0; i < 2000; i++) {
            cc.step();
            rec.record(cc.snapshot());
        }
        TraceRecorder.Traces t = rec.copy();
        assertTrue(t.size() <= 64 && t.size() >= 32, "history is capped: " + t.size());
        StringWriter out = new StringWriter();
        rec.writeCsv(out);
        String csv = out.toString();
        assertTrue(csv.startsWith("time (s),LP1 (logic),L1 (logic)"), csv.substring(0, 60));
        assertTrue(csv.contains(",1,") || csv.contains(",1\r\n"));
    }

    @Test
    void everyPartHasAUsableDefinition() {
        for (var d : Parts.all()) {
            assertTrue(d.bounds().length == 4, d.id());
            for (var p : d.properties()) assertEquals(null, p.validate(p.defaultValue()), d.id() + "." + p.key());
        }
    }

    @Test
    void rlCircuitLogicGatesHalfAdderAndDividerBehaveCorrectly() throws Exception {
        CompiledCircuit rl = compile("RL circuit");
        runUntil(rl, 1e-3); // L/R = 100m / 100 = 1 ms
        assertEquals(0.05 * (1 - Math.exp(-1)), rl.snapshot().current("A1"), 0.002);

        CompiledCircuit gates = compile("Logic gates");
        gates.toggle("SW1");
        gates.step();
        Snapshot sg = gates.snapshot();
        assertEquals(Logic.LOW, lamp(gates, sg, "L1"));  // AND
        assertEquals(Logic.HIGH, lamp(gates, sg, "L2")); // OR
        assertEquals(Logic.HIGH, lamp(gates, sg, "L3")); // XOR

        CompiledCircuit ha = compile("Half adder");
        ha.toggle("SW1");
        ha.toggle("SW2");
        ha.step();
        Snapshot sha = ha.snapshot();
        assertEquals(Logic.LOW, lamp(ha, sha, "L1"));  // SUM
        assertEquals(Logic.HIGH, lamp(ha, sha, "L2")); // CARRY

        CompiledCircuit div = compile("D flip-flop divider");
        runUntil(div, 0.30); // 2 Hz clock rises at 0.25 s
        assertEquals(Logic.HIGH, lamp(div, div.snapshot(), "L1"));
        runUntil(div, 0.80); // second rising edge at 0.75 s
        assertEquals(Logic.LOW, lamp(div, div.snapshot(), "L1"));
    }

    @Test
    void csvHeaderEscapesSpecialCharacters() throws Exception {
        var ch = List.of(new circuitsim.core.netlist.Channel("=A,1", false, 0, "V"));
        TraceRecorder rec = new TraceRecorder(ch, 16);
        rec.record(new Snapshot(0.0, new double[] {1.23}, new Logic[] {null}, java.util.Map.of(), java.util.Map.of()));
        StringWriter out = new StringWriter();
        rec.writeCsv(out);
        assertTrue(out.toString().startsWith("time (s),\"'=A,1 (V)\"\r\n"));
    }
}
