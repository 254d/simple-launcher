package jp.launcher;

import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.animation.PauseTransition;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import javax.swing.Icon;
import javax.swing.filechooser.FileSystemView;

/**
 * JavaFX application that displays and manages a bar of file, URL, and folder
 * bookmarks.
 */
public class SimpleLauncherApp extends Application {
    private static final String THEME_SYSTEM = "system";
    private static final String THEME_LIGHT = "light";
    private static final String THEME_DARK = "dark";
    private static final String ORIENTATION_HORIZONTAL = "horizontal";
    private static final String ORIENTATION_VERTICAL = "vertical";
    private static final DataFormat ENTRY_DRAG_FORMAT = new DataFormat("application/x-java-fx-launcher-entry");
    private final Entry root = new Entry(Entry.FOLDER, "root", null);
    private final FlowPane bar = new FlowPane(2, 0);
    private final Map<String, Image> iconCache = new HashMap<>();
    private final Set<String> faviconRequests = new HashSet<>();
    private final Map<String, Entry> dragEntries = new HashMap<>();
    private Entry draggedEntry;
    private Stage stage;
    private double windowDragOffsetX;
    private double windowDragOffsetY;
    private boolean draggingWindow;
    private ContextMenu rootContextMenu;
    private ContextMenu activeContextMenu;
    private final Set<Scene> themeScenes = new LinkedHashSet<>();
    private final Set<DialogPane> themeDialogPanes = new LinkedHashSet<>();
    private String themePreference = THEME_SYSTEM;
    private String orientationPreference = ORIENTATION_HORIZONTAL;
    private String darkStylesheetUrl;
    private boolean darkTheme;
    private PauseTransition geometrySaveDelay;
    private Runnable onModelChanged = () -> {
    };

    /** Creates the launcher application. */
    public SimpleLauncherApp() {
    }

    /**
     * Initializes the launcher window, loads its configuration, and displays the
     * bookmark bar.
     *
     * @param stage the primary stage provided by the JavaFX runtime
     */
    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.initStyle(StageStyle.UTILITY);
        Config config = new Config();
        try {
            config = Config.load(Config.DEFAULT_PATH);
            root.children = config.items;
            themePreference = normalizeTheme(config.theme);
            orientationPreference = normalizeOrientation(config.orientation);
        } catch (Exception e) {
            alert("設定ファイルを読み込めません: " + e.getMessage());
        }
        bar.setOrientation(ORIENTATION_VERTICAL.equals(orientationPreference)
                ? javafx.geometry.Orientation.VERTICAL
                : javafx.geometry.Orientation.HORIZONTAL);
        bar.getStyleClass().add("bar");
        bar.setMinHeight(30);
        bar.setPrefWrapLength(ORIENTATION_VERTICAL.equals(orientationPreference)
                ? defaultVerticalContentHeight()
                : 900);
        installDrop(bar, root.children);
        bar.setOnContextMenuRequested(e -> {
            if (e.getTarget() == bar)
                showContextMenu(barMenu(), bar, e);
        });
        bar.setOnMousePressed(e -> {
            draggingWindow = e.getButton() == MouseButton.PRIMARY && e.getTarget() == bar;
            if (draggingWindow) {
                hideActiveContextMenu();
                windowDragOffsetX = e.getScreenX() - stage.getX();
                windowDragOffsetY = e.getScreenY() - stage.getY();
            }
        });
        bar.setOnMouseDragged(e -> {
            if (draggingWindow && e.isPrimaryButtonDown()) {
                stage.setX(e.getScreenX() - windowDragOffsetX);
                stage.setY(e.getScreenY() - windowDragOffsetY);
            }
        });
        bar.setOnMouseReleased(e -> {
            draggingWindow = false;
        });

