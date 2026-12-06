package circuitsim.engine;

import circuitsim.engine.digital.DigitalElement;
import circuitsim.engine.digital.DigitalSimulator;
import circuitsim.engine.digital.Logic;

/**
 * Analog-to-digital bridge: reads a node voltage (without loading it) and drives a logic net.
 * Two thresholds give hysteresis, so a noisy or slow signal does not toggle rapidly.
 */
public class AdcBridge extends DigitalElement {
    private final int analogNode;
    private double vLow;
    private double vHigh;
    private Logic state = Logic.X;

    public AdcBridge(String name, int analogNode, int output, double vLow, double vHigh) {
        super(name, new int[0], new int[] {output}, 0);
        this.analogNode = analogNode;
        setThresholds(vLow, vHigh);
    }

    public final void setThresholds(double vLow, double vHigh) {
        if (!Double.isFinite(vLow) || !Double.isFinite(vHigh) || !(vHigh > vLow)) {
            throw new IllegalArgumentException("High threshold must be above low threshold");
        }
        this.vLow = vLow;
        this.vHigh = vHigh;
    }

    public int analogNode() { return analogNode; }

    @Override
    protected void reset() { state = Logic.X; }

    /** Feeds the latest node voltage; schedules an output change if a threshold was crossed. */
    void sample(DigitalSimulator sim, double v) {
        Logic next = state;
        if (state == Logic.X) next = Logic.of(v >= (vLow + vHigh) / 2);
        else if (state == Logic.LOW && v >= vHigh) next = Logic.HIGH;
        else if (state == Logic.HIGH && v <= vLow) next = Logic.LOW;
        if (next != state) {
            state = next;
            sim.poke(this);
        }
    }

    @Override
    protected void evaluate(DigitalSimulator sim) { out(sim, 0, state); }
}
