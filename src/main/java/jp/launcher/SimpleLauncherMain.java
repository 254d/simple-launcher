package jp.launcher;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import javafx.application.Application;

/**
 * Entry point that starts the JavaFX application without extending Application.
 */
public final class SimpleLauncherMain {
    private SimpleLauncherMain() {
    }

    public static void main(String[] args) throws IOException {
        Path lockPath = Config.DEFAULT_PATH.resolveSibling("launcher.lock");
        Files.createDirectories(lockPath.getParent());

        try (FileChannel channel = FileChannel.open(
                lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            try (FileLock lock = channel.tryLock()) {
                if (lock == null)
                    return;
                Application.launch(SimpleLauncherApp.class, args);
            } catch (OverlappingFileLockException e) {
                return;
            }
        }
    }
}