        Scene scene = new Scene(bar,
                ORIENTATION_VERTICAL.equals(orientationPreference) ? 240 : 900,
                ORIENTATION_VERTICAL.equals(orientationPreference) ? defaultVerticalContentHeight() : 32);
        scene.getStylesheets().add(stylesheetUrl());
        stage.setScene(scene);
        registerThemeScene(scene);
        restoreWindowBounds(config);
        bar.widthProperty().addListener((observable, oldWidth, newWidth) -> resizeBarWindow());
        bar.heightProperty().addListener((observable, oldHeight, newHeight) -> resizeBarWindow());
        stage.setTitle("SimpleLauncher");
        stage.setAlwaysOnTop(true);
        refreshTheme();
        rebuildBar();
        stage.show();
        applyNativeTitleBarTheme(stage, darkTheme);
        Platform.runLater(this::resizeBarWindow);
        installWindowGeometryPersistence();
    }

    private void rebuildBar() {
        bar.getChildren().clear();
        // Label lead = new Label("リンク");
        // lead.getStyleClass().add("bar-label");
        // lead.setOnContextMenuRequested(e -> showContextMenu(barMenu(), lead, e));
        // bar.getChildren().add(ORIENTATION_VERTICAL.equals(orientationPreference)
        //         ? rotatedControl(lead)
        //         : lead);
        for (Entry e : root.children)
            bar.getChildren().add(barNode(e, root.children));
        resizeBarWindow();
    }

    private void resizeBarWindow() {
        if (stage == null || !stage.isShowing() || bar.getScene() == null)
            return;
        bar.applyCss();
        bar.layout();
        if (ORIENTATION_VERTICAL.equals(orientationPreference)) {
            double height = bar.getHeight();
            if (height <= 0)
                return;
            double contentWidth = bar.prefWidth(height);
            double windowInsets = stage.getWidth() - bar.getScene().getWidth();
            double requiredWidth = Math.ceil(contentWidth + windowInsets);
            if (Math.abs(stage.getWidth() - requiredWidth) > 1)
                stage.setWidth(requiredWidth);
            return;
        }
        double width = bar.getWidth();
        if (width <= 0)
            return;
        double contentHeight = bar.prefHeight(width);
        double windowInsets = stage.getHeight() - bar.getScene().getHeight();
        double requiredHeight = Math.ceil(contentHeight + windowInsets);
        if (Math.abs(stage.getHeight() - requiredHeight) > 1)
            stage.setHeight(requiredHeight);
    }

    private void restoreWindowBounds(Config config) {
        double maxWidth = Screen.getScreens().stream()
                .mapToDouble(screen -> screen.getVisualBounds().getWidth()).max().orElse(900);
        double maxHeight = Screen.getScreens().stream()
                .mapToDouble(screen -> screen.getVisualBounds().getHeight()).max().orElse(600);
        boolean hasWidth = config.windowWidth != null && Double.isFinite(config.windowWidth);
        boolean hasHeight = config.windowHeight != null && Double.isFinite(config.windowHeight);
        boolean vertical = ORIENTATION_VERTICAL.equals(orientationPreference);
        double defaultWidth = vertical ? 240 : 900;
        double minWidth = vertical ? 1 : 240;
        double width = hasWidth ? Math.max(minWidth, Math.min(config.windowWidth, maxWidth)) : defaultWidth;
        double height = hasHeight
                ? Math.max(50, Math.min(config.windowHeight, maxHeight))
                : Math.max(50, stage.getHeight());
        stage.setWidth(width);
        if (hasHeight)
            stage.setHeight(height);

        if (config.windowX != null && config.windowY != null
                && Double.isFinite(config.windowX) && Double.isFinite(config.windowY)
                && isWindowPositionVisible(config.windowX, config.windowY, width, height)) {
            stage.setX(config.windowX);
            stage.setY(config.windowY);
        } else {
            stage.centerOnScreen();
        }
    }

    private boolean isWindowPositionVisible(double x, double y, double width, double height) {
        for (Screen screen : Screen.getScreens()) {
            Rectangle2D bounds = screen.getVisualBounds();
            double visibleWidth = Math.min(x + width, bounds.getMaxX()) - Math.max(x, bounds.getMinX());
            double visibleHeight = Math.min(y + height, bounds.getMaxY()) - Math.max(y, bounds.getMinY());
            if (visibleWidth >= Math.min(120, width) && visibleHeight >= Math.min(40, height))
                return true;
        }
        return false;
    }

    private void installWindowGeometryPersistence() {
        geometrySaveDelay = new PauseTransition(Duration.millis(400));
        geometrySaveDelay.setOnFinished(event -> saveWindowState());
        stage.xProperty().addListener((observable, oldValue, newValue) -> scheduleWindowStateSave());
        stage.yProperty().addListener((observable, oldValue, newValue) -> scheduleWindowStateSave());
        stage.widthProperty().addListener((observable, oldValue, newValue) -> scheduleWindowStateSave());
        stage.heightProperty().addListener((observable, oldValue, newValue) -> scheduleWindowStateSave());
        stage.setOnCloseRequest(event -> {
            geometrySaveDelay.stop();
            saveWindowState();
        });
    }

    private void scheduleWindowStateSave() {
        if (geometrySaveDelay != null && stage != null && stage.isShowing())
            geometrySaveDelay.playFromStart();
    }

    private void saveWindowState() {
        if (stage == null || !stage.isShowing())
            return;
        try {
            saveTo(Config.DEFAULT_PATH);
        } catch (Exception e) {
            alert("ウィンドウ設定を保存できません: " + e.getMessage());
        }
    }

    private String stylesheetUrl() {
        return getClass().getResource("/launcher.css").toExternalForm();
    }

    private String darkStylesheetUrl() {
        if (darkStylesheetUrl == null)
            darkStylesheetUrl = getClass().getResource("/launcher-dark.css").toExternalForm();
        return darkStylesheetUrl;
    }

    private void registerThemeScene(Scene scene) {
        themeScenes.add(scene);
        updateThemeStylesheets(scene.getStylesheets());
    }

    private void updateThemeStylesheets(javafx.collections.ObservableList<String> stylesheets) {
        String darkStylesheet = darkStylesheetUrl();
        stylesheets.remove(darkStylesheet);
        if (darkTheme)
            stylesheets.add(darkStylesheet);
    }

    private void applyTheme(boolean dark) {
        darkTheme = dark;
        for (Scene scene : themeScenes) {
            updateThemeStylesheets(scene.getStylesheets());
            applyNativeTitleBarTheme(scene.getWindow(), dark);
        }
        for (DialogPane pane : themeDialogPanes) {
            updateThemeStylesheets(pane.getStylesheets());
            if (pane.getScene() != null)
                applyNativeTitleBarTheme(pane.getScene().getWindow(), dark);
        }
    }

    private void applyNativeTitleBarTheme(javafx.stage.Window window, boolean dark) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
                || !(window instanceof Stage nativeStage)
                || !nativeStage.isShowing())
            return;

        HWND hwnd = User32.INSTANCE.FindWindow(null, nativeStage.getTitle());
        if (hwnd == null) {
            System.err.println("Could not find window handle for title: " + nativeStage.getTitle());
            return;
        }
        try (Memory value = new Memory(Integer.BYTES)) {
            value.setInt(0, dark ? 1 : 0);
            int result = DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, 20, value, Integer.BYTES);
            if (result != 0)
                result = DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, 19, value, Integer.BYTES);
            if (result != 0)
                System.err.println("DwmSetWindowAttribute failed with HRESULT 0x"
                        + Integer.toHexString(result));
        }
    }

    private interface DwmApi extends StdCallLibrary {
        DwmApi INSTANCE = Native.load("dwmapi", DwmApi.class, W32APIOptions.DEFAULT_OPTIONS);

        int DwmSetWindowAttribute(HWND hwnd, int attribute, Pointer value, int valueSize);
    }

    private ContextMenu barMenu() {
        if (rootContextMenu != null)
            return rootContextMenu;
        MenuItem mng = new MenuItem("管理…");
        mng.setOnAction(a -> openManager());
        MenuItem nf = new MenuItem("新しいフォルダ…");
        nf.setOnAction(a -> newFolder(root.children));
        rootContextMenu = new ContextMenu(nf, themeMenu(), orientationMenu(), mng);
        return rootContextMenu;
    }

    private Menu themeMenu() {
        Menu menu = new Menu("外観");
        ToggleGroup group = new ToggleGroup();
        menu.getItems().setAll(
                themeOption("Windowsの設定に従う", THEME_SYSTEM, group),
                themeOption("ライト", THEME_LIGHT, group),
                themeOption("ダーク", THEME_DARK, group));
        return menu;
    }

    private Menu orientationMenu() {
        Menu menu = new Menu("配置方向");
        ToggleGroup group = new ToggleGroup();
        menu.getItems().setAll(
                orientationOption("横置き", ORIENTATION_HORIZONTAL, group),
                orientationOption("縦置き", ORIENTATION_VERTICAL, group));
        return menu;
    }

    private RadioMenuItem orientationOption(String label, String orientation, ToggleGroup group) {
        RadioMenuItem item = new RadioMenuItem(label);
        item.setToggleGroup(group);
        item.setSelected(orientation.equals(orientationPreference));
        item.setOnAction(event -> setOrientationPreference(orientation));
        return item;
    }

    private String normalizeOrientation(String orientation) {
        return ORIENTATION_VERTICAL.equals(orientation)
                ? ORIENTATION_VERTICAL
                : ORIENTATION_HORIZONTAL;
    }

    private double defaultVerticalContentHeight() {
        double screenHeight = Screen.getPrimary().getVisualBounds().getHeight();
        return Math.max(120, Math.min(640, screenHeight * 0.8));
    }

    private void setOrientationPreference(String orientation) {
        orientationPreference = normalizeOrientation(orientation);
        boolean vertical = ORIENTATION_VERTICAL.equals(orientationPreference);
        bar.setOrientation(vertical
                ? javafx.geometry.Orientation.VERTICAL
                : javafx.geometry.Orientation.HORIZONTAL);
        bar.setPrefWrapLength(vertical ? defaultVerticalContentHeight() : 900);

        if (stage != null && stage.isShowing()) {
            if (vertical) {
                double targetContentHeight = defaultVerticalContentHeight();
                double heightInsets = stage.getHeight() - stage.getScene().getHeight();
                stage.setHeight(targetContentHeight + heightInsets);
                rebuildBar();
                bar.applyCss();
                bar.layout();
            } else {
                rebuildBar();
            }
            resizeBarWindow();
        }

        try {
            saveTo(Config.DEFAULT_PATH);
        } catch (Exception e) {
            alert("配置方向を保存できません: " + e.getMessage());
        }
    }

    private RadioMenuItem themeOption(String label, String theme, ToggleGroup group) {
        RadioMenuItem item = new RadioMenuItem(label);
        item.setToggleGroup(group);
        item.setSelected(theme.equals(themePreference));
        item.setOnAction(event -> setThemePreference(theme));
        return item;
    }

    private String normalizeTheme(String theme) {
        if (THEME_LIGHT.equals(theme) || THEME_DARK.equals(theme))
            return theme;
        return THEME_SYSTEM;
    }

    private void setThemePreference(String theme) {
        themePreference = normalizeTheme(theme);
        refreshTheme();
        try {
            saveTo(Config.DEFAULT_PATH);
        } catch (Exception e) {
            alert("テーマ設定を保存できません: " + e.getMessage());
        }
    }

    private void refreshTheme() {
        if (THEME_DARK.equals(themePreference)) {
            applyTheme(true);
            return;
        }
        if (THEME_LIGHT.equals(themePreference)) {
            applyTheme(false);
            return;
        }
        try {
            applyTheme(readWindowsDarkTheme());
        } catch (IOException e) {
            applyTheme(false);
            alert("Windowsのテーマ設定を取得できません: " + e.getMessage()
                    + "\n外観メニューからライト/ダークを選択できます。");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            applyTheme(false);
            alert("Windowsのテーマ設定の取得が中断されました。");
        }
    }

    private boolean readWindowsDarkTheme() throws IOException, InterruptedException {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows"))
            return false;
        Process process = new ProcessBuilder(
                "reg.exe", "query",
                "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                "/v", "AppsUseLightTheme").start();
        if (!process.waitFor(3, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("レジストリの確認がタイムアウトしました。");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.exitValue() != 0)
            throw new IOException("AppsUseLightTheme が見つかりません。");
        Matcher matcher = Pattern.compile(
                "AppsUseLightTheme\\s+REG_DWORD\\s+0x([0-9a-f]+)", Pattern.CASE_INSENSITIVE)
                .matcher(output);
        if (!matcher.find())
            throw new IOException("AppsUseLightTheme の値を読み取れません。");
        return Integer.parseInt(matcher.group(1), 16) == 0;
    }

    private void showContextMenu(ContextMenu menu, Node owner, ContextMenuEvent event) {
        if (activeContextMenu != null && activeContextMenu.isShowing()) {
            ContextMenu previous = activeContextMenu;
            previous.hide();
            if (previous == menu) {
                event.consume();
                return;
            }
        }
        activeContextMenu = menu;
        menu.setAutoHide(true);
        menu.setHideOnEscape(true);
        menu.setOnHidden(hidden -> {
            if (activeContextMenu == menu)
                activeContextMenu = null;
        });
        menu.show(owner, event.getScreenX(), event.getScreenY());
        event.consume();
    }

    private void hideActiveContextMenu() {
        ContextMenu menu = activeContextMenu;
        activeContextMenu = null;
        if (menu != null && menu.isShowing())
            menu.hide();
    }

    private Node barNode(Entry e, List<Entry> parentList) {
        ButtonBase node;
        MenuItem del = new MenuItem("削除");
        del.setOnAction(a -> {
            parentList.remove(e);
            changed();
        });
        MenuItem ren = new MenuItem("名前変更");
        ren.setOnAction(a -> renameEntry(e));
        MenuItem editTarget = new MenuItem("パス/URL変更…");
        editTarget.setOnAction(a -> editTarget(e));
        MenuItem mng = new MenuItem("管理…");
        mng.setOnAction(a -> openManager());

        if (e.isFolder()) {
            boolean vertical = ORIENTATION_VERTICAL.equals(orientationPreference);
            MenuButton mb = new MenuButton(e.name, graphic(e));
            mb.setAccessibleText(e.name);
            mb.getItems().setAll(buildMenu(e.children));
            if (mb.getItems().isEmpty())
                mb.getItems().add(emptyItem());
            MenuItem sub = new MenuItem("サブフォルダを作成…");
            sub.setOnAction(a -> newFolder(e.children));
            ContextMenu contextMenu = new ContextMenu(sub, ren, del, mng);
            mb.setOnContextMenuRequested(event -> showContextMenu(contextMenu, mb, event));
            mb.getStyleClass().add("bar-item");
            installBookmarkDrag(mb, e);
            installFolderDrop(mb, e, parentList);
            return vertical ? rotatedControl(mb) : mb;
        }
        boolean vertical = ORIENTATION_VERTICAL.equals(orientationPreference);
        Button b = new Button(e.name, graphic(e));
        b.setAccessibleText(e.name);
        b.setOnAction(a -> launch(e));
        ContextMenu contextMenu = new ContextMenu(editTarget, ren, del, mng);
        b.setOnContextMenuRequested(event -> showContextMenu(contextMenu, b, event));
        b.getStyleClass().add("bar-item");
        node = b;
        installBookmarkDrag(node, e);
        installBookmarkSiblingDrop(node, parentList, e);
        return vertical ? rotatedControl(node) : node;
    }

    private Node rotatedControl(Node control) {
        control.setRotate(90);
        return new RotatedControl(control);
    }

    private static final class RotatedControl extends Region {
        private final Node control;

        private RotatedControl(Node control) {
            this.control = control;
            getChildren().add(control);
            setMinSize(USE_PREF_SIZE, USE_PREF_SIZE);
        }

        @Override
        protected double computePrefWidth(double height) {
            return control.prefHeight(-1);
        }

        @Override
        protected double computePrefHeight(double width) {
            return control.prefWidth(-1);
        }

        @Override
        protected void layoutChildren() {
            double controlWidth = control.prefWidth(-1);
            double controlHeight = control.prefHeight(controlWidth);
            control.resize(controlWidth, controlHeight);
            control.relocate((getWidth() - controlWidth) / 2, (getHeight() - controlHeight) / 2);
        }
    }

    private List<MenuItem> buildMenu(List<Entry> list) {
        List<MenuItem> out = new ArrayList<>();
        for (Entry e : list) {
            if (e.isFolder()) {
                Menu m = new Menu(e.name, graphic(e));
                m.getItems().setAll(buildMenu(e.children));
                if (m.getItems().isEmpty())
                    m.getItems().add(emptyItem());
                out.add(m);
            } else {
                Label label = new Label(e.name, graphic(e));
                CustomMenuItem mi = new CustomMenuItem(label);
                mi.setOnAction(a -> launch(e));
                installBookmarkDrag(label, e);
                installBookmarkSiblingDrop(label, list, e);
                out.add(mi);
            }
        }
        return out;
    }

    private MenuItem emptyItem() {
        MenuItem mi = new MenuItem("(空)");
        mi.setDisable(true);
        return mi;
    }

    private void installDrop(Node n, List<Entry> targetList) {
        n.setOnDragOver(ev -> {
            Dragboard db = ev.getDragboard();
            if (db.hasContent(ENTRY_DRAG_FORMAT))
                ev.acceptTransferModes(TransferMode.MOVE);
            else if (db.hasFiles() || db.hasUrl() || db.hasString())
                ev.acceptTransferModes(TransferMode.COPY, TransferMode.LINK);
            ev.consume();
        });
        n.setOnDragDropped(ev -> {
            Dragboard db = ev.getDragboard();
            boolean ok = false;
            if (db.hasContent(ENTRY_DRAG_FORMAT)) {
                Entry source = draggedEntry != null
                        ? draggedEntry
                        : dragEntryFrom(db);
                if (source != null && moveEntryToList(source, targetList))
                    ok = true;
            } else if (db.hasFiles()) {
                addDroppedFiles(targetList, db.getFiles());
                ok = true;
            } else {
                String u = db.hasUrl() ? db.getUrl() : db.getString();
                if (u != null && u.trim().matches("(?i)^https?://.+")) {
                    u = u.trim().split("\\R")[0];
                    try {
                        addUrlEntry(targetList, u);
                        ok = true;
                    } catch (Exception ignored) {
                    }
                }
            }
            ev.setDropCompleted(ok);
            ev.consume();
            if (ok)
                changed();
        });
    }

    private void installFolderDrop(Node n, Entry folder, List<Entry> parentList) {
        n.setOnDragOver(ev -> {
            Dragboard db = ev.getDragboard();
            if (db.hasContent(ENTRY_DRAG_FORMAT) || db.hasFiles() || db.hasUrl() || db.hasString())
                ev.acceptTransferModes(TransferMode.MOVE, TransferMode.COPY, TransferMode.LINK);
            ev.consume();
        });
        n.setOnDragDropped(ev -> {
            Dragboard db = ev.getDragboard();
            boolean ok = false;
            Entry source = draggedEntry != null
                    ? draggedEntry
                    : dragEntryFrom(db);
            if (source != null) {
                double edge = n.getLayoutBounds().getWidth() * 0.25;
                if (ev.getX() < edge) {
                    ok = moveEntryBeforeOrAfter(source, folder, false);
                } else if (ev.getX() > n.getLayoutBounds().getWidth() - edge) {
                    ok = moveEntryBeforeOrAfter(source, folder, true);
                } else {
                    ok = moveEntryToList(source, folder.children);
                }
            } else if (db.hasFiles()) {
                addDroppedFiles(folder.children, db.getFiles());
                ok = true;
            } else {
                String u = db.hasUrl() ? db.getUrl() : db.getString();
                if (u != null && u.trim().matches("(?i)^https?://.+")) {
                    u = u.trim().split("\\R")[0];
                    try {
                        addUrlEntry(folder.children, u);
                        ok = true;
                    } catch (Exception ignored) {
                    }
                }
            }
            ev.setDropCompleted(ok);
            ev.consume();
            if (ok)
                changed();
        });
    }

    private Entry dragEntryFrom(Dragboard db) {
        if (db == null || !db.hasContent(ENTRY_DRAG_FORMAT))
            return null;
        Object content = db.getContent(ENTRY_DRAG_FORMAT);
        return content instanceof String token ? dragEntries.get(token) : null;
    }

    private void addDroppedFiles(List<Entry> targetList, List<File> files) {
        for (File file : files) {
            String path = file.getAbsolutePath();
            if (path.toLowerCase(Locale.ROOT).endsWith(".lnk")) {
                String target = WindowsShortcutResolver.resolveTarget(file);
                if (target != null && !target.isBlank())
                    path = target;
            }
            String name = new File(path).getName();
            if (name.isEmpty())
                name = file.getName();
            if (name.isEmpty())
                name = path;
            targetList.add(new Entry(Entry.FILE, name, path));
        }
    }

    private void addUrlEntry(List<Entry> targetList, String url) {
        Entry entry = new Entry(Entry.URL, URI.create(url).getHost(), url);
        targetList.add(entry);
        requestPageTitle(entry);
    }

    private void requestPageTitle(Entry entry) {
        String originalName = entry.name;
        CompletableFuture.supplyAsync(() -> {
            try {
                return WebMetadataService.retrievePageTitle(entry.target);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }).thenAccept(title -> {
            if (title == null || title.isBlank())
                return;
            Platform.runLater(() -> {
                if (findParentList(entry) == null
                        || !Objects.equals(entry.name, originalName)
                        || Objects.equals(entry.name, title))
                    return;
                entry.name = title;
                changed();
            });
        });
    }

    private void installBookmarkDrag(Node n, Entry e) {
        n.setOnDragDetected(ev -> {
            String token = UUID.randomUUID().toString();
            dragEntries.put(token, e);
            draggedEntry = e;
            Dragboard db = n.startDragAndDrop(TransferMode.MOVE);
            db.setContent(Collections.singletonMap(ENTRY_DRAG_FORMAT, token));
            ev.consume();
        });
        n.setOnDragDone(ev -> {
            draggedEntry = null;
            ev.consume();
        });
    }

    private void installBookmarkSiblingDrop(Node n, List<Entry> parentList, Entry target) {
        n.setOnDragOver(ev -> {
            if (ev.getDragboard().hasContent(ENTRY_DRAG_FORMAT))
                ev.acceptTransferModes(TransferMode.MOVE);
            ev.consume();
        });
        n.setOnDragDropped(ev -> {
            Dragboard db = ev.getDragboard();
            Entry source = draggedEntry != null
                    ? draggedEntry
                    : dragEntryFrom(db);
            boolean ok = false;
            if (source != null && source != target && !isDescendant(source, target)) {
                int targetIndex = parentList.indexOf(target);
                if (targetIndex >= 0) {
                    removeEntry(source);
                    targetIndex = parentList.indexOf(target);
                    int insertIndex = ev.getX() < n.getLayoutBounds().getWidth() / 2
                            ? targetIndex
                            : targetIndex + 1;
                    parentList.add(insertIndex, source);
                    ok = true;
                }
            }
            ev.setDropCompleted(ok);
            ev.consume();
            if (ok)
                changed();
        });
    }

    private boolean moveEntryToList(Entry source, List<Entry> targetList) {
        if (source == null || targetList == null)
            return false;
        Entry owner = findListOwner(targetList);
        if (owner == source || isDescendant(source, owner))
            return false;
        if (!removeEntry(source))
            return false;
        targetList.add(source);
        return true;
    }

    private boolean removeEntry(Entry source) {
        if (root.children.remove(source))
            return true;
        return removeEntry(root, source);
    }

    private boolean removeEntry(Entry parent, Entry source) {
        if (parent.children.remove(source))
            return true;
        for (Entry child : parent.children) {
            if (removeEntry(child, source))
                return true;
        }
        return false;
    }

    private boolean isDescendant(Entry folder, Entry target) {
        if (folder == target)
            return true;
        if (!folder.isFolder())
            return false;
        for (Entry child : folder.children) {
            if (isDescendant(child, target))
                return true;
        }
        return false;
    }

    private Entry findListOwner(List<Entry> targetList) {
        if (root.children == targetList)
            return root;
        return findListOwner(root, targetList);
    }

    private Entry findListOwner(Entry parent, List<Entry> targetList) {
        for (Entry child : parent.children) {
            if (child.children == targetList)
                return child;
            Entry found = findListOwner(child, targetList);
            if (found != null)
                return found;
        }
        return null;
    }

    private void launch(Entry e) {
        try {
            if (Entry.URL.equals(e.type))
                getHostServices().showDocument(e.target);
            else {
                File file = new File(e.target);
                boolean windowsExecutable = Entry.FILE.equals(e.type)
                        && System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
                        && file.isFile()
                        && file.getName().toLowerCase(Locale.ROOT).endsWith(".exe");
                if (windowsExecutable) {
                    new ProcessBuilder(file.getAbsolutePath())
                            .directory(file.getAbsoluteFile().getParentFile())
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start();
                } else {
                    Desktop.getDesktop().open(file);
                }
            }
        } catch (Exception ex) {
            alert("起動できません: " + ex.getMessage());
        }
    }

    private Node graphic(Entry e) {
        Image img = e.isFolder()
                ? fileIcon(System.getProperty("user.home"))
                : Entry.URL.equals(e.type) ? favicon(e) : fileIcon(e.target);
        ImageView iv = new ImageView(img);
        iv.setFitWidth(16);
        iv.setFitHeight(16);
        iv.setPreserveRatio(true);
        return iv;
    }

    private Image favicon(Entry entry) {
        String url = entry.target;
        if (url == null || url.isBlank())
            return null;
        String cacheKey = "u:" + url;
        if (entry.faviconBase64 != null && !entry.faviconBase64.isBlank()) {
            try {
                byte[] bytes = Base64.getDecoder().decode(entry.faviconBase64);
                Image stored = new Image(new ByteArrayInputStream(bytes), 32, 32, true, true);
                if (!stored.isError()) {
                    iconCache.put(cacheKey, stored);
                    return stored;
                }
            } catch (IllegalArgumentException e) {
                // Invalid cached data is replaced by a newly fetched favicon.
            }
        }
        Image cached = iconCache.get(cacheKey);
        if (cached != null)
            return cached;

        Image fallback = fallbackFavicon();
        iconCache.put(cacheKey, fallback);
        if (faviconRequests.add(url)) {
            CompletableFuture.supplyAsync(() -> {
                try {
                    return WebMetadataService.retrieveFavicon(url);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new CompletionException(e);
                }
            }).whenComplete((bytes, error) -> Platform.runLater(() -> {
                faviconRequests.remove(url);
                if (error != null || bytes == null)
                    return;
                Image image = new Image(new ByteArrayInputStream(bytes), 32, 32, true, true);
                if (image.isError())
                    return;
                String encoded = Base64.getEncoder().encodeToString(bytes);
                cacheFavicon(root.children, url, encoded);
                iconCache.put(cacheKey, image);
                changed();
            }));
        }
        return fallback;
    }

    private Image fallbackFavicon() {
        return iconCache.computeIfAbsent("fallback:web", key -> {
            Canvas canvas = new Canvas(32, 32);
            GraphicsContext graphics = canvas.getGraphicsContext2D();
            graphics.setFill(Color.web("#EAF2FF"));
            graphics.fillRoundRect(1, 1, 30, 30, 7, 7);
            graphics.setStroke(Color.web("#3975C6"));
            graphics.setLineWidth(2);
            graphics.strokeOval(5, 5, 22, 22);
            graphics.strokeOval(11, 5, 10, 22);
            graphics.strokeLine(6, 16, 26, 16);
            WritableImage image = new WritableImage(32, 32);
            canvas.snapshot(null, image);
            return image;
        });
    }

    private void cacheFavicon(List<Entry> entries, String url, String encoded) {
        for (Entry entry : entries) {
            if (Entry.URL.equals(entry.type) && url.equals(entry.target))
                entry.faviconBase64 = encoded;
            if (entry.isFolder())
                cacheFavicon(entry.children, url, encoded);
        }
    }

    private Image fileIcon(String path) {
        Image cached = iconCache.get("f:" + path);
        if (cached != null)
            return cached;
        try {
            Icon ic = FileSystemView.getFileSystemView().getSystemIcon(new File(path));
            if (ic == null)
                return null;
            BufferedImage bi = new BufferedImage(ic.getIconWidth(), ic.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
            ic.paintIcon(null, bi.getGraphics(), 0, 0);
            Image img = SwingFXUtils.toFXImage(bi, null);
            iconCache.put("f:" + path, img);
            return img;
        } catch (Exception e) {
            return null;
        }
    }

    private void changed() {
        try {
            saveTo(Config.DEFAULT_PATH);
        } catch (Exception e) {
            alert("保存失敗: " + e.getMessage());
        }
        rebuildBar();
        onModelChanged.run();
    }

    private void saveTo(java.nio.file.Path p) throws Exception {
        Config c = new Config();
        c.items = root.children;
        c.theme = themePreference;
        c.orientation = orientationPreference;
        if (stage != null && stage.isShowing()) {
            c.windowX = stage.getX();
            c.windowY = stage.getY();
            c.windowWidth = stage.getWidth();
            c.windowHeight = stage.getHeight();
        }
        c.save(p);
    }

    private void newFolder(List<Entry> list) {
        TextInputDialog d = new TextInputDialog();
        d.setHeaderText("フォルダ名");
        keepDialogOnTop(d);
        d.showAndWait().map(String::trim).filter(s -> !s.isEmpty()).ifPresent(s -> {
            list.add(new Entry(Entry.FOLDER, s, null));
            changed();
        });
    }

    private void renameEntry(Entry entry) {
        TextInputDialog dialog = new TextInputDialog(entry.name);
        dialog.setTitle("名前変更");
        dialog.setHeaderText("名前を入力してください");
        keepDialogOnTop(dialog);
        dialog.showAndWait().map(String::trim).filter(name -> !name.equals(entry.name))
                .ifPresent(name -> {
                    entry.name = name;
                    changed();
                });
    }

    private void editTarget(Entry entry) {
        if (!Entry.FILE.equals(entry.type) && !Entry.URL.equals(entry.type))
            return;

        TextInputDialog dialog = new TextInputDialog(entry.target);
        dialog.setTitle("パス/URL変更");
        dialog.setHeaderText(Entry.URL.equals(entry.type)
                ? "新しいURLを入力してください"
                : "新しいファイル/フォルダーのパスを入力してください");
        keepDialogOnTop(dialog);
        dialog.showAndWait().map(String::trim)
                .filter(target -> !target.isEmpty() && !target.equals(entry.target))
                .ifPresent(target -> {
                    if (Entry.URL.equals(entry.type)) {
                        URI uri;
                        try {
                            uri = URI.create(target);
                        } catch (IllegalArgumentException e) {
                            alert("URLが不正です: " + e.getMessage());
                            return;
                        }
                        if (!WebMetadataService.isHttpUri(uri)) {
                            alert("HTTPまたはHTTPSのURLを入力してください。");
                            return;
                        }
                        entry.target = target;
                        entry.faviconBase64 = null;
                    } else {
                        try {
                            java.nio.file.Paths.get(target);
                        } catch (java.nio.file.InvalidPathException e) {
                            alert("パスが不正です: " + e.getMessage());
                            return;
                        }
                        entry.target = target;
                    }
                    changed();
                });
    }

    private void alert(String msg) {
        Alert dialog = new Alert(Alert.AlertType.ERROR, String.valueOf(msg));
        keepDialogOnTop(dialog);
        dialog.show();
    }

    private void keepDialogOnTop(Dialog<?> dialog) {
        dialog.initOwner(stage);
        dialog.getDialogPane().getStylesheets().add(stylesheetUrl());
        themeDialogPanes.add(dialog.getDialogPane());
        updateThemeStylesheets(dialog.getDialogPane().getStylesheets());
        dialog.setOnShowing(event -> {
            if (stage != null)
                stage.setAlwaysOnTop(false);
        });
        dialog.setOnShown(event -> {
            if (dialog.getDialogPane().getScene().getWindow() instanceof Stage dialogStage) {
                dialogStage.setAlwaysOnTop(true);
                dialogStage.toFront();
                dialogStage.requestFocus();
                applyNativeTitleBarTheme(dialogStage, darkTheme);
            }
        });
        dialog.setOnHidden(event -> {
            themeDialogPanes.remove(dialog.getDialogPane());
            if (stage != null && stage.isShowing())
                stage.setAlwaysOnTop(true);
        });
    }

    // ---- 管理ダイアログ ----
    private void openManager() {
        Stage st = new Stage();
        st.initOwner(stage);
        st.setTitle("管理");
        TreeView<Entry> tv = new TreeView<>();
        tv.setShowRoot(false);
        tv.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        tv.setCellFactory(x -> new TreeCell<>() {
            @Override
            protected void updateItem(Entry e, boolean empty) {
                super.updateItem(e, empty);
                if (empty || e == null) {
                    setText(null);
                    setOnDragDetected(null);
                    setOnDragOver(null);
                    setOnDragDropped(null);
                    return;
                }
                setText(e.isFolder() ? "\uD83D\uDCC1 " + e.name : e.name + "   [" + e.target + "]");
                installBookmarkDrag(this, e);
                installManagerDrop(this, tv, e);
            }
        });
        Runnable refresh = () -> tv.setRoot(buildTree(root));
        refresh.run();
        onModelChanged = refresh;
        st.setOnHidden(ev -> {
            themeScenes.remove(st.getScene());
            onModelChanged = () -> {
            };
        });

        Button bNew = new Button("新規フォルダ");
        bNew.setOnAction(a -> {
            TreeItem<Entry> s = tv.getSelectionModel().getSelectedItem();
            newFolder(s != null && s.getValue().isFolder() ? s.getValue().children : root.children);
        });
        Button bRen = new Button("名前変更");
        bRen.setOnAction(a -> {
            TreeItem<Entry> s = tv.getSelectionModel().getSelectedItem();
            if (s != null)
                renameEntry(s.getValue());
        });
        Button bTarget = new Button("パス/URL変更…");
        bTarget.setDisable(true);
        bTarget.setOnAction(a -> {
            TreeItem<Entry> s = tv.getSelectionModel().getSelectedItem();
            if (s != null)
                editTarget(s.getValue());
        });
        tv.getSelectionModel().selectedItemProperty().addListener((observable, oldItem, newItem) ->
                bTarget.setDisable(newItem == null
                        || (!Entry.FILE.equals(newItem.getValue().type) && !Entry.URL.equals(newItem.getValue().type))));
        Button bDel = new Button("削除");
        bDel.setOnAction(a -> {
            java.util.List<TreeItem<Entry>> selected = new ArrayList<>(tv.getSelectionModel().getSelectedItems());
            if (selected.isEmpty())
                return;
            java.util.List<Entry> toRemove = new ArrayList<>();
            for (TreeItem<Entry> item : selected) {
                Entry entry = item.getValue();
                boolean containedBySelectedFolder = false;
                for (TreeItem<Entry> possibleParent : selected) {
                    Entry parentEntry = possibleParent.getValue();
                    if (parentEntry != entry && parentEntry.isFolder()
                            && isDescendant(parentEntry, entry)) {
                        containedBySelectedFolder = true;
                        break;
                    }
                }
                if (!containedBySelectedFolder)
                    toRemove.add(entry);
            }
            for (Entry entry : toRemove)
                removeEntry(entry);
            changed();
        });
        Button bUp = new Button("上へ");
        bUp.setOnAction(a -> move(tv, -1));
        Button bDown = new Button("下へ");
        bDown.setOnAction(a -> move(tv, 1));
        Button bMove = new Button("フォルダへ移動…");
        bMove.setOnAction(a -> moveToFolder(tv));
        Button bExp = new Button("JSON書き出し…");
        bExp.setOnAction(a -> {
            FileChooser fc = new FileChooser();
            fc.setInitialFileName("config.json");
            File f = fc.showSaveDialog(st);
            if (f != null)
                try {
                    saveTo(f.toPath());
                } catch (Exception e) {
                    alert(e.getMessage());
                }
        });
        Button bImp = new Button("JSON読み込み…");
        bImp.setOnAction(a -> {
            File f = new FileChooser().showOpenDialog(st);
            if (f == null)
                return;
            try {
                root.children = Config.load(f.toPath()).items;
                changed();
                installBarDrop();
            } catch (Exception e) {
                alert("読み込み失敗: " + e.getMessage());
            }
        });

        HBox row1 = new HBox(6, bNew, bRen, bTarget, bDel, bUp, bDown, bMove);
        HBox row2 = new HBox(6, bExp, bImp);
        VBox box = new VBox(8, row1, tv, row2);
        box.setPadding(new javafx.geometry.Insets(10));
        VBox.setVgrow(tv, Priority.ALWAYS);
        Scene managerScene = new Scene(box, 680, 460);
        managerScene.getStylesheets().add(stylesheetUrl());
        st.setScene(managerScene);
        registerThemeScene(managerScene);
        st.show();
        applyNativeTitleBarTheme(st, darkTheme);
    }

    private void installBarDrop() {
        installDrop(bar, root.children);
    }

    private TreeItem<Entry> buildTree(Entry e) {
        TreeItem<Entry> t = new TreeItem<>(e);
        t.setExpanded(true);
        for (Entry c : e.children)
            t.getChildren().add(buildTree(c));
        return t;
    }

    private void installManagerDrop(TreeCell<Entry> cell, TreeView<Entry> tv, Entry target) {
        cell.setOnDragOver(ev -> {
            if (ev.getDragboard().hasContent(ENTRY_DRAG_FORMAT))
                ev.acceptTransferModes(TransferMode.MOVE);
            ev.consume();
        });
        cell.setOnDragDropped(ev -> {
            Dragboard db = ev.getDragboard();
            Entry source = draggedEntry != null
                    ? draggedEntry
                    : dragEntryFrom(db);
            boolean ok = false;
            if (source != null && source != target) {
                if (target.isFolder()) {
                    if (ev.getY() < cell.getHeight() * 0.25) {
                        ok = moveEntryBeforeOrAfter(source, target, false);
                    } else if (ev.getY() > cell.getHeight() * 0.75) {
                        ok = moveEntryBeforeOrAfter(source, target, true);
                    } else {
                        ok = moveEntryToList(source, target.children);
                    }
                } else {
                    ok = moveEntryBeforeOrAfter(source, target, ev.getY() >= cell.getHeight() / 2);
                }
            }
            ev.setDropCompleted(ok);
            ev.consume();
            if (ok)
                changed();
        });
    }

    private boolean moveEntryBeforeOrAfter(Entry source, Entry target, boolean after) {
        if (isDescendant(source, target))
            return false;
        List<Entry> targetList = findParentList(target);
        if (targetList == null)
            return false;
        if (!removeEntry(source))
            return false;
        int targetIndex = targetList.indexOf(target);
        if (targetIndex < 0)
            return false;
        targetList.add(targetIndex + (after ? 1 : 0), source);
        return true;
    }

    private List<Entry> findParentList(Entry target) {
        if (root.children.contains(target))
            return root.children;
        return findParentList(root, target);
    }

    private List<Entry> findParentList(Entry parent, Entry target) {
        for (Entry child : parent.children) {
            if (child.children.contains(target))
                return child.children;
            List<Entry> found = findParentList(child, target);
            if (found != null)
                return found;
        }
        return null;
    }

    private List<Entry> parentList(TreeItem<Entry> s) {
        return s.getParent().getValue().children;
    }

    private void move(TreeView<Entry> tv, int delta) {
        TreeItem<Entry> s = tv.getSelectionModel().getSelectedItem();
        if (s == null)
            return;
        List<Entry> list = parentList(s);
        int i = list.indexOf(s.getValue()), j = i + delta;
        if (j < 0 || j >= list.size())
            return;
        Collections.swap(list, i, j);
        changed();
    }

    private void moveToFolder(TreeView<Entry> tv) {
        TreeItem<Entry> s = tv.getSelectionModel().getSelectedItem();
        if (s == null)
            return;
        Map<String, List<Entry>> dest = new LinkedHashMap<>();
        dest.put("(トップ)", root.children);
        collectFolders(root, "", dest, s.getValue());
        ChoiceDialog<String> d = new ChoiceDialog<>("(トップ)", dest.keySet());
        d.setHeaderText("移動先");
        keepDialogOnTop(d);
        d.showAndWait().ifPresent(k -> {
            List<Entry> to = dest.get(k);
            parentList(s).remove(s.getValue());
            to.add(s.getValue());
            changed();
        });
    }

    private void collectFolders(Entry e, String prefix, Map<String, List<Entry>> out, Entry exclude) {
        for (Entry c : e.children) {
            if (!c.isFolder() || c == exclude)
                continue;
            String path = prefix + "/" + c.name;
            out.put(path, c.children);
            collectFolders(c, path, out, exclude);
        }
    }

    /**
     * Starts the JavaFX application.
     *
     * @param args command-line arguments passed to the JavaFX runtime
     */
    public static void main(String[] args) {
        launch(args);
    }
}
