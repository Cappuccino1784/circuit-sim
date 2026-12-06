package circuitsim.app;

import circuitsim.core.parts.PartDef;
import circuitsim.core.parts.Parts;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/** Searchable list of parts. Click a part to place it, or drag it onto the schematic. */
final class PalettePane extends VBox {
    private final ObservableList<PartDef> items = FXCollections.observableArrayList();
    private final ListView<PartDef> list = new ListView<>(items);
    private final TextField search = new TextField();

    PalettePane(Consumer<String> onPick) {
        setSpacing(6);
        setPadding(new Insets(8));
        setPrefWidth(210);
        Label title = new Label("Parts");
        title.getStyleClass().add("pane-title");
        search.setPromptText("Search parts (e.g. resistor)");
        search.textProperty().addListener((o, a, b) -> filter(b));
        search.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER && !items.isEmpty()) onPick.accept(items.getFirst().id());
            if (e.getCode() == KeyCode.DOWN) {
                list.requestFocus();
                list.getSelectionModel().selectFirst();
            }
        });
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(PartDef item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setTooltip(null);
                    setOnDragDetected(null);
                    setOnMouseClicked(null);
                    return;
                }
                Label name = new Label(item.name());
                Label category = new Label(item.category());
                category.getStyleClass().add("muted");
                VBox box = new VBox(name, category);
                setGraphic(box);
                setText(null);
                setTooltip(new Tooltip(item.name() + " — click, then click on the schematic; or drag it there."));
                setOnDragDetected(e -> {
                    Dragboard db = startDragAndDrop(TransferMode.COPY);
                    ClipboardContent content = new ClipboardContent();
                    content.putString(SchematicCanvas.DRAG_PREFIX + item.id());
                    db.setContent(content);
                    e.consume();
                });
                setOnMouseClicked(e -> {
                    if (e.getButton() == MouseButton.PRIMARY && e.isStillSincePress()) onPick.accept(item.id());
                });
            }
        });
        list.setOnKeyPressed(e -> {
            PartDef d = list.getSelectionModel().getSelectedItem();
            if (e.getCode() == KeyCode.ENTER && d != null) onPick.accept(d.id());
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(title, search, list);
        filter("");
    }

    private void filter(String q) {
        items.setAll(Parts.search(q));
    }

    void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }
}
