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
        m.current(n[0], n[1], waveform.value(s.time()) * s.sourceScale());
    }

    @Override
    public double current(AnalogState s) {
        return waveform.value(s.time());
    }

    @Override
    public double nextBreakpoint(double t) { return waveform.nextBreakpoint(t); }
}
