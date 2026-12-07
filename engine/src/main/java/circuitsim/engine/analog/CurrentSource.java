package circuitsim.engine.analog;

/** Ideal current source pushing waveform(t) amperes from pin 0 through the source to pin 1. */
public class CurrentSource extends AnalogElement {
    private Waveform waveform;

    public CurrentSource(String name, int from, int to, Waveform waveform) {
        super(name, from, to);
        this.waveform = waveform;
    }

    public void setWaveform(Waveform waveform) { this.waveform = waveform; }

    @Override
    public void stamp(Mna m, AnalogState s) {
        m.current(n[0], n[1], sample(s) * s.sourceScale());
    }

    @Override
    public double current(AnalogState s) {
        return sample(s);
    }

    private double sample(AnalogState s) {
        return s.isDc() ? waveform.value(s.time()) : waveform.valueAtStepEnd(s.stepStart(), s.time());
    }

    @Override
    public double nextBreakpoint(double t) { return waveform.nextBreakpoint(t); }
}
