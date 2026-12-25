package jp.launcher;

import java.util.function.BooleanSupplier;
import javafx.animation.PauseTransition;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;

/** Restores, adjusts, and persists the launcher window geometry. */
final class WindowGeometryController {
    private final Stage stage;
    private final FlowPane bar;
    private final BooleanSupplier verticalOrientation;
    private final Runnable saveWindowState;
    private PauseTransition saveDelay;
    private boolean manualResize;
    private boolean widthManuallyResized;
    private boolean heightManuallyResized;
    private ResizeEdge resizeEdge;
    private double resizeStartX;
    private double resizeStartY;
    private double resizeStartStageX;
    private double resizeStartStageY;
    private double resizeStartWidth;
    private double resizeStartHeight;

    WindowGeometryController(Stage stage, FlowPane bar, BooleanSupplier verticalOrientation, Runnable saveWindowState) {
        this.stage = stage;
        this.bar = bar;
        this.verticalOrientation = verticalOrientation;
        this.saveWindowState = saveWindowState;
    }

    void restore(Config config) {
        double maxWidth = Screen.getScreens().stream()
                .mapToDouble(screen -> screen.getVisualBounds().getWidth()).max().orElse(900);
        double maxHeight = Screen.getScreens().stream()
                .mapToDouble(screen -> screen.getVisualBounds().getHeight()).max().orElse(600);
        boolean hasWidth = config.windowWidth != null && Double.isFinite(config.windowWidth);
        boolean hasHeight = config.windowHeight != null && Double.isFinite(config.windowHeight);
        widthManuallyResized = hasWidth;
        heightManuallyResized = hasHeight;
        boolean vertical = verticalOrientation.getAsBoolean();
        double defaultWidth = vertical ? 240 : 900;
        double minWidth = vertical ? 1 : 240;
        double width = hasWidth ? Math.max(minWidth, Math.min(config.windowWidth, maxWidth)) : defaultWidth;
        double height = hasHeight
                ? Math.max(30, Math.min(config.windowHeight, maxHeight))
                : Math.max(30, stage.getHeight());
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

    void resizeToContent() {
        if (manualResize || !stage.isShowing() || bar.getScene() == null)
            return;
        bar.applyCss();
        bar.layout();
        if (verticalOrientation.getAsBoolean()) {
            double height = bar.getHeight();
            if (height <= 0)
                return;
            double contentWidth = bar.prefWidth(height);
            double windowInsets = stage.getWidth() - bar.getScene().getWidth();
            double requiredWidth = Math.ceil(contentWidth + windowInsets);
            if (!widthManuallyResized && Math.abs(stage.getWidth() - requiredWidth) > 1)
                stage.setWidth(requiredWidth);
            return;
        }
        double width = bar.getWidth();
        if (width <= 0)
            return;
        double contentHeight = bar.prefHeight(width);
        double windowInsets = stage.getHeight() - bar.getScene().getHeight();
        double requiredHeight = Math.ceil(contentHeight + windowInsets);
        if (!heightManuallyResized && Math.abs(stage.getHeight() - requiredHeight) > 1)
            stage.setHeight(requiredHeight);
    }

    void installResizing(Scene scene) {
        scene.setOnMouseMoved(event -> {
            if (!manualResize)
                scene.setCursor(resizeCursor(resizeEdgeAt(scene, event)));
        });
        scene.setOnMouseExited(event -> {
            if (!manualResize)
                scene.setCursor(Cursor.DEFAULT);
        });
        scene.setOnMousePressed(event -> {
            if (!event.isPrimaryButtonDown())
                return;
            resizeEdge = resizeEdgeAt(scene, event);
            if (resizeEdge == ResizeEdge.NONE)
                return;
            manualResize = true;
            resizeStartX = event.getScreenX();
            resizeStartY = event.getScreenY();
            resizeStartStageX = stage.getX();
            resizeStartStageY = stage.getY();
            resizeStartWidth = stage.getWidth();
            resizeStartHeight = stage.getHeight();
            event.consume();
        });
        scene.setOnMouseDragged(event -> {
            if (!manualResize || resizeEdge == ResizeEdge.NONE)
                return;
            resizeStage(event.getScreenX() - resizeStartX, event.getScreenY() - resizeStartY);
            event.consume();
        });
        scene.setOnMouseReleased(event -> {
            if (!manualResize)
                return;
            manualResize = false;
            resizeEdge = ResizeEdge.NONE;
            scene.setCursor(Cursor.DEFAULT);
            event.consume();
        });
    }

    private void resizeStage(double deltaX, double deltaY) {
        double minimumWidth = verticalOrientation.getAsBoolean() ? 1 : 240;
        double minimumHeight = 30;
        double width = resizeStartWidth;
        double height = resizeStartHeight;
        double x = resizeStartStageX;
        double y = resizeStartStageY;

        if (resizeEdge.left) {
            width = Math.max(minimumWidth, resizeStartWidth - deltaX);
            x = resizeStartStageX + resizeStartWidth - width;
        } else if (resizeEdge.right) {
            width = Math.max(minimumWidth, resizeStartWidth + deltaX);
        }
        if (resizeEdge.top) {
            height = Math.max(minimumHeight, resizeStartHeight - deltaY);
            y = resizeStartStageY + resizeStartHeight - height;
        } else if (resizeEdge.bottom) {
            height = Math.max(minimumHeight, resizeStartHeight + deltaY);
        }

        if (resizeEdge.left || resizeEdge.right)
            widthManuallyResized = true;
        if (resizeEdge.top || resizeEdge.bottom)
            heightManuallyResized = true;
        stage.setX(x);
        stage.setY(y);
        stage.setWidth(width);
        stage.setHeight(height);
    }

    private ResizeEdge resizeEdgeAt(Scene scene, MouseEvent event) {
        double border = 8;
        boolean left = event.getX() <= border;
        boolean right = event.getX() >= scene.getWidth() - border;
        boolean top = event.getY() <= border;
        boolean bottom = event.getY() >= scene.getHeight() - border;
        if (left && top)
            return ResizeEdge.NORTH_WEST;
        if (right && top)
            return ResizeEdge.NORTH_EAST;
        if (left && bottom)
            return ResizeEdge.SOUTH_WEST;
        if (right && bottom)
            return ResizeEdge.SOUTH_EAST;
        if (left)
            return ResizeEdge.WEST;
        if (right)
            return ResizeEdge.EAST;
        if (top)
            return ResizeEdge.NORTH;
        if (bottom)
            return ResizeEdge.SOUTH;
        return ResizeEdge.NONE;
    }

    private Cursor resizeCursor(ResizeEdge edge) {
        return switch (edge) {
            case NORTH -> Cursor.N_RESIZE;
            case SOUTH -> Cursor.S_RESIZE;
            case WEST -> Cursor.W_RESIZE;
            case EAST -> Cursor.E_RESIZE;
            case NORTH_WEST -> Cursor.NW_RESIZE;
            case NORTH_EAST -> Cursor.NE_RESIZE;
            case SOUTH_WEST -> Cursor.SW_RESIZE;
            case SOUTH_EAST -> Cursor.SE_RESIZE;
            default -> Cursor.DEFAULT;
        };
    }

    void resetManualDimensions() {
        widthManuallyResized = false;
        heightManuallyResized = false;
    }

    void installPersistence() {
        saveDelay = new PauseTransition(Duration.millis(400));
        saveDelay.setOnFinished(event -> saveWindowState.run());
        stage.xProperty().addListener((observable, oldValue, newValue) -> scheduleSave());
        stage.yProperty().addListener((observable, oldValue, newValue) -> scheduleSave());
        stage.widthProperty().addListener((observable, oldValue, newValue) -> scheduleSave());
        stage.heightProperty().addListener((observable, oldValue, newValue) -> scheduleSave());
        stage.setOnCloseRequest(event -> {
            saveDelay.stop();
            saveWindowState.run();
        });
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

    private void scheduleSave() {
        if (stage.isShowing())
            saveDelay.playFromStart();
    }

    private enum ResizeEdge {
        NONE(false, false, false, false),
        NORTH(false, false, true, false),
        SOUTH(false, false, false, true),
        WEST(true, false, false, false),
        EAST(false, true, false, false),
        NORTH_WEST(true, false, true, false),
        NORTH_EAST(false, true, true, false),
        SOUTH_WEST(true, false, false, true),
        SOUTH_EAST(false, true, false, true);

        final boolean left;
        final boolean right;
        final boolean top;
        final boolean bottom;

        ResizeEdge(boolean left, boolean right, boolean top, boolean bottom) {
            this.left = left;
            this.right = right;
            this.top = top;
            this.bottom = bottom;
        }
    }
}
