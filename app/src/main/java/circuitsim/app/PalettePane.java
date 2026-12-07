package circuitsim.app;

import circuitsim.core.parts.PartDef;
import circuitsim.core.parts.Parts;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Parts grouped into collapsible folders by category, with search. Click a part to place it, or drag it
 * onto the schematic. While searching, every folder with a match is opened; clearing the search restores
 * the folders the user had open.
 */
final class PalettePane extends VBox {
    /** A folder row: category name and how many parts it shows. */
    private record Folder(String category, int count) {}

    private final TreeItem<Object> root = new TreeItem<>();
    private final TreeView<Object> tree = new TreeView<>(root);
    private final TextField search = new TextField();
    private final Map<String, Boolean> expanded = new HashMap<>();
    private final Consumer<String> onPick;
    private boolean searching;

    PalettePane(Consumer<String> onPick) {
        this.onPick = onPick;
        setSpacing(6);
        setPadding(new Insets(8));
        setPrefWidth(210);
        Label title = new Label("Parts");
        title.getStyleClass().add("pane-title");
        search.setPromptText("Search parts (e.g. resistor)");
        search.textProperty().addListener((o, a, b) -> filter(b));
        search.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                PartDef first = firstPart();
                if (first != null) onPick.accept(first.id());
            }
            if (e.getCode() == KeyCode.DOWN) {
                tree.requestFocus();
                tree.getSelectionModel().select(firstPartItem());
            }
            if (e.getCode() == KeyCode.ESCAPE) search.clear();
        });

        tree.setShowRoot(false);
        tree.setCellFactory(v -> new PartCell());
        tree.setOnKeyPressed(e -> {
            TreeItem<Object> item = tree.getSelectionModel().getSelectedItem();
            if (e.getCode() != KeyCode.ENTER || item == null) return;
            if (item.getValue() instanceof PartDef d) onPick.accept(d.id());
            else item.setExpanded(!item.isExpanded());
            e.consume();
        });
        VBox.setVgrow(tree, Priority.ALWAYS);
        getChildren().addAll(title, search, tree);
        filter("");
    }

    private void filter(String query) {
        searching = !query.isBlank();
        Map<String, List<PartDef>> groups = new LinkedHashMap<>();
        for (PartDef d : Parts.search(query)) groups.computeIfAbsent(d.category(), k -> new java.util.ArrayList<>()).add(d);
        root.getChildren().clear();
        for (Map.Entry<String, List<PartDef>> g : groups.entrySet()) {
            String category = g.getKey();
            TreeItem<Object> folder = new TreeItem<>(new Folder(category, g.getValue().size()));
            for (PartDef d : g.getValue()) folder.getChildren().add(new TreeItem<>(d));
            folder.setExpanded(searching || expanded.getOrDefault(category, true));
            folder.expandedProperty().addListener((o, was, now) -> {
                if (!searching) expanded.put(category, now);
            });
            root.getChildren().add(folder);
        }
    }

    private TreeItem<Object> firstPartItem() {
        for (TreeItem<Object> folder : root.getChildren()) {
            if (!folder.getChildren().isEmpty()) return folder.getChildren().getFirst();
        }
        return null;
    }

    private PartDef firstPart() {
        TreeItem<Object> item = firstPartItem();
        return item == null ? null : (PartDef) item.getValue();
    }

    void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }

    private static boolean isInside(Node node, Node container) {
        for (Node n = node; n != null; n = n.getParent()) if (n == container) return true;
        return false;
    }

    private final class PartCell extends TreeCell<Object> {
        PartCell() {
            setOnMouseClicked(e -> {
                if (isEmpty() || e.getButton() != MouseButton.PRIMARY || !e.isStillSincePress()) return;
                if (getItem() instanceof PartDef d) {
                    onPick.accept(d.id());
                } else if (getTreeItem() != null && !isInside(e.getPickResult().getIntersectedNode(), getDisclosureNode())) {
                    // A click anywhere on a folder row opens or closes it (the arrow already does so itself).
                    getTreeItem().setExpanded(!getTreeItem().isExpanded());
                }
            });
            setOnDragDetected(e -> {
                if (!(getItem() instanceof PartDef d)) return;
                Dragboard db = startDragAndDrop(TransferMode.COPY);
                ClipboardContent content = new ClipboardContent();
                content.putString(SchematicCanvas.DRAG_PREFIX + d.id());
                db.setContent(content);
                e.consume();
            });
        }

        @Override
        protected void updateItem(Object item, boolean empty) {
            super.updateItem(item, empty);
            setGraphic(null);
            setTooltip(null);
            getStyleClass().remove("palette-folder");
            if (empty || item == null) {
                setText(null);
            } else if (item instanceof Folder f) {
                setText(f.category() + " (" + f.count() + ")");
                getStyleClass().add("palette-folder");
            } else {
                PartDef d = (PartDef) item;
                setText(d.name());
                setTooltip(new Tooltip(d.name() + " — click, then click on the schematic; or drag it there."));
            }
        }
    }
}
