package circuitsim.engine;

import circuitsim.engine.analog.AnalogElement;
import circuitsim.engine.analog.AnalogState;
import circuitsim.engine.analog.Mna;
import circuitsim.engine.digital.DigitalSimulator;
import circuitsim.engine.digital.Logic;

/**
 * Digital-to-analog bridge: a voltage source (to ground) with series resistance whose voltage ramps to the
 * new logic level over a finite rise time. X drives the midpoint; Z disconnects the output.
 */
public class DacBridge extends AnalogElement implements DigitalSimulator.NetListener {
    private double vLow;
    private double vHigh;
    private double resistance;
    private double riseTime;
    private double vStart;
    private double vTarget;
    private double tChange;
    private boolean connected;
    private boolean everConnected;
    private Logic lastValue = Logic.Z;

    public DacBridge(String name, int analogOut, double vLow, double vHigh, double resistance, double riseTime) {
        super(name, analogOut);
        configure(vLow, vHigh, resistance, riseTime);
        reset();
    }

    public final void configure(double vLow, double vHigh, double resistance, double riseTime) {
        if (!Double.isFinite(vLow) || !Double.isFinite(vHigh)) {
            throw new IllegalArgumentException("Output voltages must be finite");
        }
        if (!(resistance > 0) || !Double.isFinite(resistance)) {
            throw new IllegalArgumentException("Output resistance must be positive");
        }
        if (!(riseTime >= 0) || !Double.isFinite(riseTime)) {
            throw new IllegalArgumentException("Rise time must not be negative");
        }
        this.vLow = vLow;
        this.vHigh = vHigh;
        this.resistance = resistance;
        this.riseTime = riseTime;
        if (connected) {
            vTarget = targetFor(lastValue);
            vStart = vTarget;
            tChange = Double.NEGATIVE_INFINITY;
        } else if (!everConnected) {
            vStart = vTarget = vLow;
        }
    }

    @Override
    public void reset() {
        lastValue = Logic.Z;
        vStart = vTarget = vLow;
        tChange = Double.NEGATIVE_INFINITY;
        connected = false;
        everConnected = false;
    }

    @Override
    public void changed(double time, Logic value) {
        lastValue = value;
        if (value == Logic.Z) {
            connected = false;
            tChange = Double.NEGATIVE_INFINITY;
            return;
        }
        double nextTarget = targetFor(value);
        if (!connected && everConnected) {
            // Reconnecting from high-Z starts cleanly at the new target instead of spiking to a stale pre-Z voltage.
            vStart = vTarget = nextTarget;
            tChange = Double.NEGATIVE_INFINITY;
        } else {
            vStart = level(time);
            vTarget = nextTarget;
            tChange = (vStart == vTarget || riseTime == 0) ? Double.NEGATIVE_INFINITY : time;
        }
        connected = true;
        everConnected = true;
    }

    private double targetFor(Logic value) {
        return switch (value) {
            case HIGH -> vHigh;
            case LOW -> vLow;
            default -> (vLow + vHigh) / 2;
        };
    }

    private double level(double t) {
        if (riseTime == 0 || t >= tChange + riseTime) return vTarget;
        return vStart + (vTarget - vStart) * (t - tChange) / riseTime;
    }

    @Override
    public void stamp(Mna m, AnalogState s) {
        if (!connected) return;
        double v = (s.isDc() ? vTarget : level(s.time())) * s.sourceScale();
        m.conductance(n[0], 0, 1 / resistance);
        m.current(0, n[0], v / resistance);
    }

    @Override
    public void accept(AnalogState s) {
        if (s.isDc()) {
            vStart = vTarget;
            tChange = Double.NEGATIVE_INFINITY;
        }
    }

    /** Current flowing from the circuit into the bridge output. */
    @Override
    public double current(AnalogState s) {
        double v = s.isDc() ? vTarget : level(s.time());
        return connected ? (s.v(n[0]) - v) / resistance : 0;
    }

    @Override
    public double nextBreakpoint(double t) {
        if (!connected) return Double.POSITIVE_INFINITY;
        double end = tChange + riseTime;
        return end > t ? end : Double.POSITIVE_INFINITY;
    }
}
