package circuitsim.engine.analog;

/** Inductor using a branch-current formulation; a short circuit in DC. */
public class Inductor extends AnalogElement {
    private double inductance;
    private final double initialCurrent;
    private double iHist;
    private double vHist;

    public Inductor(String name, int a, int b, double inductance, double initialCurrent) {
        super(name, a, b);
        setInductance(inductance);
        if (!Double.isFinite(initialCurrent)) throw new IllegalArgumentException("Initial current must be finite");
        this.initialCurrent = initialCurrent;
        reset();
    }

    public final void setInductance(double l) {
        if (!(l > 0) || !Double.isFinite(l)) throw new IllegalArgumentException("Inductance must be positive");
        this.inductance = l;
    }

    @Override
    public int branchCount() { return 1; }

    @Override
    public void reset() {
        iHist = initialCurrent;
        vHist = 0;
    }

    @Override
    public void stamp(Mna m, AnalogState s) {
        m.branchIncidence(n[0], n[1], branch);
        int br = m.branchRow(branch);
        m.add(br, m.nodeRow(n[0]), 1);
        m.add(br, m.nodeRow(n[1]), -1);
        if (s.isDc()) return; // v = 0
        if (s.isTrapezoidal()) {
            double req = 2 * inductance / s.dt();
            m.add(br, br, -req);
            m.addRhs(br, -req * iHist - vHist);
        } else {
            double req = inductance / s.dt();
            m.add(br, br, -req);
            m.addRhs(br, -req * iHist);
        }
    }

    @Override
    public void accept(AnalogState s) {
        iHist = s.branch(branch);
        vHist = s.v(n[0]) - s.v(n[1]);
    }

    @Override
    public double current(AnalogState s) {
        return iHist;
    }
}
