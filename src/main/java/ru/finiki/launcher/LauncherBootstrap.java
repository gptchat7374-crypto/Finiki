package ru.finiki.launcher;

import javafx.application.Application;

import javax.swing.JOptionPane;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;

public final class LauncherBootstrap {
    private LauncherBootstrap() {
    }

    public static void main(String[] args) {
        try {
            Application.launch(LauncherApp.class, args);
        } catch (Throwable error) {
            reportStartupError(error);
        }
    }

    private static void reportStartupError(Throwable error) {
        Path log = Path.of(System.getenv().getOrDefault("APPDATA", System.getProperty("user.home")),
                "FINIKI", "launcher.log");
        StringWriter trace = new StringWriter();
        error.printStackTrace(new PrintWriter(trace));
        String report = "[" + LocalDateTime.now() + "] Ошибка запуска JavaFX:" + System.lineSeparator()
                + trace + System.lineSeparator();
        try {
            Files.createDirectories(log.getParent());
            Files.writeString(log, report, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // Ошибка журнала не должна скрывать исходную ошибку запуска.
        }
        try {
            JOptionPane.showMessageDialog(null,
                    "Не удалось запустить FINIKI Launcher.\n\n" + error.getClass().getSimpleName()
                            + ": " + String.valueOf(error.getMessage()) + "\n\nЖурнал: " + log,
                    "FINIKI Launcher — ошибка запуска",
                    JOptionPane.ERROR_MESSAGE);
        } catch (Throwable ignored) {
            // Сообщение может быть недоступно при отсутствии графической среды.
        }
    }
}
