package ru.finiki.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LauncherApp extends Application {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_DIRECTORY = Path.of(
            System.getenv().getOrDefault("APPDATA", System.getProperty("user.home")), "FINIKI");
    private static final Path CONFIG_FILE = CONFIG_DIRECTORY.resolve("launcher.json");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LauncherConfig config;
    private TextField manifestUrlField;
    private TextField installPathField;
    private Label statusLabel;
    private Label versionLabel;
    private Label profileLabel;
    private TextArea logArea;
    private Button checkButton;
    private Button installButton;
    private UpdateService.UpdatePlan currentPlan;

    @Override
    public void start(Stage stage) {
        config = loadConfig();
        setWindowIcon(stage);
        stage.setTitle("FINIKI Launcher");
        stage.setMinWidth(760);
        stage.setMinHeight(620);

        StackPane preparing = new StackPane(new Label("Подготовка профиля FINIKI…"));
        preparing.setStyle("-fx-background-color: #0c140f; -fx-padding: 32px;");
        Scene preparingScene = new Scene(preparing, 900, 690);
        stage.setScene(preparingScene);
        stage.show();

        if (!isProfileComplete(config.profile)) {
            Optional<PlayerProfile> profile = showProfileEditor(stage, true);
            if (profile.isEmpty()) {
                stage.close();
                return;
            }
            config.profile = profile.get();
            saveConfig();
        }

        stage.setScene(createMainScene(stage));
        stage.setOnCloseRequest(event -> saveCurrentSettings());
    }

    private Scene createMainScene(Stage stage) {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("app-root");

        HBox header = createHeader(stage);
        VBox center = new VBox(18);
        center.setPadding(new Insets(22, 28, 18, 28));
        center.getChildren().addAll(createClientCard(stage), createLogCard());
        VBox.setVgrow(center.getChildren().get(1), Priority.ALWAYS);

        Label footer = new Label("FINIKI • Minecraft 1.20.1 • Forge 47.x • Клиентская служба");
        footer.getStyleClass().add("footer-label");
        BorderPane.setMargin(footer, new Insets(0, 28, 16, 28));

        root.setTop(header);
        root.setCenter(center);
        root.setBottom(footer);

        Scene scene = new Scene(root, 900, 690);
        InputStream css = getClass().getResourceAsStream("/ru/finiki/launcher/launcher.css");
        if (css != null) {
            try {
                css.close();
                scene.getStylesheets().add(getClass().getResource("/ru/finiki/launcher/launcher.css").toExternalForm());
            } catch (IOException ignored) {
                // Таблица стилей необязательна для запуска.
            }
        }
        return scene;
    }

    private HBox createHeader(Stage stage) {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(22, 28, 22, 28));
        header.getStyleClass().add("header-panel");

        ImageView logo = new ImageView();
        try (InputStream icon = getClass().getResourceAsStream("/ru/finiki/launcher/finiki.png")) {
            if (icon != null) {
                logo.setImage(new Image(icon));
                logo.setFitWidth(82);
                logo.setFitHeight(82);
                logo.setPreserveRatio(true);
                logo.setSmooth(true);
            }
        } catch (IOException ignored) {
            // Лаунчер работает и без изображения.
        }

        VBox brand = new VBox(4);
        Label title = new Label("FINIKI");
        title.getStyleClass().add("brand-title");
        Label subtitle = new Label("ХРАНИТЕЛЬ КЛИЕНТСКОЙ СБОРКИ");
        subtitle.getStyleClass().add("brand-subtitle");
        brand.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        VBox player = new VBox(5);
        player.setAlignment(Pos.CENTER_RIGHT);
        profileLabel = new Label(profileDisplayName());
        profileLabel.getStyleClass().add("profile-name");
        Button editProfile = new Button("Профиль");
        editProfile.getStyleClass().add("secondary-button");
        editProfile.setOnAction(event -> showEditProfile(stage));
        player.getChildren().addAll(profileLabel, editProfile);

        header.getChildren().addAll(logo, brand, spacer, player);
        return header;
    }

    private VBox createClientCard(Stage stage) {
        VBox card = new VBox(14);
        card.getStyleClass().add("surface-card");

        Label sectionTitle = new Label("Клиент FINIKI");
        sectionTitle.getStyleClass().add("section-title");
        Label sectionHint = new Label("Укажи папку клиента и адрес манифеста, опубликованного администрацией.");
        sectionHint.getStyleClass().add("muted-text");
        sectionHint.setWrapText(true);

        Label folderLabel = new Label("ПАПКА ИГРОВОГО КЛИЕНТА");
        folderLabel.getStyleClass().add("field-label");
        installPathField = new TextField(config.installPath);
        installPathField.setPromptText("Например: C:\\Games\\FINIKI");
        Button browseButton = new Button("Выбрать папку…");
        browseButton.getStyleClass().add("secondary-button");
        browseButton.setOnAction(event -> chooseInstallDirectory(stage));
        HBox folderRow = new HBox(9, installPathField, browseButton);
        folderRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(installPathField, Priority.ALWAYS);

        Button openFolderButton = new Button("Открыть папку");
        openFolderButton.getStyleClass().add("text-button");
        openFolderButton.setOnAction(event -> openInstallDirectory());

        Label manifestLabel = new Label("АДРЕС МАНИФЕСТА ОБНОВЛЕНИЙ");
        manifestLabel.getStyleClass().add("field-label");
        manifestUrlField = new TextField(config.manifestUrl);
        manifestUrlField.setPromptText("HTTPS-адрес манифеста FINIKI");

        HBox infoRow = new HBox(12);
        infoRow.setAlignment(Pos.CENTER_LEFT);
        versionLabel = new Label("Сборка: не проверена");
        versionLabel.getStyleClass().add("version-label");
        Region infoSpacer = new Region();
        HBox.setHgrow(infoSpacer, Priority.ALWAYS);
        infoRow.getChildren().addAll(versionLabel, infoSpacer, openFolderButton);

        statusLabel = new Label("Печать клиента ожидает проверки.");
        statusLabel.getStyleClass().add("status-label");
        statusLabel.setWrapText(true);

        checkButton = new Button("Проверить обновления");
        checkButton.getStyleClass().add("primary-button");
        installButton = new Button("Установить обновления");
        installButton.getStyleClass().add("secondary-button");
        installButton.setDisable(true);
        checkButton.setOnAction(event -> checkUpdates());
        installButton.setOnAction(event -> installUpdates());
        HBox actions = new HBox(10, checkButton, installButton);

        Label privacy = new Label("Имя, фамилия и игровой ник хранятся только на этом компьютере. Этот прототип не отправляет профиль на сервер.");
        privacy.getStyleClass().add("privacy-note");
        privacy.setWrapText(true);

        card.getChildren().addAll(sectionTitle, sectionHint, folderLabel, folderRow,
                manifestLabel, manifestUrlField, infoRow, statusLabel, actions, privacy);
        return card;
    }

    private VBox createLogCard() {
        VBox card = new VBox(10);
        card.getStyleClass().add("surface-card");
        Label title = new Label("Журнал действий");
        title.getStyleClass().add("section-title");
        logArea = new TextArea();
        logArea.setEditable(false);
        logArea.setWrapText(true);
        logArea.setPromptText("Здесь появятся результаты проверки и установки обновлений.");
        logArea.getStyleClass().add("log-area");
        VBox.setVgrow(logArea, Priority.ALWAYS);
        card.getChildren().addAll(title, logArea);
        return card;
    }

    private Optional<PlayerProfile> showProfileEditor(Stage owner, boolean required) {
        Dialog<PlayerProfile> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle(required ? "Первоначальная настройка FINIKI" : "Профиль игрока");
        dialog.setHeaderText(required ? "Представься перед вступлением в строй" : "Изменение профиля");
        dialog.getDialogPane().getStyleClass().add("profile-dialog");
        var dialogCss = getClass().getResource("/ru/finiki/launcher/launcher.css");
        if (dialogCss != null) dialog.getDialogPane().getStylesheets().add(dialogCss.toExternalForm());

        TextField firstName = new TextField(value(config.profile.firstName));
        firstName.setPromptText("Имя");
        TextField lastName = new TextField(value(config.profile.lastName));
        lastName.setPromptText("Фамилия");
        TextField nickname = new TextField(value(config.profile.nickname));
        nickname.setPromptText("Игровой ник");
        TextField discord = new TextField(value(config.profile.discord));
        discord.setPromptText("Discord (необязательно)");

        VBox fields = new VBox(9,
                field("Имя", firstName),
                field("Фамилия", lastName),
                field("Игровой ник", nickname),
                field("Discord", discord));
        Label note = new Label("Поля профиля сохраняются локально в %APPDATA%\\FINIKI. Сейчас они никуда не отправляются.");
        note.getStyleClass().add("privacy-note");
        note.setWrapText(true);
        VBox body = new VBox(14, fields, note);
        body.setPadding(new Insets(12, 4, 4, 4));
        dialog.getDialogPane().setContent(body);

        ButtonType saveType = new ButtonType("Сохранить профиль", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().add(saveType);
        if (!required) dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);

        Node saveButton = dialog.getDialogPane().lookupButton(saveType);
        Runnable validate = () -> saveButton.setDisable(firstName.getText().isBlank()
                || lastName.getText().isBlank() || nickname.getText().isBlank());
        firstName.textProperty().addListener((observable, oldValue, newValue) -> validate.run());
        lastName.textProperty().addListener((observable, oldValue, newValue) -> validate.run());
        nickname.textProperty().addListener((observable, oldValue, newValue) -> validate.run());
        validate.run();

        dialog.setResultConverter(button -> button == saveType
                ? new PlayerProfile(clean(firstName.getText()), clean(lastName.getText()),
                clean(nickname.getText()), clean(discord.getText()))
                : null);
        return dialog.showAndWait();
    }

    private VBox field(String labelText, TextField input) {
        Label label = new Label(labelText.toUpperCase());
        label.getStyleClass().add("field-label");
        return new VBox(5, label, input);
    }

    private void showEditProfile(Stage owner) {
        Optional<PlayerProfile> edited = showProfileEditor(owner, false);
        edited.ifPresent(profile -> {
            config.profile = profile;
            saveConfig();
            profileLabel.setText(profileDisplayName());
            appendLog("Профиль игрока сохранён на этом компьютере.");
        });
    }

    private void chooseInstallDirectory(Stage stage) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Выбор папки клиента FINIKI");
        Path current = Path.of(installPathField.getText().isBlank()
                ? defaultInstallPath() : installPathField.getText()).toAbsolutePath().normalize();
        Path initial = current;
        while (initial != null && !Files.isDirectory(initial)) initial = initial.getParent();
        if (initial != null) chooser.setInitialDirectory(initial.toFile());
        var selected = chooser.showDialog(stage);
        if (selected != null) {
            installPathField.setText(selected.toPath().toString());
            saveCurrentSettings();
        }
    }

    private void openInstallDirectory() {
        try {
            Path path = Path.of(installPathField.getText()).toAbsolutePath().normalize();
            Files.createDirectories(path);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(path.toFile());
            else statusLabel.setText("Проводник недоступен в этой среде.");
        } catch (Exception exception) {
            statusLabel.setText("Не удалось открыть папку: " + exception.getMessage());
        }
    }

    private void checkUpdates() {
        saveCurrentSettings();
        String url = manifestUrlField.getText().trim();
        String directory = installPathField.getText().trim();
        if (url.isEmpty()) {
            statusLabel.setText("Адрес манифеста ещё не настроен. Получи его у администрации FINIKI.");
            return;
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            statusLabel.setText("Адрес манифеста должен начинаться с HTTPS:// или HTTP://.");
            return;
        }
        if (directory.isEmpty()) {
            statusLabel.setText("Выбери папку игрового клиента.");
            return;
        }

        setBusy(true);
        currentPlan = null;
        installButton.setDisable(true);
        appendLog("Запрашиваем манифест обновлений.");

        executor.submit(() -> {
            try {
                UpdateService service = new UpdateService(GSON);
                UpdateService.UpdatePlan plan = service.check(url, Path.of(directory));
                Platform.runLater(() -> {
                    currentPlan = plan;
                    versionLabel.setText("Сборка: " + plan.manifest().version());
                    statusLabel.setText(plan.hasChanges()
                            ? "Обнаружены изменения клиентской сборки. Требуется обновление."
                            : "Клиент соответствует опубликованному манифесту.");
                    appendLog("Версия сборки: " + plan.manifest().version());
                    appendLog("Загрузить или заменить: " + plan.downloads().size());
                    appendLog("Удалить устаревшие управляемые файлы: " + plan.deletions().size());
                    appendLog("Без изменений: " + plan.unchanged());
                    installButton.setDisable(!plan.hasChanges());
                    setBusy(false);
                });
            } catch (Exception exception) {
                Platform.runLater(() -> {
                    statusLabel.setText("Проверка не выполнена: " + exception.getMessage());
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
        appendLog("Начата установка. Изменяемые файлы сохраняются в резервной копии.");

        executor.submit(() -> {
            try {
                UpdateService service = new UpdateService(GSON);
                service.apply(currentPlan, message -> Platform.runLater(() -> appendLog(message)));
                Platform.runLater(() -> {
                    statusLabel.setText("Клиентская сборка обновлена. Можно закрыть лаунчер.");
                    appendLog("Обновление завершено.");
                    currentPlan = null;
                    setBusy(false);
                });
            } catch (Exception exception) {
                Platform.runLater(() -> {
                    statusLabel.setText("Установка остановлена: " + exception.getMessage());
                    appendLog("ОШИБКА: " + exception);
                    setBusy(false);
                });
            }
        });
    }

    private LauncherConfig loadConfig() {
        try {
            if (Files.isRegularFile(CONFIG_FILE)) {
                LauncherConfig loaded = GSON.fromJson(Files.readString(CONFIG_FILE), LauncherConfig.class);
                if (loaded != null) {
                    if (loaded.profile == null) loaded.profile = new PlayerProfile();
                    if (loaded.installPath == null || loaded.installPath.isBlank()) loaded.installPath = defaultInstallPath();
                    if (loaded.manifestUrl == null) loaded.manifestUrl = "";
                    return loaded;
                }
            }
        } catch (Exception ignored) {
            // При повреждённой настройке создаём чистый профиль.
        }
        return new LauncherConfig();
    }

    private void saveCurrentSettings() {
        if (installPathField != null) config.installPath = installPathField.getText().trim();
        if (manifestUrlField != null) config.manifestUrl = manifestUrlField.getText().trim();
        saveConfig();
    }

    private void saveConfig() {
        try {
            Files.createDirectories(CONFIG_DIRECTORY);
            Files.writeString(CONFIG_FILE, GSON.toJson(config));
        } catch (IOException exception) {
            if (statusLabel != null) statusLabel.setText("Не удалось сохранить настройки: " + exception.getMessage());
        }
    }

    private void setWindowIcon(Stage stage) {
        try (InputStream icon = getClass().getResourceAsStream("/ru/finiki/launcher/finiki.png")) {
            if (icon != null) stage.getIcons().add(new Image(icon));
        } catch (IOException ignored) {
            // Значок окна необязателен.
        }
    }

    private String profileDisplayName() {
        if (config.profile == null) return "Игрок FINIKI";
        return config.profile.nickname == null || config.profile.nickname.isBlank()
                ? config.profile.firstName + " " + config.profile.lastName
                : config.profile.nickname;
    }

    private boolean isProfileComplete(PlayerProfile profile) {
        return profile != null && notBlank(profile.firstName) && notBlank(profile.lastName) && notBlank(profile.nickname);
    }

    private String defaultInstallPath() {
        return Path.of(System.getProperty("user.home"), "FINIKI", "client").toString();
    }

    private String value(String text) { return text == null ? "" : text; }
    private String clean(String text) { return text == null ? "" : text.trim(); }
    private boolean notBlank(String text) { return text != null && !text.isBlank(); }

    private void appendLog(String message) {
        if (logArea != null) logArea.appendText(message + System.lineSeparator());
    }

    private void setBusy(boolean busy) {
        checkButton.setDisable(busy);
        if (busy) installButton.setDisable(true);
    }

    @Override
    public void stop() {
        executor.shutdownNow();
        if (config != null) saveConfig();
    }

    public static void main(String[] args) {
        launch(args);
    }

    private static final class LauncherConfig {
        private String manifestUrl = "";
        private String installPath = Path.of(System.getProperty("user.home"), "FINIKI", "client").toString();
        private PlayerProfile profile = new PlayerProfile();
    }

    private static final class PlayerProfile {
        private String firstName = "";
        private String lastName = "";
        private String nickname = "";
        private String discord = "";

        private PlayerProfile() { }
        private PlayerProfile(String firstName, String lastName, String nickname, String discord) {
            this.firstName = firstName;
            this.lastName = lastName;
            this.nickname = nickname;
            this.discord = discord;
        }
    }
}
