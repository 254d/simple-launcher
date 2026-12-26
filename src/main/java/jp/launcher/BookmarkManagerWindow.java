package jp.launcher;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Dialog;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

/** Displays and manages the launcher's bookmark tree. */
final class BookmarkManagerWindow {
    interface Actions {
        void changed();

        void newFolder(List<Entry> parent);

        void renameEntry(Entry entry);

        void editTarget(Entry entry);

        void installBookmarkDrag(Node node, Entry entry);

        Entry draggedEntry();

        Entry dragEntryFrom(Dragboard dragboard);

        void saveTo(Path path) throws Exception;

        void replaceEntries(List<Entry> entries);

        void alert(String message);

        void keepDialogOnTop(Dialog<?> dialog);

        String stylesheetUrl();

        void registerThemeScene(Scene scene);

        void managerClosed(Scene scene);

        void applyNativeTitleBarTheme(Stage stage);

        void hideFromTaskbar(Stage stage);
    }

    private final Entry root;
    private final BookmarkTree bookmarkTree;
    private final Stage stage;
    private final TreeView<Entry> treeView = new TreeView<>();
    private final Actions actions;

    BookmarkManagerWindow(Entry root, BookmarkTree bookmarkTree, Stage owner, Actions actions) {
        this.root = root;
        this.bookmarkTree = bookmarkTree;
        this.actions = actions;
        stage = new Stage();
        stage.initOwner(owner);
        stage.setTitle("管理");
        treeView.setShowRoot(false);
        treeView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        treeView.setCellFactory(view -> new TreeCell<>() {
            @Override
            protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                if (empty || entry == null) {
                    setText(null);
                    setOnDragDetected(null);
                    setOnDragOver(null);
                    setOnDragDropped(null);
                    return;
                }
                setText(entry.isFolder() ? "\uD83D\uDCC1 " + entry.name : entry.name + "   [" + entry.target + "]");
                actions.installBookmarkDrag(this, entry);
                installManagerDrop(this, entry);
            }
        });
        refresh();
        stage.setOnHidden(event -> actions.managerClosed(stage.getScene()));

