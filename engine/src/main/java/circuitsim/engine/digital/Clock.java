package circuitsim.engine.digital;

/** Square-wave source: starts low and toggles every half period. */
public class Clock extends DigitalElement {
    private double frequency;
    private boolean high;

    public Clock(String name, int output, double frequency) {
        super(name, new int[0], new int[] {output}, 0);
        setFrequency(frequency);
    }

    public final void setFrequency(double frequency) {
        if (!(frequency > 0)) throw new IllegalArgumentException("Frequency must be positive");
        this.frequency = frequency;
    }

    @Override
    protected void reset() { high = false; }

    @Override
    protected void start(DigitalSimulator sim) {
        evaluate(sim);
        sim.wakeAt(this, sim.time() + 0.5 / frequency);
    }

    @Override
    protected void wake(DigitalSimulator sim) {
        high = !high;
        evaluate(sim);
        sim.wakeAt(this, sim.time() + 0.5 / frequency);
    }

    @Override
    protected void evaluate(DigitalSimulator sim) { out(sim, 0, Logic.of(high)); }
}
