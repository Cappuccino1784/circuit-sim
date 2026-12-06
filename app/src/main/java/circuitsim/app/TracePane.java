package circuitsim.app;

import circuitsim.core.netlist.Channel;
import circuitsim.core.parts.Values;
import circuitsim.core.sim.TraceRecorder;
import circuitsim.engine.digital.Logic;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;

/**
 * Oscilloscope (analog channels) or logic analyzer (digital channels): one lane per channel on a shared
 * time axis. Scroll to zoom, drag to pan, click to place a cursor, double-click to follow the latest data.
 */
final class TracePane extends Pane {
    private static final Color[] COLORS = {
            Color.web("#1f6feb"), Color.web("#d6336c"), Color.web("#2f9e44"), Color.web("#e67700"),
            Color.web("#7048e8"), Color.web("#0c8599"), Color.web("#c92a2a"), Color.web("#5c940d")};
    private static final double LABEL_WIDTH = 150;
    private static final double AXIS_HEIGHT = 22;

    private final Canvas canvas = new Canvas();
    private final boolean digital;
    private final int maxChannels;
    private final String emptyHint;
    private TraceRecorder.Traces data;
    private final List<Integer> shown = new ArrayList<>();
    private boolean follow = true;
    private double viewStart;
    private double viewEnd = 1e-3;
    private double cursor = Double.NaN;
    private double dragX;
    private boolean dragged;

