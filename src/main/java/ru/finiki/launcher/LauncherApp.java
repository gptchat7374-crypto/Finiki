package ru.finiki.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LauncherApp extends Application {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private TextField manifestUrl;
    private TextField installPath;
    private Label status;
    private Label version;
    private TextArea log;
    private Button checkButton;
    private Button installButton;
    private UpdateService.UpdatePlan currentPlan;

    @Override
    public void start(Stage stage) {
        stage.setTitle("FINIKI Launcher");
        stage.setMinWidth(680);
        stage.setMinHeight(520);

        manifestUrl = new TextField("http://localhost:8000/manifest.json");
        installPath = new TextField(Path.of(System.getProperty("user.home"), "FINIKI").toString());

        Button browse = new Button("Обзор");
        browse.setOnAction(event -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Папка клиента FINIKI");
            var selected = chooser.showDialog(stage);
            if (selected != null) installPath.setText(selected.toPath().toString());
        });

        HBox pathRow = new HBox(8, installPath, browse);
        HBox.setHgrow(installPath, Priority.ALWAYS);

        version = new Label("Сборка: не проверена");
        version.setStyle("-fx-font-size: 17px; -fx-font-weight: bold; -fx-text-fill: #55ff55;");

        status = new Label("Клинок в ножнах. Проверь наличие обновлений.");
        status.setWrapText(true);

        log = new TextArea();
        log.setEditable(false);
        log.setWrapText(true);
        log.setPromptText("Здесь появятся сведения о проверке и установке.");

        checkButton = new Button("Проверить обновления");
        installButton = new Button("Установить обновление");
        installButton.setDisable(true);

        checkButton.setOnAction(event -> checkUpdates());
        installButton.setOnAction(event -> installUpdates());

        HBox actions = new HBox(10, checkButton, installButton);

        VBox content = new VBox(14,
                heading(),
                new Separator(),
                new Label("Адрес манифеста обновлений"),
                manifestUrl,
                new Label("Папка игрового клиента"),
                pathRow,
                version,
                status,
                actions,
                new Label("Журнал"),
                log
        );
        content.setPadding(new Insets(22));
        VBox.setVgrow(log, Priority.ALWAYS);

        Scene scene = new Scene(content, 760, 560);
        scene.getRoot().setStyle("-fx-background-color: #101810; -fx-text-fill: #e8f5e9;");
        content.getChildren().forEach(node -> {
            if (node instanceof Label label) label.setStyle(label.getStyle() + "; -fx-text-fill: #e8f5e9;");
            if (node instanceof TextField field) field.setStyle("-fx-control-inner-background: #1c2a1e; -fx-text-fill: white;");
        });
        log.setStyle("-fx-control-inner-background: #0b120c; -fx-text-fill: #b7e4c7;");
        checkButton.setStyle(buttonStyle());
        installButton.setStyle(buttonStyle());

        stage.setScene(scene);
        stage.show();
    }

    private VBox heading() {
        Label title = new Label("FINIKI");
        title.setStyle("-fx-font-size: 30px; -fx-font-weight: bold; -fx-text-fill: #55ff55;");
        Label subtitle = new Label("Система обновления игрового клиента");
        subtitle.setStyle("-fx-text-fill: #a5c9aa;");
        return new VBox(3, title, subtitle);
    }

    private String buttonStyle() {
        return "-fx-background-color: #145a32; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 10 16 10 16;";
    }

    private void checkUpdates() {
        String url = manifestUrl.getText().trim();
        String directory = installPath.getText().trim();
        if (url.isEmpty() || directory.isEmpty()) {
            status.setText("Укажи адрес манифеста и папку клиента.");
            return;
        }

        setBusy(true);
        currentPlan = null;
        installButton.setDisable(true);
        appendLog("Запрашиваем манифест: " + url);

        executor.submit(() -> {
            try {
                UpdateService service = new UpdateService(gson);
                UpdateService.UpdatePlan plan = service.check(url, Path.of(directory));
                Platform.runLater(() -> {
                    currentPlan = plan;
                    version.setText("Сборка: " + plan.manifest().version());
                    status.setText(plan.hasChanges()
                            ? "Найдены изменения. Требуется обновление."
                            : "Клиент соответствует манифесту.");
                    appendLog("Версия сервера: " + plan.manifest().version());
                    appendLog("Скачать/заменить: " + plan.downloads().size());
                    appendLog("Удалить устаревшие: " + plan.deletions().size());
                    appendLog("Без изменений: " + plan.unchanged());
                    installButton.setDisable(!plan.hasChanges());
                    setBusy(false);
                });
            } catch (Exception exception) {
                Platform.runLater(() -> {
                    status.setText("Проверка не выполнена: " + exception.getMessage());
                    appendLog("ОШИБКА: " + exception);
                    setBusy(false);
                });
            }
        });
    }

    private void installUpdates() {
        if (currentPlan == null || !currentPlan.hasChanges()) return;
        setBusy(true);
        installButton.setDisable(true);
        appendLog("Начинаем установку. Существующие файлы будут сохранены в резервной копии.");

        executor.submit(() -> {
            try {
                UpdateService service = new UpdateService(gson);
                service.apply(currentPlan, message -> Platform.runLater(() -> appendLog(message)));
                Platform.runLater(() -> {
                    status.setText("Клиент FINIKI обновлён. Можно запускать игру.");
                    appendLog("Обновление завершено.");
                    currentPlan = null;
                    setBusy(false);
                });
            } catch (Exception exception) {
                Platform.runLater(() -> {
                    status.setText("Установка остановлена: " + exception.getMessage());
                    appendLog("ОШИБКА: " + exception);
                    setBusy(false);
                    checkUpdates();
                });
            }
        });
    }

    private void appendLog(String message) {
        log.appendText(message + System.lineSeparator());
    }

    private void setBusy(boolean busy) {
        checkButton.setDisable(busy);
        if (busy) installButton.setDisable(true);
    }

    @Override
    public void stop() {
        executor.shutdownNow();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
