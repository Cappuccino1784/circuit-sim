# CircuitSim

A desktop app where students draw analog, digital and mixed-signal circuits and watch them run.
Java 25 + JavaFX 25, works offline on Windows, macOS and Linux.

## Run it

```bash
./gradlew :app:run
```

Gradle downloads a Java 25 toolchain automatically if one is not installed (any JDK 17+ can start Gradle).

Other tasks:

| Command | What it does |
|---|---|
| `./gradlew build` | Compiles everything and runs all tests |
| `./gradlew :app:jpackage` | Builds a native installer with a bundled runtime for the current OS (`app/build/jpackage`) |

## Project layout

| Module | Contents | Depends on |
|---|---|---|
| `engine` | Simulation engine, no UI: MNA analog solver (dense LU, companion models, Newton-Raphson with junction limiting, step halving), event-driven 4-state logic engine (0, 1, X, Z), A→D / D→A bridges and the mixed-signal time line | — |
| `core` | Circuit model (immutable parts and wires), part catalogue (`Parts`), connectivity and pre-run checks (`CircuitCompiler`), `.csim` JSON files, undo history, editing operations, trace recorder, the 15 example circuits | engine, Jackson |
| `app` | JavaFX window: palette, schematic canvas, properties, oscilloscope, logic analyzer, problems, background simulation thread, autosave | core |

### Adding a part

1. If it needs new behaviour, subclass `AnalogElement` or `DigitalElement` in `engine` (the solver does not change).
2. Register a `PartDef` in `core/.../parts/Parts.java`: pins, properties with validation, and how to build engine elements.
3. Draw its symbol in `app/.../Symbols.java`.

## What is implemented

All P0 (MVP) requirements and most P1 items from the PRD:

- **Editor**: searchable palette (click or drag to place, snaps to grid), right-angle wires (drag from a pin, or `W` and click), visible junction dots, unconnected pins marked, moving/rotating keeps connections, value entry with `4.7k`, `10u`, `2M` and clear errors, undo/redo (200 steps), multi-select, copy/paste, rotate, zoom, pan, PNG export.
- **Analog**: R, C, L, DC/AC/square voltage sources, DC current source, switch, ground, diode, LED, ideal op-amp (saturating at its rails); DC operating point and transient analysis (trapezoidal or backward Euler).
- **Digital**: AND, OR, NAND, NOR, XOR, XNOR, NOT, buffer, tri-state buffer, logic switch, clock, lamp, D and JK flip-flops, 4-bit counter, 7-segment (hex) display; floating inputs give X; zero-delay loops are detected.
- **Mixed**: A→D bridge with hysteresis thresholds, D→A bridge with output resistance and rise time; the analog solver steps onto digital events.
- **Viewing**: live values on probes, hover any wire for its voltage, node voltage labels, readings panel per part, 4-channel oscilloscope and 8-channel logic analyzer (zoom, pan, cursor), CSV export.
- **Safety**: checks before running (missing ground, floating nodes, shorted or parallel sources, analog wired to logic, invalid values) with the part highlighted; non-convergence stops safely with a suggested fix; atomic saves; autosave every 30 s with crash recovery.
- **Learning**: 15 example circuits on the start screen; quick guide under Help.

Not done yet: English/Vietnamese resource bundles (P2), TestFX UI tests, subcircuits and other "Later" items.

## Shortcuts

| Key | Action |
|---|---|
| Space (tap) | Run / pause |
| Space (hold) + drag | Pan the schematic (right- or middle-drag also pans) |
| R | Rotate selection (or the part being placed) |
| W | Wire tool |
| Delete | Delete selection |
| Arrow keys | Nudge selection |
| Ctrl+Z / Ctrl+Y | Undo / redo |
| Ctrl+C / Ctrl+V | Copy / paste |
| Ctrl+T, Ctrl+R, Ctrl+D | Step, reset, DC operating point |
| Esc | Cancel the current action |

## File format

`.csim` files are JSON: `format`, `version`, `settings` (time step, stop time, speed, integration), `components` (id, type, x, y, rotation in degrees, properties as typed text) and `wires` (lists of grid points). Probes are components. Older versions are migrated on open; newer ones are refused with a message. Files never contain code.