        VBox.setVgrow(treeView, Priority.ALWAYS);
        VBox box = new VBox(8, createActionRow(), treeView, createImportExportRow());
        box.setPadding(new Insets(10));
        Scene scene = new Scene(box, 680, 460);
        scene.getStylesheets().add(actions.stylesheetUrl());
        stage.setScene(scene);
        actions.registerThemeScene(scene);
    }

    void show() {
        stage.show();
        actions.applyNativeTitleBarTheme(stage);
        actions.hideFromTaskbar(stage);
    }

    Scene scene() {
        return stage.getScene();
    }

    void refresh() {
        treeView.setRoot(buildTree(root));
    }

    private HBox createActionRow() {
        Button newFolder = new Button("新規フォルダ");
        newFolder.setOnAction(event -> {
            TreeItem<Entry> selected = treeView.getSelectionModel().getSelectedItem();
            actions.newFolder(selected != null && selected.getValue().isFolder()
                    ? selected.getValue().children
                    : root.children);
        });

        Button rename = new Button("名前変更");
        rename.setOnAction(event -> {
            TreeItem<Entry> selected = treeView.getSelectionModel().getSelectedItem();
            if (selected != null)
                actions.renameEntry(selected.getValue());
        });

        Button editTarget = new Button("パス/URL変更…");
        editTarget.setDisable(true);
        editTarget.setOnAction(event -> {
            TreeItem<Entry> selected = treeView.getSelectionModel().getSelectedItem();
            if (selected != null)
                actions.editTarget(selected.getValue());
        });
        treeView.getSelectionModel().selectedItemProperty().addListener((observable, oldItem, newItem) ->
                editTarget.setDisable(newItem == null
                        || (!Entry.FILE.equals(newItem.getValue().type) && !Entry.URL.equals(newItem.getValue().type))));

        Button delete = new Button("削除");
        delete.setOnAction(event -> deleteSelectedEntries());
        Button up = new Button("上へ");
        up.setOnAction(event -> move(-1));
        Button down = new Button("下へ");
        down.setOnAction(event -> move(1));
        Button move = new Button("フォルダへ移動…");
        move.setOnAction(event -> moveToFolder());

        return new HBox(6, newFolder, rename, editTarget, delete, up, down, move);
    }

    private HBox createImportExportRow() {
        Button export = new Button("JSON書き出し…");
        export.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.setInitialFileName("config.json");
            File file = chooser.showSaveDialog(stage);
            if (file != null) {
                try {
                    actions.saveTo(file.toPath());
                } catch (Exception e) {
                    actions.alert(e.getMessage());
                }
            }
        });

        Button importConfig = new Button("JSON読み込み…");
        importConfig.setOnAction(event -> {
            File file = new FileChooser().showOpenDialog(stage);
            if (file == null)
                return;
            try {
                actions.replaceEntries(Config.load(file.toPath()).items);
            } catch (Exception e) {
                actions.alert("読み込み失敗: " + e.getMessage());
            }
        });
        return new HBox(6, export, importConfig);
    }

    private void deleteSelectedEntries() {
        List<TreeItem<Entry>> selected = new ArrayList<>(treeView.getSelectionModel().getSelectedItems());
        if (selected.isEmpty())
            return;
        List<Entry> toRemove = new ArrayList<>();
        for (TreeItem<Entry> item : selected) {
            Entry entry = item.getValue();
            boolean containedBySelectedFolder = false;
            for (TreeItem<Entry> possibleParent : selected) {
                Entry parentEntry = possibleParent.getValue();
                if (parentEntry != entry && parentEntry.isFolder()
                        && bookmarkTree.isDescendant(parentEntry, entry)) {
                    containedBySelectedFolder = true;
                    break;
                }
            }
            if (!containedBySelectedFolder)
                toRemove.add(entry);
        }
        for (Entry entry : toRemove)
            bookmarkTree.remove(entry);
        actions.changed();
    }

    private TreeItem<Entry> buildTree(Entry entry) {
        TreeItem<Entry> item = new TreeItem<>(entry);
        item.setExpanded(true);
        for (Entry child : entry.children)
            item.getChildren().add(buildTree(child));
        return item;
    }

    private void installManagerDrop(TreeCell<Entry> cell, Entry target) {
        cell.setOnDragOver(event -> {
            if (event.getDragboard().hasContent(SimpleLauncherApp.ENTRY_DRAG_FORMAT))
                event.acceptTransferModes(TransferMode.MOVE);
            event.consume();
        });
        cell.setOnDragDropped(event -> {
            Dragboard dragboard = event.getDragboard();
            Entry source = actions.draggedEntry() != null
                    ? actions.draggedEntry()
                    : actions.dragEntryFrom(dragboard);
            boolean moved = false;
            if (source != null && source != target) {
                if (target.isFolder()) {
                    if (event.getY() < cell.getHeight() * 0.25) {
                        moved = bookmarkTree.moveBeforeOrAfter(source, target, false);
                    } else if (event.getY() > cell.getHeight() * 0.75) {
                        moved = bookmarkTree.moveBeforeOrAfter(source, target, true);
                    } else {
                        moved = bookmarkTree.moveToList(source, target.children);
                    }
                } else {
                    moved = bookmarkTree.moveBeforeOrAfter(source, target, event.getY() >= cell.getHeight() / 2);
                }
            }
            event.setDropCompleted(moved);
            event.consume();
            if (moved)
                actions.changed();
        });
    }

    private List<Entry> parentList(TreeItem<Entry> item) {
        return item.getParent().getValue().children;
    }

    private void move(int delta) {
        TreeItem<Entry> selected = treeView.getSelectionModel().getSelectedItem();
        if (selected == null)
            return;
        List<Entry> entries = parentList(selected);
        int from = entries.indexOf(selected.getValue());
        int to = from + delta;
        if (to < 0 || to >= entries.size())
            return;
        Collections.swap(entries, from, to);
        actions.changed();
    }

    private void moveToFolder() {
        TreeItem<Entry> selected = treeView.getSelectionModel().getSelectedItem();
        if (selected == null)
            return;
        Map<String, List<Entry>> destinations = new LinkedHashMap<>();
        destinations.put("(トップ)", root.children);
        collectFolders(root, "", destinations, selected.getValue());
        ChoiceDialog<String> dialog = new ChoiceDialog<>("(トップ)", destinations.keySet());
        dialog.setHeaderText("移動先");
        actions.keepDialogOnTop(dialog);
        dialog.showAndWait().ifPresent(path -> {
            List<Entry> destination = destinations.get(path);
            parentList(selected).remove(selected.getValue());
            destination.add(selected.getValue());
            actions.changed();
        });
    }

    private void collectFolders(Entry entry, String prefix, Map<String, List<Entry>> output, Entry exclude) {
        for (Entry child : entry.children) {
            if (!child.isFolder() || child == exclude)
                continue;
            String path = prefix + "/" + child.name;
            output.put(path, child.children);
            collectFolders(child, path, output, exclude);
        }
    }
}
