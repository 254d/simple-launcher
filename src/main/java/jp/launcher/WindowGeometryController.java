package jp.launcher;

import java.util.function.BooleanSupplier;
import javafx.animation.PauseTransition;
import javafx.geometry.Rectangle2D;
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
        boolean vertical = verticalOrientation.getAsBoolean();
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

    void resizeToContent() {
        if (!stage.isShowing() || bar.getScene() == null)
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
}
