package circuitsim.app;

import circuitsim.core.model.Circuit;
import circuitsim.core.model.Component;
import circuitsim.core.netlist.Channel;
import circuitsim.core.netlist.CircuitCompiler;
import circuitsim.core.netlist.CompiledCircuit;
import circuitsim.core.netlist.Problem;
import circuitsim.core.netlist.Snapshot;
import circuitsim.core.sim.TraceRecorder;
import circuitsim.engine.SimulationException;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the simulation on a background thread so the window stays responsive. The UI thread calls the
 * public methods; results come back as immutable snapshots and recorded traces.
 */
final class SimulationController {
    enum State { STOPPED, RUNNING, PAUSED, FAILED }

    /** Called on the UI thread when the state or problems change. */
    interface Listener {
        void stateChanged(State state, String message, List<Problem> problems);
    }

    private record Published(int gen, Snapshot snapshot) {}

    private static final long TICK_MS = 16;
    private static final long BUDGET_NS = 12_000_000;

    private final ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "simulation");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<Published> latest = new AtomicReference<>();
    private final AtomicReference<ScheduledFuture<?>> loopRef = new AtomicReference<>();
    private final Listener listener;
    private volatile State state = State.STOPPED;
    private volatile int generation;
    private CompiledCircuit compiled;      // touched by the simulation thread once running
    private TraceRecorder traces;
    private long revision = -1;

    SimulationController(Listener listener) { this.listener = listener; }

    State state() { return state; }

    boolean isActive() { return state == State.RUNNING || state == State.PAUSED; }

    /** Latest results, or null when there are none (stopped, or after an error). */
    Snapshot latest() {
        Published p = latest.get();
        return p != null && p.gen() == generation ? p.snapshot() : null;
    }

    CompiledCircuit compiled() { return compiled; }

    TraceRecorder traces() { return traces; }

    /** True if the running simulation was built from this document revision. */
    boolean matches(long docRevision) { return compiled != null && revision == docRevision; }

    // ------------------------------------------------------------ commands from the UI thread

    void run(Circuit circuit, long docRevision) {
        if (state == State.RUNNING || exec.isShutdown()) return;
        if (!ensureCompiled(circuit, docRevision, true)) return;
        int gen = generation;
        CompiledCircuit cc = compiled;
        TraceRecorder tr = traces;
        setState(State.RUNNING, "Running", problems);
        try {
            loopRef.set(exec.scheduleWithFixedDelay(() -> tick(gen, cc, tr), 0, TICK_MS, TimeUnit.MILLISECONDS));
        } catch (RejectedExecutionException ignored) {
            cancelLoop();
        }
    }

    void pause() {
        if (state != State.RUNNING) return;
        cancelLoop();
        setState(State.PAUSED, "Paused");
    }

    void step(Circuit circuit, long docRevision) {
        pause();
        if (exec.isShutdown() || !ensureCompiled(circuit, docRevision, true)) return;
        int gen = generation;
        CompiledCircuit cc = compiled;
        TraceRecorder tr = traces;
        setState(State.PAUSED, "Paused", problems);
        executeAsync(() -> {
            if (gen != generation) return;
            try {
                cc.step();
                tr.record(cc.snapshot());
                publish(gen, cc);
            } catch (SimulationException e) {
                fail(gen, e);
            } catch (RuntimeException e) {
                fail(gen, unexpected(e));
            }
        });
    }

    /** Solves the DC operating point and shows it; Run then continues from it. */
    void operatingPoint(Circuit circuit, long docRevision) {
        reset(null);
        if (exec.isShutdown() || !ensureCompiled(circuit, docRevision, false)) return;
        int gen = generation;
        CompiledCircuit cc = compiled;
        TraceRecorder tr = traces;
        setState(State.PAUSED, "DC operating point at t = 0", problems);
        executeAsync(() -> {
            if (gen != generation) return;
            try {
                cc.solveOperatingPoint();
                tr.record(cc.snapshot());
                publish(gen, cc);
            } catch (SimulationException e) {
                fail(gen, e);
            } catch (RuntimeException e) {
                fail(gen, unexpected(e));
            }
        });
    }

    /** Stops and discards the simulation; values return to their initial state. */
    void reset(String message) {
        cancelLoop();
        generation++;
        compiled = null;
        traces = null;
        revision = -1;
        latest.set(null);
        setState(State.STOPPED, message == null ? "Stopped" : message, List.of());
    }

    /** Flips a switch in the running simulation. */
    void toggle(String componentId) {
        if (!isActive() || exec.isShutdown()) return;
        int gen = generation;
        CompiledCircuit cc = compiled;
        executeAsync(() -> {
            if (gen != generation) return;
            cc.toggle(componentId);
            publish(gen, cc);
        });
    }

    /**
     * Applies a changed part value to the running simulation.
     * @return false if it could not be applied live (the caller should reset)
     */
    boolean update(Component c) {
        if (!isActive()) return true;
        if (exec.isShutdown()) return false;
        int gen = generation;
        CompiledCircuit cc = compiled;
        Future<Boolean> f = null;
        try {
            f = exec.submit(() -> gen == generation && cc.update(c));
            boolean ok = f.get(2, TimeUnit.SECONDS);
            if (ok) executeAsync(() -> publish(gen, cc));
            return ok;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RejectedExecutionException e) {
            if (f != null) f.cancel(true);
            return false;
        }
    }

    void shutdown() {
        cancelLoop();
        generation++;
        exec.shutdownNow();
    }

    private void executeAsync(Runnable task) {
        if (exec.isShutdown()) return;
        try {
            exec.execute(task);
        } catch (RejectedExecutionException ignored) {
            // shutting down
        }
    }

    // ------------------------------------------------------------ internals

    private boolean ensureCompiled(Circuit circuit, long docRevision, boolean recordInitial) {
        if (compiled != null && revision == docRevision && state != State.FAILED) return true;
        reset(null);
        CircuitCompiler.Result result = CircuitCompiler.compile(circuit.copy());
        if (!result.ok()) {
            setState(State.STOPPED, "Fix the problems listed below before running", result.problems());
            return false;
        }
        compiled = result.compiled();
        List<Channel> channels = new ArrayList<>(compiled.scopeChannels());
        channels.addAll(compiled.logicChannels());
        traces = new TraceRecorder(channels);
        revision = docRevision;
        Snapshot initial = compiled.snapshot();
        if (recordInitial) traces.record(initial);
        latest.set(new Published(generation, initial));
        problems = result.problems();
        return true;
    }

    private List<Problem> problems = List.of();

    private void tick(int gen, CompiledCircuit cc, TraceRecorder traces) {
        if (gen != generation) return;
        double dt = cc.settings().timeStep();
        double target = cc.time() + cc.settings().speed() * TICK_MS / 1000.0;
        double stop = cc.settings().stopTime();
        if (stop > 0) target = Math.min(target, stop);
        long start = System.nanoTime();
        try {
            while (cc.time() < target - dt * 1e-6 && System.nanoTime() - start < BUDGET_NS) {
                cc.step();
                traces.record(cc.snapshot());
            }
        } catch (SimulationException e) {
            fail(gen, e);
            return;
        } catch (RuntimeException e) {
            fail(gen, unexpected(e));
            return;
        }
        publish(gen, cc);
        if (stop > 0 && cc.time() >= stop - dt * 1e-6) {
            cancelLoop();
            Platform.runLater(() -> {
                if (gen == generation && state == State.RUNNING) {
                    setState(State.PAUSED, "Reached the stop time");
                }
            });
        }
    }

    private static SimulationException unexpected(RuntimeException e) {
        return new SimulationException("The simulation stopped unexpectedly: " + e,
                "Reset and try again; please report this with your circuit file.", null);
    }

    private void publish(int gen, CompiledCircuit cc) {
        if (gen != generation) return;
        Snapshot snap = cc.snapshot();
        if (gen == generation) latest.set(new Published(gen, snap));
    }

    private void fail(int gen, SimulationException e) {
        cancelLoop();
        if (gen != generation) return;
        generation++;
        latest.set(null); // never show values from a failed step
        Platform.runLater(() -> {
            List<String> ids = new ArrayList<>();
            // Element names are component ids, so the part can be highlighted.
            if (e.culprit() != null) ids.add(e.culprit());
            Problem p = Problem.error(e.getMessage(), e.hint() == null ? "" : e.hint(), ids);
            setState(State.FAILED, "Stopped: " + e.getMessage(), List.of(p));
        });
    }

    private void cancelLoop() {
        ScheduledFuture<?> f = loopRef.getAndSet(null);
        if (f != null) f.cancel(false);
    }

    private void setState(State s, String message) {
        setState(s, message, problems);
    }

    private void setState(State s, String message, List<Problem> list) {
        state = s;
        problems = List.copyOf(list);
        listener.stateChanged(s, message, problems);
    }
}
