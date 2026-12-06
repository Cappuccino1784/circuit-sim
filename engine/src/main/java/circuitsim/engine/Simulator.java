package circuitsim.engine;

import circuitsim.engine.analog.AnalogSolver;
import circuitsim.engine.digital.DigitalSimulator;

import java.util.List;

/**
 * Runs the analog solver and the digital engine on one time line. The analog side advances to the earlier
 * of its next time step or the next digital event, so bridge outputs change at the right moment.
 */
public final class Simulator {
    private final AnalogSolver analog;
    private final DigitalSimulator digital;
    private final List<AdcBridge> adcs;
    private final boolean hasDac;
    private double time;

    /** Either side may be null when the circuit has no parts of that kind. */
    public Simulator(AnalogSolver analog, DigitalSimulator digital, List<AdcBridge> adcs, boolean hasDac) {
        this.analog = analog;
        this.digital = digital;
        this.adcs = List.copyOf(adcs);
        this.hasDac = hasDac;
        reset();
    }

    public AnalogSolver analog() { return analog; }

    public DigitalSimulator digital() { return digital; }

    public double time() { return time; }

    public void reset() {
        time = 0;
        if (analog != null) analog.reset();
        if (digital != null) digital.reset();
    }

    /** Computes the DC operating point at the current time (capacitors open, inductors shorted). */
    public void solveOperatingPoint() throws SimulationException {
        if (digital != null) digital.settleOperatingPoint();
        if (analog == null) return;
        // Bridges can feed back (analog → logic → analog), so repeat until the logic side settles.
        for (int pass = 0; pass < 20; pass++) {
            analog.solveDc();
            if (digital == null) return;
            long before = digital.changeCount();
            digital.settleOperatingPoint(this::sampleAdcs);
            if (digital.changeCount() == before && digital.nextEventTime() > time) return;
        }
        throw new SimulationException(
                "The mixed-signal operating point did not settle.",
                "Check for a feedback loop between analog and logic bridges.",
                null);
    }

    /** Advances simulated time by dt. */
    public void step(double dt) throws SimulationException {
        if (!(dt > 0) || !Double.isFinite(dt)) throw new IllegalArgumentException("Time step must be positive");
        double target = time + dt;
        if (analog == null) {
            if (digital != null) digital.runUntil(target);
            time = target;
            return;
        }
        double eps = Math.min(dt * 0.25, Math.max(Math.ulp(target), dt * 1e-12));
        if (digital != null) {
            long before = digital.changeCount();
            digital.runUntil(time);
            if (hasDac && digital.changeCount() != before) analog.markDiscontinuity();
        }
        while (time < target - eps) {
            double lookEps = Math.max(Math.ulp(time), dt * 1e-15);
            double next = Math.min(target, analog.nextBreakpoint(time + lookEps));
            if (hasDac && digital != null) {
                double te = digital.nextEventTime();
                if (te > time + lookEps) next = Math.min(next, te);
            }
            double stepDt = next - analog.time();
            if (stepDt <= 0) break;
            analog.advance(stepDt);
            time = analog.time();
            if (digital != null) {
                long before = digital.changeCount();
                digital.runUntil(time);
                sampleAdcs();
                digital.runUntil(time);
                if (hasDac && digital.changeCount() != before) analog.markDiscontinuity();
            }
        }
    }

    private void sampleAdcs() {
        for (AdcBridge a : adcs) a.sample(digital, analog.voltage(a.analogNode()));
    }
}
