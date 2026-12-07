package circuitsim.app;

import circuitsim.core.edit.Edits;
import circuitsim.core.examples.Examples;
import circuitsim.core.io.CircuitFile;
import circuitsim.core.model.Circuit;
import circuitsim.core.model.Component;
import circuitsim.core.model.Wire;
import circuitsim.core.netlist.CircuitCompiler;
import circuitsim.core.netlist.Problem;
import circuitsim.core.netlist.Snapshot;
import circuitsim.core.parts.Values;
import circuitsim.core.sim.TraceRecorder;
import javafx.animation.AnimationTimer;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeView;
import javafx.scene.control.Separator;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import javax.imageio.ImageIO;
import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** The main window: menu and toolbar on top, parts left, schematic centre, properties right, results below. */
public final class CircuitSimApp extends Application {
    private static final Path AUTOSAVE = Path.of(System.getProperty("user.home"), ".circuitsim", "autosave" + CircuitFile.EXTENSION);

    private final Document doc = new Document();
    private SimulationController sim;
    private Stage stage;
    private SchematicCanvas canvas;
    private PropertiesPane properties;
    private PalettePane palette;
    private TracePane scope;
    private TracePane analyzer;
    private final ListView<Problem> problems = new ListView<>();
    private TabPane bottomTabs;
    private Tab problemsTab;
    private final Label status = new Label();
    private final Label stateLabel = new Label("Stopped");
    private final Label timeLabel = new Label("t = 0 s");
    private final Button runButton = new Button("▶ Run");
    private ToggleButton wireButton;
    private Edits.Clip clipboard;
    private Snapshot shownSnapshot;
    private long shownTraceVersion = -1;
    private long lastTraceUpdate;
    private boolean autosaveDirty;
    private boolean spaceDown;
    private AnimationTimer uiTimer;
    private Timeline autosaveTimer;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        sim = new SimulationController(this::simulationStateChanged);
        canvas = new SchematicCanvas(doc, sim);
        properties = new PropertiesPane(doc, sim);
        scope = new TracePane(false, 4, "Add a Voltage probe or Current probe and press Run to see signals here.");
        analyzer = new TracePane(true, 8, "Add a Logic probe or Lamp and press Run to see logic signals here.");
        palette = new PalettePane(canvas::beginPlace);

        problems.setCellFactory(v -> new ProblemCell());
        Runnable selectProblem = () -> {
            Problem p = problems.getSelectionModel().getSelectedItem();
            if (p != null && !p.componentIds().isEmpty()) {
                Set<String> ids = new LinkedHashSet<>();
                for (String id : p.componentIds()) if (doc.circuit().find(id).isPresent()) ids.add(id);
                doc.select(ids, Set.of());
            }
        };
        problems.getSelectionModel().selectedItemProperty().addListener((o, a, p) -> selectProblem.run());
        problems.setOnMouseClicked(e -> {
            selectProblem.run();
            canvas.requestFocus();
        });
        problems.setPlaceholder(new Label("No problems found."));

