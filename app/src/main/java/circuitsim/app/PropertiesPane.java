package circuitsim.app;

import circuitsim.core.model.Component;
import circuitsim.core.model.SimulationSettings;
import circuitsim.core.netlist.CompiledCircuit;
import circuitsim.core.netlist.Snapshot;
import circuitsim.core.parts.PartDef;
import circuitsim.core.parts.Parts;
import circuitsim.core.parts.PinDef;
import circuitsim.core.parts.PropertyDef;
import circuitsim.core.parts.Values;
import circuitsim.engine.digital.Logic;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Shows and edits the selected part's properties, its live readings, or the simulation settings. */
final class PropertiesPane extends VBox {
    private final Document doc;
    private final SimulationController sim;
    private final List<Runnable> readingUpdaters = new ArrayList<>();
    private final List<Runnable> valueRefreshers = new ArrayList<>();
    private final List<Runnable> pendingCommits = new ArrayList<>();

    PropertiesPane(Document doc, SimulationController sim) {
        this.doc = doc;
        this.sim = sim;
        setSpacing(8);
        setPadding(new Insets(8));
        setPrefWidth(250);
        rebuild();
    }

    void rebuild() {
        getChildren().clear();
        readingUpdaters.clear();
        valueRefreshers.clear();
        pendingCommits.clear();
        Component c = doc.singleSelectedPart();
        if (c != null) {
            showComponent(c);
        } else if (doc.hasSelection()) {
            Label t = title("Selection");
            int n = doc.selectedParts().size(), w = doc.selectedWires().size();
            getChildren().addAll(t, new Label(n + " part(s) and " + w + " wire(s) selected."),
                    muted("Delete removes them; R rotates parts; arrow keys or dragging move them; Ctrl+C copies."));
        } else {
            showSettings();
        }
    }

    private static Label title(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("pane-title");
        l.setWrapText(true);
        return l;
    }

    private static Label muted(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("muted");
        l.setWrapText(true);
        return l;
    }

    private static Label error() {
        Label l = new Label();
        l.getStyleClass().add("error-text");
        l.setWrapText(true);
        l.setManaged(false);
        l.setVisible(false);
        return l;
    }

    private static void showError(Label l, Node field, String message) {
        boolean show = message != null;
        l.setText(message);
        l.setManaged(show);
        l.setVisible(show);
        if (show) {
            if (!field.getStyleClass().contains("invalid")) field.getStyleClass().add("invalid");
        } else {
            field.getStyleClass().remove("invalid");
        }
    }

    private void showComponent(Component c) {
        PartDef def = Parts.get(c.type());
        getChildren().add(title(c.id() + " — " + def.name()));
        GridPane grid = new GridPane();
        grid.setHgap(6);
        grid.setVgap(4);
        int row = 0;
        for (PropertyDef p : def.properties()) {
            String value = c.properties().getOrDefault(p.key(), p.defaultValue());
            Label label = new Label(p.label());
            Label err = error();
            Node editor;
            switch (p.kind()) {
                case BOOLEAN -> {
                    CheckBox box = new CheckBox();
                    box.setSelected(Boolean.parseBoolean(value));
                    box.setOnAction(e -> commit(c, p.key(), Boolean.toString(box.isSelected())));
                    valueRefreshers.add(() -> {
                        String cur = doc.circuit().find(c.id())
                                .map(x -> x.properties().getOrDefault(p.key(), p.defaultValue()))
                                .orElse(value);
                        box.setSelected(Boolean.parseBoolean(cur));
                    });
                    editor = box;
                }
                case CHOICE -> {
                    ComboBox<String> combo = new ComboBox<>();
                    combo.getItems().setAll(p.choices());
                    combo.setValue(value);
                    combo.setOnAction(e -> commit(c, p.key(), combo.getValue()));
                    valueRefreshers.add(() -> {
                        String cur = doc.circuit().find(c.id())
                                .map(x -> x.properties().getOrDefault(p.key(), p.defaultValue()))
                                .orElse(value);
                        combo.setValue(cur);
                    });
                    editor = combo;
                }
                default -> {
                    TextField field = new TextField(value);
                    field.setPrefColumnCount(8);
                    field.setPromptText(p.defaultValue());
                    Runnable apply = () -> {
                        String text = field.getText().strip();
                        String currentVal = doc.circuit().find(c.id())
                                .map(x -> x.properties().getOrDefault(p.key(), p.defaultValue()))
                                .orElse(value);
                        if (text.equals(currentVal)) {
                            showError(err, field, null);
                            return;
                        }
                        String problem = p.validate(text);
                        showError(err, field, problem);
                        if (problem == null) commit(c, p.key(), text);
                    };
                    field.setOnAction(e -> apply.run());
                    field.focusedProperty().addListener((o, was, now) -> {
                        if (!now) apply.run();
                    });
                    pendingCommits.add(() -> { if (field.isFocused()) apply.run(); });
                    valueRefreshers.add(() -> {
                        if (!field.isFocused()) {
                            String cur = doc.circuit().find(c.id())
                                    .map(x -> x.properties().getOrDefault(p.key(), p.defaultValue()))
                                    .orElse(value);
                            field.setText(cur);
                            showError(err, field, null);
                        }
                    });
                    editor = field;
                }
            }
            label.setLabelFor(editor);
            grid.add(label, 0, row);
            grid.add(editor, 1, row);
            grid.add(new Label(p.unit()), 2, row);
            row++;
            grid.add(err, 0, row++, 3, 1);
        }
        if (def.properties().isEmpty()) getChildren().add(muted("This part has no settings."));
        else getChildren().add(grid);
        if (c.type().equals("switch") || c.type().equals("logic-switch")) {
            getChildren().add(muted("Click the part on the schematic to switch it, also while the simulation runs."));
        }

        getChildren().add(new Separator());
        getChildren().add(title("Readings"));
        GridPane readings = new GridPane();
        readings.setHgap(8);
        readings.setVgap(3);
        int r = 0;
        for (int i = 0; i < def.pins().size(); i++) {
            int pin = i;
            PinDef pd = def.pins().get(i);
            Label value = new Label("—");
            readings.add(new Label("Pin " + pd.name()), 0, r);
            readings.add(value, 1, r++);
            readingUpdaters.add(() -> value.setText(read(s -> {
                CompiledCircuit cc = sim.compiled();
                int net = cc.connectivity().netOf(c.id(), pin);
                Logic l = s.logic(net);
                if (l != null) return "logic " + l.symbol() + " (" + cc.netName(net) + ")";
                return Values.format(s.voltage(net), "V") + " (" + cc.netName(net) + ")";
            })));
        }
        boolean hasCurrent = !def.isDigital() && !def.isGround() && !c.type().equals(Parts.VOLTAGE_PROBE);
        if (hasCurrent) {
            Label current = new Label("—");
            readings.add(new Label("Current"), 0, r);
            readings.add(current, 1, r);
            readingUpdaters.add(() -> current.setText(read(s -> Values.format(s.current(c.id()), "A"))));
        }
        String hint = hasCurrent
                ? "Values appear while the simulation runs. Current flows into the first pin."
                : "Values appear while the simulation runs.";
        getChildren().addAll(readings, muted(hint));
        refreshReadings();
    }

