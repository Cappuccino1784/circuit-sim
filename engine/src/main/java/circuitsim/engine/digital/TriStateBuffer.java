package circuitsim.engine.digital;

/** Passes its input through while enable is 1; otherwise lets go of the output (Z). */
public class TriStateBuffer extends DigitalElement {
    public TriStateBuffer(String name, int input, int enable, int output, double delay) {
        super(name, new int[] {input, enable}, new int[] {output}, delay);
    }

    @Override
    boolean isCombinational() { return true; }

    @Override
    protected void evaluate(DigitalSimulator sim) {
        Logic en = in(sim, 1);
        Logic v = switch (en) {
            case HIGH -> in(sim, 0);
            case LOW -> Logic.Z;
            default -> Logic.X;
        };
        out(sim, 0, v);
    }
}