        scope.setMinHeight(0);
        analyzer.setMinHeight(0);
        bottomTabs = new TabPane(new Tab("Oscilloscope", scope), new Tab("Logic analyzer", analyzer),
                problemsTab = new Tab("Problems", problems));
        bottomTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        bottomTabs.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            shownTraceVersion = -1;
            refreshTraces(true);
        });

        ScrollPane propsScroll = new ScrollPane(properties);
        propsScroll.setFitToWidth(true);
        SplitPane centre = new SplitPane(canvas, bottomTabs);
        centre.setOrientation(Orientation.VERTICAL);
        centre.setDividerPositions(0.68);
        SplitPane main = new SplitPane(palette, centre, propsScroll);
        main.setDividerPositions(0.16, 0.8);
        SplitPane.setResizableWithParent(palette, false);
        SplitPane.setResizableWithParent(propsScroll, false);

        status.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(status, Priority.ALWAYS);
        HBox statusBar = new HBox(status);
        statusBar.getStyleClass().add("status-bar");

        BorderPane root = new BorderPane(main);
        root.setTop(new VBox(menuBar(), toolBar()));
        root.setBottom(statusBar);

        Scene scene = new Scene(root, 1280, 800);
        scene.getStylesheets().add(getClass().getResource("app.css").toExternalForm());
        // Space: hold and drag to pan the schematic; a tap without panning runs or pauses.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            Node focus = scene.getFocusOwner();
            if (e.getCode() == KeyCode.SPACE
                    && !e.isShortcutDown() && !e.isControlDown() && !e.isAltDown() && !e.isMetaDown()
                    && !(focus instanceof TextInputControl)
                    && !(focus instanceof ButtonBase)
                    && !(focus instanceof ComboBoxBase<?>)
                    && !(focus instanceof ListView<?>)
                    && !(focus instanceof TreeView<?>)) {
                if (!spaceDown) {
                    spaceDown = true;
                    canvas.setSpaceHeld(true);
                }
                e.consume();
            }
        });
        scene.addEventFilter(KeyEvent.KEY_RELEASED, e -> {
            if (e.getCode() == KeyCode.SPACE && spaceDown) {
                spaceDown = false;
                if (!canvas.setSpaceHeld(false)) toggleRun();
                e.consume();
            }
        });
        stage.focusedProperty().addListener((o, was, focused) -> {
            if (!focused && spaceDown) {
                // The key-up may never arrive once the window loses focus.
                spaceDown = false;
                canvas.setSpaceHeld(false);
            }
        });
        canvas.setStatusSink(status::setText);
        canvas.setToolListener(() -> wireButton.setSelected(canvas.tool() == SchematicCanvas.Tool.WIRE));
        doc.addListener(this::documentChanged);

        stage.setScene(scene);
        stage.setOnCloseRequest(e -> {
            if (!confirmDiscard()) e.consume();
            else shutdown();
        });
        stage.show();
        updateTitle();
        startTimers();
        Platform.runLater(() -> {
            if (!offerRecovery()) showStartScreen();
            canvas.fit();
            canvas.requestFocus();
        });
    }

    // ------------------------------------------------------------ menus and toolbar

    private static MenuItem item(String text, String accelerator, Runnable action) {
        MenuItem m = new MenuItem(text);
        if (accelerator != null) m.setAccelerator(KeyCombination.keyCombination(accelerator));
        m.setOnAction(e -> action.run());
        return m;
    }

    private MenuBar menuBar() {
        Menu examples = new Menu("Examples");
        for (Examples.Example ex : Examples.all()) examples.getItems().add(item(ex.title(), null, () -> openExample(ex)));
        Menu file = new Menu("File", null,
                item("New", "Shortcut+N", this::newCircuit),
                item("Open…", "Shortcut+O", this::open),
                examples,
                new SeparatorMenuItem(),
                item("Save", "Shortcut+S", this::save),
                item("Save As…", "Shortcut+Shift+S", this::saveAs),
                new SeparatorMenuItem(),
                item("Export Schematic as PNG…", null, this::exportPng),
                item("Export Traces as CSV…", null, this::exportCsv),
                new SeparatorMenuItem(),
                item("Exit", null, () -> {
                    if (confirmDiscard()) {
                        shutdown();
                        Platform.exit();
                    }
                }));
        Menu edit = new Menu("Edit", null,
                item("Undo", "Shortcut+Z", doc::undo),
                item("Redo", "Shortcut+Y", doc::redo),
                new SeparatorMenuItem(),
                item("Cut", "Shortcut+X", () -> {
                    copy();
                    canvas.deleteSelection();
                }),
                item("Copy", "Shortcut+C", this::copy),
                item("Paste", "Shortcut+V", this::paste),
                item("Delete", null, canvas::deleteSelection),
                item("Select All", "Shortcut+A", () -> doc.select(
                        new LinkedHashSet<>(doc.circuit().components().stream().map(Component::id).toList()),
                        Set.copyOf(doc.circuit().wires()))),
                new SeparatorMenuItem(),
                item("Rotate (R)", null, canvas::rotateSelection),
                item("Draw Wire (W)", null, canvas::beginWireTool),
                item("Find Part…", "Shortcut+F", () -> paletteFocus()));
        CheckMenuItem voltages = new CheckMenuItem("Show Node Voltages");
        voltages.setSelected(true);
        voltages.setOnAction(e -> canvas.setShowVoltages(voltages.isSelected()));
        Menu view = new Menu("View", null,
                item("Zoom In", "Shortcut+EQUALS", () -> canvas.zoomBy(1.25)),
                item("Zoom Out", "Shortcut+MINUS", () -> canvas.zoomBy(1 / 1.25)),
                item("Fit Circuit", "Shortcut+0", canvas::fit),
                voltages);
        Menu simulate = new Menu("Simulate", null,
                item("Run / Pause (Space)", null, this::toggleRun),
                item("Step", "Shortcut+T", this::stepSimulation),
                item("Reset", "Shortcut+R", this::resetSimulation),
                item("DC Operating Point", "Shortcut+D", () -> {
                    resetTraces();
                    sim.operatingPoint(doc.circuit(), doc.revision());
                }),
                new SeparatorMenuItem(),
                item("Check Circuit", null, () -> {
                    showProblems(CircuitCompiler.check(doc.circuit()));
                    bottomTabs.getSelectionModel().select(problemsTab);
                }));
        Menu help = new Menu("Help", null,
                item("Quick Guide", "F1", this::showHelp),
                item("Examples…", null, this::showStartScreen),
                item("About CircuitSim", null, () -> info("About CircuitSim",
                        "CircuitSim 0.1 — a circuit simulator for students.\nAnalog, digital and mixed circuits; works offline.")));
        return new MenuBar(file, edit, view, simulate, help);
    }

    private void paletteFocus() { palette.focusSearch(); }

    private ToolBar toolBar() {
        runButton.setOnAction(e -> toggleRun());
        runButton.setTooltip(new Tooltip("Run or pause the simulation (Space)"));
        runButton.setMinWidth(80);
        Button step = new Button("⏭ Step");
        step.setTooltip(new Tooltip("Advance one time step (Ctrl+T)"));
        step.setOnAction(e -> stepSimulation());
        Button reset = new Button("⟲ Reset");
        reset.setTooltip(new Tooltip("Stop and return to the initial state (Ctrl+R)"));
        reset.setOnAction(e -> resetSimulation());
        Button dc = new Button("DC point");
        dc.setTooltip(new Tooltip("Solve the DC operating point: node voltages and branch currents (Ctrl+D)"));
        dc.setOnAction(e -> {
            resetTraces();
            sim.operatingPoint(doc.circuit(), doc.revision());
        });
        wireButton = new ToggleButton("Wire");
        wireButton.setTooltip(new Tooltip("Draw wires (W). Tip: you can also drag from any pin."));
        wireButton.setOnAction(e -> {
            if (wireButton.isSelected()) canvas.beginWireTool();
            else canvas.selectTool();
        });
        Button rotate = new Button("Rotate");
        rotate.setTooltip(new Tooltip("Rotate the selection (R)"));
        rotate.setOnAction(e -> canvas.rotateSelection());
        Button delete = new Button("Delete");
        delete.setOnAction(e -> canvas.deleteSelection());
        Button undo = new Button("Undo");
        undo.setOnAction(e -> doc.undo());
        Button redo = new Button("Redo");
        redo.setOnAction(e -> doc.redo());
        Button zoomOut = new Button("−");
        zoomOut.setTooltip(new Tooltip("Zoom out"));
        zoomOut.setOnAction(e -> canvas.zoomBy(1 / 1.25));
        Button zoomIn = new Button("+");
        zoomIn.setTooltip(new Tooltip("Zoom in"));
        zoomIn.setOnAction(e -> canvas.zoomBy(1.25));
        Button fit = new Button("Fit");
        fit.setOnAction(e -> canvas.fit());
        stateLabel.getStyleClass().add("state-label");
        timeLabel.getStyleClass().add("time-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return new ToolBar(runButton, step, reset, dc, new Separator(), wireButton, rotate, delete, undo, redo,
                new Separator(), zoomOut, zoomIn, fit, spacer, stateLabel, timeLabel);
    }

    // ------------------------------------------------------------ simulation

    private void toggleRun() {
        if (sim.state() == SimulationController.State.RUNNING) {
            sim.pause();
        } else {
            if (!sim.isActive()) resetTraces();
            sim.run(doc.circuit(), doc.revision());
        }
    }

    private void stepSimulation() {
        if (!sim.isActive()) resetTraces();
        sim.step(doc.circuit(), doc.revision());
    }

    private void resetSimulation() {
        sim.reset("Stopped — values back to their initial state");
        resetTraces();
        showProblems(CircuitCompiler.check(doc.circuit()));
    }

    private void resetTraces() {
        scope.clear();
        analyzer.clear();
        shownSnapshot = null;
        shownTraceVersion = -1;
    }

    private void simulationStateChanged(SimulationController.State state, String message, List<Problem> list) {
        Runnable update = () -> {
            stateLabel.setText(switch (state) {
                case RUNNING -> "● Running";
                case PAUSED -> "❚❚ Paused";
                case FAILED -> "✖ Stopped by an error";
                case STOPPED -> "■ Stopped";
            });
            runButton.setText(state == SimulationController.State.RUNNING ? "❚❚ Pause" : "▶ Run");
            status.setText(message);
            boolean errors = list.stream().anyMatch(Problem::isError);
            if (state == SimulationController.State.FAILED || errors) {
                showProblems(list);
                bottomTabs.getSelectionModel().select(problemsTab);
            } else if (state == SimulationController.State.RUNNING || state == SimulationController.State.PAUSED) {
                showProblems(list);
            }
            if (state == SimulationController.State.STOPPED || state == SimulationController.State.FAILED) {
                timeLabel.setText(state == SimulationController.State.FAILED ? timeLabel.getText() : "t = 0 s");
                canvas.redraw();
                properties.refreshReadings();
            }
        };
        if (Platform.isFxApplicationThread()) update.run();
        else Platform.runLater(update);
    }

    private void startTimers() {
        uiTimer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                Snapshot s = sim.latest();
                if (s != shownSnapshot) {
                    shownSnapshot = s;
                    canvas.redraw();
                    properties.refreshReadings();
                    if (s != null) timeLabel.setText("t = " + Values.format(s.time(), "s"));
                }
                if (now - lastTraceUpdate > 80_000_000L) {
                    lastTraceUpdate = now;
                    refreshTraces(false);
                }
            }
        };
        uiTimer.start();
        // Autosave every 30 seconds, so at most 60 seconds of work can be lost.
        autosaveTimer = new Timeline(new KeyFrame(Duration.seconds(30), e -> autosave()));
        autosaveTimer.setCycleCount(Timeline.INDEFINITE);
        autosaveTimer.play();
    }

    private void refreshTraces(boolean force) {
        TraceRecorder rec = sim.traces();
        if (rec == null) return;
        long ver = rec.version();
        if (!force && ver == shownTraceVersion) return;
        Tab selected = bottomTabs.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getContent() == scope) {
            scope.setData(rec.copy());
            shownTraceVersion = ver;
        } else if (selected != null && selected.getContent() == analyzer) {
            analyzer.setData(rec.copy());
            shownTraceVersion = ver;
        }
    }

    // ------------------------------------------------------------ document events

    private void documentChanged(Document.Change change, String componentId) {
        switch (change) {
            case STRUCTURE -> {
                if (sim.state() != SimulationController.State.STOPPED) {
                    sim.reset("Circuit changed — simulation reset. Press Run to start again.");
                    resetTraces();
                }
                showProblems(CircuitCompiler.check(doc.circuit()));
                properties.rebuild();
                autosaveDirty = true;
            }
            case PROPERTY -> {
                Component c = doc.circuit().find(componentId).orElse(null);
                if (sim.state() == SimulationController.State.FAILED) {
                    sim.reset("Circuit changed — press Run to start again.");
                    resetTraces();
                } else if (c != null && sim.isActive() && !sim.update(c)) {
                    sim.reset(componentId + " changed — this value needs a restart. Press Run.");
                    resetTraces();
                }
                properties.refreshValues();
                showProblems(CircuitCompiler.check(doc.circuit()));
                autosaveDirty = true;
            }
            case SETTINGS -> {
                if (sim.state() != SimulationController.State.STOPPED) {
                    sim.reset("Settings changed — press Run to start again.");
                    resetTraces();
                }
                showProblems(CircuitCompiler.check(doc.circuit()));
                autosaveDirty = true;
            }
            case SELECTION -> properties.rebuild();
            case SAVED -> { }
        }
        canvas.redraw();
        updateTitle();
    }

    private void showProblems(List<Problem> list) {
        problems.getSelectionModel().clearSelection();
        problems.getItems().setAll(list);
        long errors = list.stream().filter(Problem::isError).count();
        problemsTab.setText(list.isEmpty() ? "Problems" : "Problems (" + list.size() + ")");
        Set<String> ids = new LinkedHashSet<>();
        for (Problem p : list) ids.addAll(p.componentIds());
        canvas.setHighlighted(ids);
        if (errors > 0) problemsTab.setStyle("-fx-font-weight: bold;");
        else problemsTab.setStyle("");
    }

    private static final class ProblemCell extends ListCell<Problem> {
        @Override
        protected void updateItem(Problem p, boolean empty) {
            super.updateItem(p, empty);
            if (empty || p == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Label kind = new Label(p.isError() ? "✖ Error" : "⚠ Warning");
            kind.getStyleClass().add(p.isError() ? "problem-error" : "problem-warning");
            kind.setMinWidth(80);
            Label message = new Label(p.message());
            message.setWrapText(true);
            Label hint = new Label(p.hint());
            hint.getStyleClass().add("muted");
            hint.setWrapText(true);
            VBox text = new VBox(message, hint);
            HBox row = new HBox(8, kind, text);
            row.setPadding(new Insets(2));
            setGraphic(row);
            setText(null);
        }
    }

    // ------------------------------------------------------------ clipboard

    private void copy() {
        if (!doc.hasSelection()) return;
        clipboard = Edits.copy(doc.circuit(), doc.selectedParts(), doc.selectedWires());
    }

    private void paste() {
        if (clipboard == null || clipboard.isEmpty()) return;
        Edits.Clip clip = clipboard;
        Set<String> ids = new LinkedHashSet<>();
        doc.edit(c -> ids.addAll(Edits.paste(c, clip, 2, 2)));
        List<Wire> all = doc.circuit().wires();
        Set<Wire> pastedWires = Set.copyOf(all.subList(all.size() - clip.wires().size(), all.size()));
        doc.select(ids, pastedWires);
        // Paste again lands further away.
        clipboard = new Edits.Clip(
                clip.components().stream().map(c -> c.withPosition(c.x() + 2, c.y() + 2)).toList(),
                clip.wires().stream().map(w -> w.translate(2, 2)).toList());
    }

    // ------------------------------------------------------------ files

    private void updateTitle() {
        String name = doc.file() == null ? "Untitled" : doc.file().getFileName().toString();
        stage.setTitle((doc.isDirty() ? "• " : "") + name + " — CircuitSim");
    }

    private FileChooser chooser(String title) {
        FileChooser fc = new FileChooser();
        fc.setTitle(title);
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CircuitSim circuits (*.csim)", "*.csim"));
        Path parent = doc.file() == null ? null : doc.file().getParent();
        if (parent != null && Files.isDirectory(parent)) fc.setInitialDirectory(parent.toFile());
        return fc;
    }

    private void load(Circuit c, Path file, boolean dirty) {
        sim.reset(null);
        resetTraces();
        canvas.selectTool();
        doc.load(c, file, dirty);
        if (!dirty) {
            autosaveDirty = false;
            deleteAutosave();
        }
        canvas.fit();
    }

    private void newCircuit() {
        if (confirmDiscard()) load(new Circuit(), null, false);
    }

    private void openExample(Examples.Example ex) {
        if (confirmDiscard()) {
            load(ex.circuit().copy(), null, false);
            status.setText(ex.title() + ": " + ex.description());
        }
    }

    private void open() {
        if (!confirmDiscard()) return;
        File f = chooser("Open circuit").showOpenDialog(stage);
        if (f == null) return;
        try {
            load(CircuitFile.load(f.toPath()), f.toPath(), false);
        } catch (CircuitFile.FormatException e) {
            error("Cannot open " + f.getName(), e.getMessage());
        } catch (IOException e) {
            error("Cannot open " + f.getName(), "The file could not be read: " + e.getMessage());
        }
    }

    private boolean save() {
        properties.commitFocused();
        if (doc.file() == null) return saveAs();
        return writeTo(doc.file());
    }

    private boolean saveAs() {
        properties.commitFocused();
        Path p = chooseSavePath("Save circuit", "CircuitSim circuits (*.csim)", "*.csim",
                doc.file() == null ? "circuit.csim" : doc.file().getFileName().toString(), CircuitFile.EXTENSION, true);
        return p != null && writeTo(p);
    }

    private Path chooseSavePath(String title, String desc, String pattern, String defaultName, String ext, boolean useDocDir) {
        FileChooser fc = useDocDir ? chooser(title) : new FileChooser();
        if (!useDocDir) {
            fc.setTitle(title);
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(desc, pattern));
        }
        fc.setInitialFileName(defaultName);
        File f = fc.showSaveDialog(stage);
        return f == null ? null : ensureExtension(f.toPath(), ext);
    }

    private Path ensureExtension(Path p, String ext) {
        String name = p.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(ext)) return p;
        Path withExt = p.resolveSibling(name + ext);
        if (Files.exists(withExt)) {
            Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                    withExt.getFileName() + " already exists. Do you want to replace it?",
                    ButtonType.YES, ButtonType.NO);
            a.setHeaderText("Confirm overwrite");
            a.initOwner(stage);
            if (a.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) return null;
        }
        return withExt;
    }

    private boolean writeTo(Path p) {
        try {
            CircuitFile.save(doc.circuit(), p);
            doc.markSaved(p);
            deleteAutosave();
            updateTitle();
            status.setText("Saved " + p.getFileName());
            return true;
        } catch (IOException e) {
            error("Could not save", "The circuit was not saved: " + e.getMessage() + "\nYour work is still open.");
            return false;
        }
    }

    /** Asks to save unsaved changes. Returns false if the user cancels. */
    private boolean confirmDiscard() {
        properties.commitFocused();
        if (!doc.isDirty()) return true;
        ButtonType saveButton = new ButtonType("Save", ButtonBar.ButtonData.YES);
        ButtonType discard = new ButtonType("Don't Save", ButtonBar.ButtonData.NO);
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, "Do you want to save the changes to your circuit?",
                saveButton, discard, ButtonType.CANCEL);
        a.setHeaderText("Unsaved changes");
        a.initOwner(stage);
        Optional<ButtonType> r = a.showAndWait();
        if (r.isEmpty() || r.get() == ButtonType.CANCEL) return false;
        return r.get() != saveButton || save();
    }

    private void exportPng() {
        Path p = chooseSavePath("Export schematic as PNG", "PNG image (*.png)", "*.png", "schematic.png", ".png", false);
        if (p == null) return;
        try {
            ImageIO.write(SwingFXUtils.fromFXImage(canvas.renderImage(), null), "png", p.toFile());
            status.setText("Exported " + p.getFileName());
        } catch (IOException e) {
            error("Could not export", e.getMessage());
        }
    }

    private void exportCsv() {
        TraceRecorder rec = sim.traces();
        if (rec == null || rec.channels().isEmpty() || rec.isEmpty()) {
            info("Nothing to export", "Add probes (voltage, current or logic) and run the simulation first.");
            return;
        }
        Path p = chooseSavePath("Export traces as CSV", "CSV spreadsheet (*.csv)", "*.csv", "traces.csv", ".csv", false);
        if (p == null) return;
        try (Writer w = Files.newBufferedWriter(p, StandardCharsets.UTF_8)) {
            rec.writeCsv(w);
            status.setText("Exported " + p.getFileName());
        } catch (IOException e) {
            error("Could not export", e.getMessage());
        }
    }

    // ------------------------------------------------------------ autosave and recovery

    private void autosave() {
        if (!doc.isDirty() || !autosaveDirty) return;
        try {
            CircuitFile.save(doc.circuit(), AUTOSAVE);
            autosaveDirty = false;
        } catch (IOException e) {
            status.setText("Autosave failed: " + e.getMessage());
        }
    }

    private void deleteAutosave() {
        try {
            Files.deleteIfExists(AUTOSAVE);
        } catch (IOException ignored) {
            // nothing to recover from; a stale autosave is only offered once more
        }
    }

    private boolean offerRecovery() {
        if (!Files.exists(AUTOSAVE)) return false;
        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                "CircuitSim closed without saving last time. Do you want to recover that circuit?",
                ButtonType.YES, ButtonType.NO);
        a.setHeaderText("Recover unsaved work");
        a.initOwner(stage);
        boolean yes = a.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
        if (yes) {
            try {
                load(CircuitFile.load(AUTOSAVE), null, true);
                return true;
            } catch (IOException | CircuitFile.FormatException e) {
                error("Could not recover", e.getMessage());
            }
        }
        deleteAutosave();
        return false;
    }

    @Override
    public void stop() {
        shutdown();
    }

    private void shutdown() {
        if (uiTimer != null) {
            uiTimer.stop();
            uiTimer = null;
        }
        if (autosaveTimer != null) {
            autosaveTimer.stop();
            autosaveTimer = null;
        }
        if (sim != null) sim.shutdown();
        deleteAutosave();
    }

    // ------------------------------------------------------------ dialogs

    private void showStartScreen() {
        Dialog<ButtonType> d = new Dialog<>();
        d.initOwner(stage);
        d.setTitle("Welcome to CircuitSim");
        d.setHeaderText("Start with an example, or build your own circuit.");
        ListView<Examples.Example> list = new ListView<>();
        list.getItems().setAll(Examples.all());
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Examples.Example ex, boolean empty) {
                super.updateItem(ex, empty);
                setText(empty || ex == null ? null : ex.title());
            }
        });
        Label description = new Label("Tip: drag a part from the list on the left onto the grid, drag from a pin "
                + "to draw a wire, then press Run (Space).");
        description.setWrapText(true);
        description.setPrefWidth(420);
        list.getSelectionModel().selectedItemProperty().addListener((o, a, ex) ->
                description.setText(ex == null ? "" : ex.description()));
        list.setPrefHeight(330);
        d.getDialogPane().setContent(new VBox(8, list, description));
        ButtonType openEx = new ButtonType("Open Example", ButtonBar.ButtonData.OK_DONE);
        ButtonType empty = new ButtonType("Empty Circuit", ButtonBar.ButtonData.CANCEL_CLOSE);
        d.getDialogPane().getButtonTypes().addAll(openEx, empty);
        d.getDialogPane().lookupButton(openEx).disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        list.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && list.getSelectionModel().getSelectedItem() != null) {
                d.setResult(openEx);
                d.close();
            }
        });
        Optional<ButtonType> r = d.showAndWait();
        if (r.isPresent() && r.get() == openEx && list.getSelectionModel().getSelectedItem() != null) {
            openExample(list.getSelectionModel().getSelectedItem());
        }
    }

    private void showHelp() {
        info("Quick guide", """
                Build
                • Drag a part from the Parts list onto the grid (or click it, then click the grid).
                • Drag from a pin to draw a wire; or press W and click corner points. Wires connect at their ends.
                • Select parts to edit values on the right. Values accept 4.7k, 10u, 2M, 100mA…
                • R rotates, Delete removes, arrow keys nudge, Ctrl+Z / Ctrl+Y undo and redo.
                • Every analog circuit needs a Ground part.

                Simulate
                • Tap Space to run or pause; Step advances one time step; Reset returns to the start.
                • Hold Space and drag to move around the schematic; scroll to zoom.
                • DC point solves the steady state (capacitors open, inductors shorted).
                • Click switches while running. Hover over a wire to read its voltage.
                • Voltage and current probes appear on the Oscilloscope; logic probes and lamps on the Logic analyzer.
                  Scroll to zoom, drag to pan, click to place a cursor, double-click to follow.

                Problems
                • The Problems tab explains what to fix; click a problem to select the part.""");
    }

    private void info(String title, String text) {
        Alert a = new Alert(Alert.AlertType.INFORMATION, text, ButtonType.OK);
        a.setHeaderText(title);
        a.initOwner(stage);
        a.getDialogPane().setMinWidth(560);
        a.showAndWait();
    }

    private void error(String title, String text) {
        Alert a = new Alert(Alert.AlertType.ERROR, text, ButtonType.OK);
        a.setHeaderText(title);
        a.initOwner(stage);
        a.showAndWait();
    }
}
