package circuitsim.engine.analog;

/** Time-dependent value of an independent source. */
public sealed interface Waveform {
    double value(double t);

    default double nextBreakpoint(double t) { return Double.POSITIVE_INFINITY; }

    record Dc(double level) implements Waveform {
        public double value(double t) { return level; }
    }

    /** offset + amplitude·sin(2π·f·t). */
    record Sine(double amplitude, double frequency, double offset) implements Waveform {
        public double value(double t) { return offset + amplitude * Math.sin(2 * Math.PI * frequency * t); }
    }

    /** Starts at {@code high} for duty·period, then {@code low} for the rest of the period. */
    record Square(double low, double high, double frequency, double duty) implements Waveform {
        public double value(double t) {
            double period = 1 / frequency;
            double phase = t - Math.floor(t / period + 1e-9) * period;
            return phase < duty * period - 1e-12 * period ? high : low;
        }

        @Override
        public double nextBreakpoint(double t) {
            double period = 1 / frequency;
            double eps = 1e-9 * period;
            double k = Math.floor(t / period);
            for (int i = 0; i < 3; i++, k++) {
                double rise = k * period;
                double fall = rise + duty * period;
                if (rise > t + eps) return rise;
                if (fall > t + eps) return fall;
            }
            return Double.POSITIVE_INFINITY;
        }
    }
}
