package circuitsim.engine.analog;

/**
 * Near-ideal op-amp: infinite input impedance, zero output impedance, very high gain and an output
 * that saturates smoothly at the supply rails. Pins: 0 = non-inverting (+), 1 = inverting (−), 2 = output.
 */
public class OpAmp extends AnalogElement {
    private final double gain;
    private final double vMax;
    private final double vMin;
    private double vdLast;

    public OpAmp(String name, int plus, int minus, int out, double gain, double vMax, double vMin) {
        super(name, plus, minus, out);
        if (!(gain > 0) || !Double.isFinite(gain)) throw new IllegalArgumentException("Gain must be positive");
        if (!Double.isFinite(vMax) || !Double.isFinite(vMin) || !(vMax > vMin)) {
            throw new IllegalArgumentException("Positive rail must be above negative rail");
        }
        this.gain = gain;
        this.vMax = vMax;
        this.vMin = vMin;
    }

    @Override
    public int branchCount() { return 1; }

    @Override
    public boolean isNonlinear() { return true; }

    @Override
    public void reset() { vdLast = 0; }

    private double output(double vd) {
        double mid = (vMax + vMin) / 2, half = (vMax - vMin) / 2;
        return mid + half * Math.tanh((gain * vd - mid) / half);
    }

    private double slope(double vd) {
        double mid = (vMax + vMin) / 2, half = (vMax - vMin) / 2;
        double t = Math.tanh((gain * vd - mid) / half);
        return gain * (1 - t * t);
    }

    @Override
    public void stamp(Mna m, AnalogState s) {
        double vd = s.v(n[0]) - s.v(n[1]);
        if (s.iteration() == 0) vdLast = vd;
        double mid = (vMax + vMin) / 2, half = (vMax - vMin) / 2;
        double center = mid / gain, band = half / gain;
        // Break 2-cycle saturation oscillations by snapping across the linear band onto its center.
        if ((vdLast - center) * (vd - center) < 0 && Math.abs(vd - vdLast) > 4 * band) {
            vd = center;
            s.markLimited();
        } else {
            double maxStep = Math.max(4 * band, 0.5 * Math.abs(vdLast - center));
            if (Math.abs(vd - vdLast) > maxStep && Math.abs(vd - center) > 2 * band) {
                vd = vdLast + Math.copySign(maxStep, vd - vdLast);
                s.markLimited();
            }
        }
        vdLast = vd;
        double g = slope(vd);
        // Output branch: v(out) − g·(v+ − v−) = f(vd) − g·vd ; branch current flows out of the output pin into ground.
        m.branchIncidence(n[2], 0, branch);
        int br = m.branchRow(branch);
        m.add(br, m.nodeRow(n[2]), 1);
        m.add(br, m.nodeRow(n[0]), -g);
        m.add(br, m.nodeRow(n[1]), g);
        m.addRhs(br, output(vd) - g * vd);
    }

    /** Current flowing into the output pin (negative while the op-amp sources current). */
    @Override
    public double current(AnalogState s) {
        return s.branch(branch);
    }
}
