package circuitsim.core.sim;

import circuitsim.core.netlist.Channel;
import circuitsim.core.netlist.Snapshot;
import circuitsim.engine.digital.Logic;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Keeps the history of scope and logic-analyzer channels. Memory is capped: when the buffer is full,
 * every other sample is dropped and recording continues at half the rate, so the whole run stays visible.
 * Thread-safe: the simulation thread records while the screen reads copies.
 */
public final class TraceRecorder {
    /** An immutable copy of the recorded data. values[channel][sample]. */
    public record Traces(List<Channel> channels, double[] time, double[][] values) {
        public int size() { return time.length; }
    }

    private final List<Channel> channels;
    private final int capacity;
    private final double[] time;
    private final double[][] values;
    private int size;
    private long stride = 1;
    private long calls;
    private long version;

    public TraceRecorder(List<Channel> channels) {
        this(channels, 100_000);
    }

    public TraceRecorder(List<Channel> channels, int capacity) {
        this.channels = List.copyOf(channels);
        this.capacity = Math.max(16, capacity & ~1);
        this.time = new double[this.capacity];
        this.values = new double[this.channels.size()][this.capacity];
    }

    public List<Channel> channels() { return channels; }

    public synchronized long version() { return version; }

    public synchronized boolean isEmpty() { return size == 0; }

    public synchronized void record(Snapshot s) {
        if (calls++ % stride != 0) return;
        if (size == capacity) {
            for (int i = 0; i < capacity / 2; i++) {
                time[i] = time[2 * i];
                for (double[] v : values) v[i] = v[2 * i];
            }
            size = capacity / 2;
            if (stride <= Long.MAX_VALUE / 2) stride *= 2;
        }
        time[size] = s.time();
        for (int c = 0; c < channels.size(); c++) values[c][size] = channels.get(c).read(s);
        size++;
        version++;
    }

    public synchronized void clear() {
        size = 0;
        stride = 1;
        calls = 0;
        version++;
    }

    public synchronized Traces copy() {
        double[][] v = new double[values.length][];
        for (int c = 0; c < values.length; c++) v[c] = Arrays.copyOf(values[c], size);
        return new Traces(channels, Arrays.copyOf(time, size), v);
    }

    /** Writes all channels as CSV (comma-separated, one row per sample) for spreadsheets. */
    public void writeCsv(Appendable out) throws IOException {
        Traces t = copy();
        out.append("time (s)");
        for (Channel c : t.channels()) {
            String header = c.componentId() + (c.digital() ? " (logic)" : " (" + c.unit() + ")");
            out.append(',').append(escapeCsv(header));
        }
        out.append("\r\n");
        for (int i = 0; i < t.size(); i++) {
            out.append(String.format(Locale.ROOT, "%.9g", t.time()[i]));
            for (int c = 0; c < t.channels().size(); c++) {
                double v = t.values()[c][i];
                out.append(',');
                if (t.channels().get(c).digital()) out.append(Logic.values()[(int) v].symbol());
                else out.append(String.format(Locale.ROOT, "%.6g", v));
            }
            out.append("\r\n");
        }
    }

    private static String escapeCsv(String field) {
        String safe = field;
        if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
        if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\r') >= 0 || safe.indexOf('\n') >= 0) {
            return '"' + safe.replace("\"", "\"\"") + '"';
        }
        return safe;
    }
}
