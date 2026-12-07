package circuitsim.engine.analog;

/** Time-dependent value of an independent source. */
public sealed interface Waveform {
    double value(double t);

    /** Value used at the end of an integration step [tStart, tEnd] (defaults to {@link #value(double)}). */
    default double valueAtStepEnd(double tStart, double tEnd) { return value(tEnd); }

    default double nextBreakpoint(double t) { return Double.POSITIVE_INFINITY; }

    record Dc(double level) implements Waveform {
        public Dc {
            if (!Double.isFinite(level)) throw new IllegalArgumentException("DC level must be finite");
        }

        public double value(double t) { return level; }
    }

    /** offset + amplitude·sin(2π·f·t). */
    record Sine(double amplitude, double frequency, double offset) implements Waveform {
        public Sine {
            if (!Double.isFinite(amplitude) || !Double.isFinite(offset)
                    || !Double.isFinite(frequency) || !(frequency >= 0)) {
                throw new IllegalArgumentException("Sine waveform parameters must be valid");
            }
        }

        public double value(double t) { return offset + amplitude * Math.sin(2 * Math.PI * frequency * t); }
    }

    /** Starts at {@code high} for duty·period, then {@code low} for the rest of the period. */
    record Square(double low, double high, double frequency, double duty) implements Waveform {
        public Square {
            if (!Double.isFinite(low) || !Double.isFinite(high)
                    || !Double.isFinite(frequency) || !(frequency > 0)
                    || !Double.isFinite(duty) || !(duty > 0 && duty < 1)) {
                throw new IllegalArgumentException("Square waveform requires positive frequency and duty in (0, 1)");
            }
        }

        public double value(double t) {
            double period = 1 / frequency;
            double eps = Math.max(1e-12 * period, 4 * Math.ulp(t));
            double phase = t - Math.floor((t + eps) / period) * period;
            return phase < duty * period - eps ? high : low;
        }

        @Override
        public double valueAtStepEnd(double tStart, double tEnd) {
            return value(0.5 * (tStart + tEnd));
        }

        @Override
        public double nextBreakpoint(double t) {
            double period = 1 / frequency;
            double eps = Math.max(1e-12 * period, 4 * Math.ulp(t));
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