    TracePane(boolean digital, int maxChannels, String emptyHint) {
        this.digital = digital;
        this.maxChannels = maxChannels;
        this.emptyHint = emptyHint;
        getChildren().add(canvas);
        setMinHeight(120);
        setOnScroll(e -> {
            if (data == null || e.getDeltaY() == 0) return;
            double t = timeAt(e.getX());
            double f = e.getDeltaY() > 0 ? 0.8 : 1.25;
            double nextStart = t - (t - viewStart) * f;
            double nextEnd = t + (viewEnd - t) * f;
            double span = nextEnd - nextStart;
            double minSpan = Math.max(1e-12, Math.abs(t) * 1e-12);
            if (!Double.isFinite(span) || span < minSpan || span > 1e12) return;
            follow = false;
            viewStart = nextStart;
            viewEnd = nextEnd;
            redraw();
        });
        setOnMousePressed(e -> {
            dragX = e.getX();
            dragged = false;
        });
        setOnMouseDragged(e -> {
            if (data == null) return;
            double dt = (e.getX() - dragX) / plotWidth() * (viewEnd - viewStart);
            if (Math.abs(e.getX() - dragX) > 2) dragged = true;
            if (!dragged) return;
            follow = false;
            viewStart -= dt;
            viewEnd -= dt;
            dragX = e.getX();
            redraw();
        });
        setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY || dragged) return;
            if (e.getClickCount() == 2) {
                follow = true;
                cursor = Double.NaN;
            } else if (e.getX() > LABEL_WIDTH) {
                cursor = timeAt(e.getX());
            }
            redraw();
        });
    }

    void setData(TraceRecorder.Traces traces) {
        data = traces;
        shown.clear();
        if (traces != null) {
            for (int i = 0; i < traces.channels().size() && shown.size() < maxChannels; i++) {
                if (traces.channels().get(i).digital() == digital) shown.add(i);
            }
        }
        redraw();
    }

    void clear() {
        follow = true;
        cursor = Double.NaN;
        setData(null);
    }

    private double plotWidth() { return Math.max(10, getWidth() - LABEL_WIDTH - 10); }

    private double timeAt(double x) { return viewStart + (x - LABEL_WIDTH) / plotWidth() * (viewEnd - viewStart); }

    private double xAt(double t) { return LABEL_WIDTH + (t - viewStart) / (viewEnd - viewStart) * plotWidth(); }

    @Override
    protected void layoutChildren() {
        if (canvas.getWidth() != getWidth() || canvas.getHeight() != getHeight()) {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            redraw();
        }
    }

    void redraw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double w = canvas.getWidth(), h = canvas.getHeight();
        g.setFill(Color.web("#fbfbfd"));
        g.fillRect(0, 0, w, h);
        g.setFont(Font.font(12));
        g.setTextBaseline(VPos.CENTER);
        if (data == null || shown.isEmpty() || data.size() == 0) {
            g.setFill(Color.web("#7a8291"));
            g.setTextAlign(TextAlignment.CENTER);
            g.fillText(emptyHint, w / 2, h / 2);
            return;
        }
        double[] time = data.time();
        int n = time.length;
        double tEnd = time[n - 1];
        if (follow) {
            double span = Math.max(tEnd - time[0], 1e-9);
            viewStart = time[0];
            viewEnd = time[0] + span;
        }
        if (viewEnd <= viewStart) viewEnd = viewStart + 1e-9;
        double plotH = h - AXIS_HEIGHT;
        if (plotH <= 4) return;
        double lane = plotH / shown.size();

        drawAxis(g, w, h, plotH);
        int first = lowerBound(time, viewStart), last = Math.min(n - 1, lowerBound(time, viewEnd) + 1);
        first = Math.max(0, first - 1);
        double readAt = Double.isNaN(cursor) ? tEnd : cursor;
        int digitalIdx;
        int analogIdx;
        if (Double.isNaN(cursor)) {
            digitalIdx = analogIdx = n - 1;
        } else {
            int ub = upperBound(time, readAt);
            digitalIdx = Math.max(0, Math.min(n - 1, ub - 1));
            if (ub <= 0) analogIdx = 0;
            else if (ub >= n) analogIdx = n - 1;
            else analogIdx = Math.abs(readAt - time[ub - 1]) <= Math.abs(time[ub] - readAt) ? ub - 1 : ub;
        }

        for (int k = 0; k < shown.size(); k++) {
            int ch = shown.get(k);
            Channel c = data.channels().get(ch);
            double[] v = data.values()[ch];
            double top = k * lane + 4, bottom = (k + 1) * lane - 4;
            Color color = COLORS[k % COLORS.length];
            g.setStroke(Color.web("#e3e6ec"));
            g.setLineWidth(1);
            g.strokeLine(LABEL_WIDTH, (k + 1) * lane, w, (k + 1) * lane);
            // Label column: name and value at the cursor (or the latest value).
            int idx = c.digital() ? digitalIdx : analogIdx;
            String value = c.digital() ? "logic " + Logic.values()[(int) v[idx]].symbol() : Values.format(v[idx], c.unit());
            g.setTextAlign(TextAlignment.LEFT);
            if (lane >= 36) {
                g.setFill(color);
                g.fillRect(6, top + 4, 10, 10);
                g.setFill(Color.web("#1d2330"));
                g.fillText(c.componentId(), 22, top + 9);
                g.setFill(Color.web("#4a5160"));
                g.fillText(value, 22, top + 25);
            } else {
                double midY = (top + bottom) / 2;
                g.setFill(color);
                g.fillRect(6, midY - 5, 10, 10);
                g.setFill(Color.web("#1d2330"));
                g.fillText(c.componentId() + ": " + value, 22, midY);
            }
            if (c.digital()) drawDigital(g, time, v, first, last, top, bottom, color, plotH);
            else drawAnalog(g, time, v, first, last, top, bottom, color, c.unit(), plotH);
        }
        if (!Double.isNaN(cursor)) {
            withPlotClip(g, plotH, () -> {
                double x = xAt(cursor);
                g.setStroke(Color.web("#495057"));
                g.setLineDashes(4, 3);
                g.strokeLine(x, 0, x, plotH);
                g.setLineDashes((double[]) null);
                g.setFill(Color.web("#495057"));
                g.setTextAlign(TextAlignment.LEFT);
                g.fillText("cursor " + Values.format(cursor, "s"), Math.max(LABEL_WIDTH + 4, Math.min(x + 4, w - 110)), 10);
            });
        }
    }

    private void withPlotClip(GraphicsContext g, double plotH, Runnable draw) {
        g.save();
        g.beginPath();
        g.rect(LABEL_WIDTH, 0, Math.max(0, getWidth() - LABEL_WIDTH), plotH);
        g.clip();
        draw.run();
        g.restore();
    }

    private void drawAxis(GraphicsContext g, double w, double h, double plotH) {
        g.setStroke(Color.web("#adb5bd"));
        g.setLineWidth(1);
        g.strokeLine(LABEL_WIDTH, plotH, w, plotH);
        double span = viewEnd - viewStart;
        double raw = span / Math.max(2, plotWidth() / 90);
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double step = raw / mag < 2 ? 2 * mag : raw / mag < 5 ? 5 * mag : 10 * mag;
        if (!Double.isFinite(step) || step <= 0) return;
        g.setFill(Color.web("#4a5160"));
        g.setTextAlign(TextAlignment.CENTER);
        double start = Math.ceil(viewStart / step) * step;
        for (int i = 0; i < 100; i++) {
            double t = start + i * step;
            if (t > viewEnd) break;
            double x = xAt(t);
            if (x < LABEL_WIDTH || x > w) continue;
            g.setStroke(Color.web("#eef0f4"));
            g.strokeLine(x, 0, x, plotH);
            g.fillText(Values.format(Math.abs(t) < step / 1e6 ? 0 : t, "s"), x, plotH + AXIS_HEIGHT / 2);
        }
    }

    private void drawAnalog(GraphicsContext g, double[] time, double[] v, int first, int last,
                            double top, double bottom, Color color, String unit, double plotH) {
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (int i = first; i <= last; i++) {
            if (Double.isFinite(v[i])) {
                min = Math.min(min, v[i]);
                max = Math.max(max, v[i]);
            }
        }
        if (min == Double.MAX_VALUE) return;
        if (max - min < 1e-12) {
            double pad = Math.max(Math.abs(max) * 0.1, 1e-9);
            min -= pad;
            max += pad;
        }
        double margin = (max - min) * 0.08;
        min -= margin;
        max += margin;
        g.setFill(Color.web("#7a8291"));
        g.setTextAlign(TextAlignment.RIGHT);
        g.setFont(Font.font(10));
        g.fillText(Values.format(max, unit), LABEL_WIDTH - 4, top + 6);
        g.fillText(Values.format(min, unit), LABEL_WIDTH - 4, bottom - 6);
        g.setFont(Font.font(12));
        double finalMin = min, finalMax = max;
        withPlotClip(g, plotH, () -> {
            if (finalMin < 0 && finalMax > 0) {
                double y0 = bottom - (0 - finalMin) / (finalMax - finalMin) * (bottom - top);
                g.setStroke(Color.web("#dee2e6"));
                g.strokeLine(LABEL_WIDTH, y0, getWidth(), y0);
            }
            g.setStroke(color);
            g.setFill(color);
            g.setLineWidth(1.5);
            int count = last - first + 1;
            int stride = Math.max(1, count / (int) Math.max(1, plotWidth() * 2));
            g.beginPath();
            int runPoints = 0;
            double lastX = 0, lastY = 0;
            int prev = -1;
            for (int i = first; i <= last; i += stride) {
                prev = i;
                if (!Double.isFinite(v[i])) {
                    if (runPoints == 1) g.fillOval(lastX - 2.5, lastY - 2.5, 5, 5);
                    runPoints = 0;
                    continue;
                }
                double x = xAt(time[i]), y = bottom - (v[i] - finalMin) / (finalMax - finalMin) * (bottom - top);
                if (runPoints == 0) g.moveTo(x, y);
                else g.lineTo(x, y);
                runPoints++;
                lastX = x;
                lastY = y;
            }
            if (prev < last && Double.isFinite(v[last])) {
                double x = xAt(time[last]), y = bottom - (v[last] - finalMin) / (finalMax - finalMin) * (bottom - top);
                if (runPoints == 0) g.moveTo(x, y);
                else g.lineTo(x, y);
                runPoints++;
                lastX = x;
                lastY = y;
            }
            if (runPoints == 1) g.fillOval(lastX - 2.5, lastY - 2.5, 5, 5);
            g.stroke();
        });
    }

    private void drawDigital(GraphicsContext g, double[] time, double[] v, int first, int last,
                             double top, double bottom, Color color, double plotH) {
        double hi = (bottom - top <= 12) ? top + 2 : top + 8;
        double lo = (bottom - top <= 12) ? bottom - 2 : bottom - 4;
        double mid = (hi + lo) / 2;
        withPlotClip(g, plotH, () -> {
            g.setLineWidth(1.5);
            int i = first;
            while (i <= last) {
                int j = i;
                while (j + 1 <= last && v[j + 1] == v[i]) j++;
                double rawEnd = j + 1 < time.length ? time[j + 1] : (time.length == 1 ? viewEnd : time[j]);
                double x0 = Math.max(LABEL_WIDTH, xAt(time[i]));
                double x1 = Math.min(getWidth(), xAt(rawEnd));
                if (x1 < LABEL_WIDTH || x0 > getWidth() || x1 < x0) {
                    i = j + 1;
                    continue;
                }
                if (x1 == x0 && time.length == 1) x1 = Math.min(getWidth(), x0 + 4);
                Logic l = Logic.values()[(int) v[i]];
                switch (l) {
                    case HIGH -> {
                        g.setStroke(color);
                        g.strokeLine(x0, hi, x1, hi);
                    }
                    case LOW -> {
                        g.setStroke(color);
                        g.strokeLine(x0, lo, x1, lo);
                    }
                    case X -> {
                        g.setFill(Symbols.UNKNOWN.deriveColor(0, 1, 1, 0.2));
                        g.fillRect(x0, hi, x1 - x0, lo - hi);
                        g.setStroke(Symbols.UNKNOWN);
                        g.strokeRect(x0, hi, x1 - x0, lo - hi);
                        if (x1 - x0 > 14) {
                            g.setFill(Symbols.UNKNOWN);
                            g.setTextAlign(TextAlignment.CENTER);
                            g.fillText("X", (x0 + x1) / 2, mid);
                        }
                    }
                    case Z -> {
                        g.setStroke(Color.GRAY);
                        g.setLineDashes(4, 3);
                        g.strokeLine(x0, mid, x1, mid);
                        g.setLineDashes((double[]) null);
                    }
                }
                if (j + 1 <= last && l.isKnown() && Logic.values()[(int) v[j + 1]].isKnown()) {
                    g.setStroke(color);
                    double xe = xAt(time[j + 1]);
                    if (xe >= LABEL_WIDTH && xe <= getWidth()) g.strokeLine(xe, hi, xe, lo);
                }
                i = j + 1;
            }
        });
    }

    private static int upperBound(double[] a, double key) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (a[m] <= key) lo = m + 1;
            else hi = m;
        }
        return lo;
    }

    private static int lowerBound(double[] a, double key) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (a[m] < key) lo = m + 1;
            else hi = m;
        }
        return lo;
    }
}
