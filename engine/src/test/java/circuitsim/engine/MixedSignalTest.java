package circuitsim.engine;

import circuitsim.engine.analog.AnalogElement;
import circuitsim.engine.analog.AnalogSolver;
import circuitsim.engine.analog.Capacitor;
import circuitsim.engine.analog.OpAmp;
import circuitsim.engine.analog.Resistor;
import circuitsim.engine.analog.VoltageSource;
import circuitsim.engine.analog.Waveform;
import circuitsim.engine.digital.Clock;
import circuitsim.engine.digital.DigitalSimulator;
import circuitsim.engine.digital.Gate;
import circuitsim.engine.digital.Logic;
import circuitsim.engine.digital.LogicInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MixedSignalTest {
    @Test
    void comparatorDrivesLogic() throws Exception {
        // Analog: sine (node 1) vs 2.5 V reference (node 2) into a comparator with 0..5 V rails (node 3).
        List<AnalogElement> analog = List.of(
                new VoltageSource("V1", 1, 0, new Waveform.Sine(2.5, 100, 2.5)),
                new VoltageSource("VREF", 2, 0, new Waveform.Dc(2.5)),
                new OpAmp("U1", 1, 2, 3, 1e5, 5, 0),
                new Resistor("RL", 3, 0, 10_000));
        AnalogSolver solver = new AnalogSolver(analog, new String[] {"0", "IN", "REF", "OUT"});
        DigitalSimulator digital = new DigitalSimulator(2);
        AdcBridge adc = new AdcBridge("ADC", 3, 0, 1.5, 3.5);
        digital.add(adc);
        digital.add(new Gate("INV", Gate.Type.NOT, new int[] {0}, 1, 1e-9));
        Simulator sim = new Simulator(solver, digital, List.of(adc), false);
        sim.reset();
        double dt = 1e-5;
        int highSteps = 0, steps = 0;
        while (sim.time() < 0.02 - dt / 2) {
            sim.step(dt);
            steps++;
            double vin = solver.voltage(1);
            if (digital.value(0) == Logic.HIGH) highSteps++;
            if (Math.abs(vin - 2.5) > 0.5) {
                assertEquals(Logic.of(vin > 2.5), digital.value(0), "at t=" + sim.time());
                assertEquals(Logic.of(vin <= 2.5), digital.value(1));
            }
        }
        assertEquals(0.5, highSteps / (double) steps, 0.02);
    }

    @Test
    void clockThroughDacChargesRc() throws Exception {
        // Digital clock (net 0) → DAC on node 1 → R → C on node 2.
        DacBridge dac = new DacBridge("DAC", 1, 0, 5, 1e-9, 0);
        AnalogSolver solver = new AnalogSolver(
                List.of(dac, new Resistor("R1", 1, 2, 1000), new Capacitor("C1", 2, 0, 1e-6, 0)),
                new String[] {"0", "A", "B"});
        DigitalSimulator digital = new DigitalSimulator(1);
        digital.add(new Clock("CLK", 0, 50)); // high from 10 ms to 20 ms
        digital.listen(0, dac);
        Simulator sim = new Simulator(solver, digital, List.of(), true);
        sim.reset();
        double dt = 1e-5;
        while (sim.time() < 0.011 - dt / 2) sim.step(dt);
        // One millisecond (one time constant) after the rising edge at 10 ms.
        assertEquals(5 * (1 - Math.exp(-1)), solver.voltage(2), 0.05);
    }

    @Test
    void dacRiseTimeRamps() throws Exception {
        DacBridge dac = new DacBridge("DAC", 1, 0, 5, 1, 1e-3);
        AnalogSolver solver = new AnalogSolver(List.of(dac, new Resistor("RL", 1, 0, 1e6)), new String[] {"0", "A"});
        DigitalSimulator digital = new DigitalSimulator(1);
        var in = new circuitsim.engine.digital.LogicInput("IN", 0, true);
        digital.add(in);
        digital.listen(0, dac);
        Simulator sim = new Simulator(solver, digital, List.of(), true);
        sim.reset();
        for (int i = 0; i < 50; i++) sim.step(1e-5);
        assertEquals(2.5, solver.voltage(1), 0.05);
        for (int i = 0; i < 100; i++) sim.step(1e-5);
        assertEquals(5, solver.voltage(1), 0.01);
    }

    @Test
    void operatingPointSettlesThroughBridges() throws Exception {
        DacBridge dac = new DacBridge("DAC", 2, 0, 5, 10, 0);
        AnalogSolver solver = new AnalogSolver(
                List.of(new VoltageSource("V1", 1, 0, new Waveform.Dc(4)), dac, new Resistor("RL", 2, 0, 1e4)),
                new String[] {"0", "IN", "OUT"});
        DigitalSimulator digital = new DigitalSimulator(1);
        AdcBridge adc = new AdcBridge("ADC", 1, 0, 1, 3);
        digital.add(adc);
        digital.listen(0, dac);
        Simulator sim = new Simulator(solver, digital, List.of(adc), true);
        sim.reset();
        sim.solveOperatingPoint();
        assertTrue(solver.voltage(2) > 4.9);
    }

    @Test
    void operatingPointPropagatesThroughDelayedGateAndDoesNotPlungeOnStep() throws Exception {
        DacBridge dac = new DacBridge("DAC", 2, 0, 5, 100, 1e-6);
        AnalogSolver solver = new AnalogSolver(
                List.of(new VoltageSource("V1", 1, 0, new Waveform.Dc(4)), dac, new Resistor("RL", 2, 0, 1e4)),
                new String[] {"0", "IN", "OUT"});
        DigitalSimulator digital = new DigitalSimulator(2);
        AdcBridge adc = new AdcBridge("ADC", 1, 0, 1, 3);
        digital.add(adc);
        digital.add(new Gate("BUF", Gate.Type.BUFFER, new int[] {0}, 1, 10e-9));
        digital.listen(1, dac);
        Simulator sim = new Simulator(solver, digital, List.of(adc), true);
        sim.reset();
        sim.solveOperatingPoint();
        assertTrue(solver.voltage(2) > 4.9);
        assertEquals((solver.voltage(2) - 5.0) / 100.0, solver.current(dac), 1e-6);
        sim.step(1e-7);
        assertTrue(solver.voltage(2) > 4.9, "must not plunge from DC point: " + solver.voltage(2));
    }

    @Test
    void nullAnalogAndDigitalSidesDoNotThrowNpe() throws Exception {
        Simulator sim = new Simulator(null, null, List.of(), false);
        sim.solveOperatingPoint();
        sim.step(1e-6);
        assertEquals(1e-6, sim.time(), 1e-12);
    }

    @Test
    void oscillatingMixedSignalOperatingPointThrowsSimulationException() {
        DacBridge dac = new DacBridge("DAC", 1, 0, 5, 10, 0);
        AnalogSolver solver = new AnalogSolver(List.of(dac, new Resistor("RL", 1, 0, 1e4)), new String[] {"0", "N1"});
        DigitalSimulator digital = new DigitalSimulator(2);
        AdcBridge adc = new AdcBridge("ADC", 1, 0, 1, 3);
        digital.add(adc);
        digital.add(new Gate("INV", Gate.Type.NOT, new int[] {0}, 1, 10e-9));
        digital.listen(1, dac);
        Simulator sim = new Simulator(solver, digital, List.of(adc), true);
        sim.reset();
        assertThrows(SimulationException.class, sim::solveOperatingPoint);
    }

    @Test
    void dacConfigureUpdatesLiveOutputAndTriStateDisconnectsCleanly() throws Exception {
        DacBridge dac = new DacBridge("DAC", 1, 0, 5, 10, 1e-3);
        AnalogSolver solver = new AnalogSolver(List.of(dac, new Resistor("RL", 1, 0, 1e6)), new String[] {"0", "N1"});
        DigitalSimulator digital = new DigitalSimulator(1);
        LogicInput in = new LogicInput("IN", 0, true);
        digital.add(in);
        digital.listen(0, dac);
        Simulator sim = new Simulator(solver, digital, List.of(), true);
        sim.reset();
        sim.solveOperatingPoint();
        dac.configure(0, 3.3, 10, 1e-3);
        sim.step(1e-6);
        assertEquals(3.3, solver.voltage(1), 0.01);
        dac.changed(sim.time(), Logic.Z);
        assertEquals(Double.POSITIVE_INFINITY, dac.nextBreakpoint(sim.time()));
        dac.changed(sim.time(), Logic.HIGH);
        sim.step(1e-6);
        assertEquals(3.3, solver.voltage(1), 0.01);
        // HIGH -> Z -> LOW must not spike to vHigh (3.3 V) and ramp down; it should start cleanly at vLow (0 V).
        dac.changed(sim.time(), Logic.Z);
        dac.changed(sim.time(), Logic.LOW);
        sim.step(1e-6);
        assertEquals(0.0, solver.voltage(1), 1e-6);
    }

    @Test
    void operatingPointSettlesEvenIfAdcHasDelay() throws Exception {
        DacBridge dac = new DacBridge("DAC", 2, 0, 5, 10, 0);
        AnalogSolver solver = new AnalogSolver(
                List.of(new VoltageSource("V1", 1, 0, new Waveform.Dc(4)), dac, new Resistor("RL", 2, 0, 1e4)),
                new String[] {"0", "IN", "OUT"});
        DigitalSimulator digital = new DigitalSimulator(1);
        AdcBridge adc = new AdcBridge("ADC", 1, 0, 1, 3);
        adc.setDelay(10e-9);
        digital.add(adc);
        digital.listen(0, dac);
        Simulator sim = new Simulator(solver, digital, List.of(adc), true);
        sim.reset();
        sim.solveOperatingPoint();
        assertTrue(solver.voltage(2) > 4.9);
    }
}