    void refreshValues() {
        for (Runnable r : valueRefreshers) r.run();
    }

    void commitFocused() {
        for (Runnable r : List.copyOf(pendingCommits)) r.run();
    }

    private String read(Function<Snapshot, String> f) {
        Snapshot s = sim.latest();
        if (s == null || !sim.matches(doc.revision())) return "—";
        try {
            return f.apply(s);
        } catch (RuntimeException e) {
            return "—";
        }
    }

    private void commit(Component c, String key, String value) {
        Component current = doc.circuit().find(c.id()).orElse(null);
        if (current == null || value.equals(current.property(key))) return;
        doc.updateComponent(current.withProperty(key, value));
    }

    void refreshReadings() {
        for (Runnable r : readingUpdaters) r.run();
    }

    private void showSettings() {
        SimulationSettings s = doc.circuit().settings();
        getChildren().add(title("Simulation settings"));
        GridPane grid = new GridPane();
        grid.setHgap(6);
        grid.setVgap(4);
        TextField step = new TextField(formatSetting(s.timeStep()));
        TextField stop = new TextField(s.stopTime() == 0 ? "0" : formatSetting(s.stopTime()));
        TextField speed = new TextField(formatSetting(s.speed()));
        ComboBox<String> method = new ComboBox<>();
        method.getItems().setAll("Trapezoidal", "Backward Euler");
        method.setValue(s.trapezoidal() ? "Trapezoidal" : "Backward Euler");
        Label err = error();
        Runnable apply = () -> {
            step.getStyleClass().remove("invalid");
            stop.getStyleClass().remove("invalid");
            speed.getStyleClass().remove("invalid");
            TextField offending = step;
            try {
                double dt = Values.parse(step.getText());
                if (!Double.isFinite(dt) || !(dt > 0)) throw new IllegalArgumentException("The time step must be greater than 0.");
                offending = stop;
                double st = Values.parse(stop.getText());
                if (!Double.isFinite(st) || !(st >= 0)) throw new IllegalArgumentException("The stop time must not be negative.");
                offending = speed;
                double sp = Values.parse(speed.getText());
                if (!Double.isFinite(sp) || !(sp > 0)) throw new IllegalArgumentException("The speed must be greater than 0.");
                SimulationSettings next = new SimulationSettings(dt, st, sp, "Trapezoidal".equals(method.getValue()));
                showError(err, offending, null);
                if (!next.equals(doc.circuit().settings())) doc.updateSettings(next);
            } catch (IllegalArgumentException e) {
                showError(err, offending, e.getMessage());
            }
        };
        for (TextField f : List.of(step, stop, speed)) {
            f.setPrefColumnCount(7);
            f.setOnAction(e -> apply.run());
            f.focusedProperty().addListener((o, was, now) -> {
                if (!now) apply.run();
            });
            pendingCommits.add(() -> { if (f.isFocused()) apply.run(); });
        }
        method.setOnAction(e -> apply.run());
        grid.addRow(0, new Label("Time step"), step);
        grid.addRow(1, new Label("Stop time"), stop);
        grid.addRow(2, new Label("Speed"), speed);
        grid.addRow(3, new Label("Integration"), method);
        getChildren().addAll(grid, err,
                muted("Stop time 0 runs until you pause. Speed is simulated time per real second, "
                        + "e.g. 10m shows 10 ms of circuit time each second."),
                new Separator(),
                muted("Select a part to edit its values. Values accept suffixes: 4.7k, 10u, 2M."));
    }

    private static String formatSetting(double v) {
        if (v == 0) return "0";
        String compact = Values.format(v, "s").replace(" ", "");
        try {
            if (Math.abs(Values.parse(compact) - v) <= Math.ulp(v) * 4) return compact;
        } catch (IllegalArgumentException ignored) {
            // fall through to exact decimal representation
        }
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString() + "s";
    }
}
