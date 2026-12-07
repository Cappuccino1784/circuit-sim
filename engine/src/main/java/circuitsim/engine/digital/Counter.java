package circuitsim.engine.digital;

/** 4-bit binary counter: counts on each rising clock edge; RESET = 1 clears it. Inputs CLK, RESET; outputs Q0..Q3. */
public class Counter extends DigitalElement {
    private int count;
    private boolean unknown;
    private Logic lastClock = Logic.X;

    public Counter(String name, int clock, int reset, int[] q, double delay) {
        super(name, new int[] {clock, reset}, q, delay);
        if (q.length != 4) throw new IllegalArgumentException("Counter has 4 outputs");
    }

    @Override
    protected void reset() {
        count = 0;
        unknown = false;
        lastClock = Logic.X;
    }

    @Override
    protected void start(DigitalSimulator sim) {
        lastClock = in(sim, 0);
        for (int i = 0; i < 4; i++) outImmediate(sim, i, unknown ? Logic.X : Logic.of((count >> i & 1) == 1));
    }

    @Override
    protected void evaluate(DigitalSimulator sim) {
        Logic clk = in(sim, 0);
        Logic rst = in(sim, 1);
        if (rst == Logic.HIGH) {
            count = 0;
            unknown = false;
        } else if (rst == Logic.X) {
            if (count != 0 || (lastClock == Logic.LOW && clk == Logic.HIGH)) unknown = true;
        } else if (lastClock == Logic.LOW && clk == Logic.HIGH) {
            count = (count + 1) & 0xF;
        }
        lastClock = clk;
        drive(sim);
    }

    private void drive(DigitalSimulator sim) {
        for (int i = 0; i < 4; i++) out(sim, i, unknown ? Logic.X : Logic.of((count >> i & 1) == 1));
    }
}
