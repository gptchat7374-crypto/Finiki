package ru.finiki.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.awt.Desktop;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LauncherApp extends Application {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DATA_DIRECTORY = Path.of(
            System.getenv().getOrDefault("APPDATA", System.getProperty("user.home")), "FINIKI");
    private static final Path CONFIG_FILE = DATA_DIRECTORY.resolve("launcher.json");
    private static final Path LOG_FILE = DATA_DIRECTORY.resolve("launcher.log");
    private static final String VERSION_LABEL = "FINIKI • Minecraft 1.20.1 • Forge 47.x";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LauncherConfig config;

    private ComboBox<String> versionBox;
    private TextField gameDirectoryField;
    private TextField manifestUrlField;
    private Slider memorySlider;
    private Label memoryValueLabel;
    private ComboBox<String> resolutionBox;
    private CheckBox fullscreenCheck;
    private TextField firstNameField;
    private TextField lastNameField;
    private TextField nicknameField;
    private TextField discordField;
    private Label profileStatusLabel;
    private Label headerProfileName;
    private Label statusLabel;
    private Label versionStatusLabel;
    private TextArea logArea;
    private Button checkButton;
    private Button installButton;
    private SkinPreviewCanvas skinPreview;
    private UpdateService.UpdatePlan currentPlan;

    @Override
    public void start(Stage stage) {
        installExceptionHandlers();
        try {
            config = loadConfig();
            setWindowIcon(stage);
            stage.setTitle("FINIKI Launcher");
            stage.setMinWidth(980);
            stage.setMinHeight(680);
            stage.setWidth(1160);
            stage.setHeight(790);
            stage.setScene(createMainScene(stage));
            stage.setOnCloseRequest(event -> saveCurrentSettings());
            stage.show();
            log("FINIKI Launcher 1.0.2 запущен.");
            if (!profileComplete()) {
                statusLabel.setText("Заполни профиль справа, затем можно будет продолжить настройку клиента.");
            }
        } catch (Throwable error) {
            logException("Ошибка запуска лаунчера", error);
            showFatalError(error);
        }
    }

    private Scene createMainScene(Stage stage) {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("app-root");
        root.setTop(createHeader());

        VBox leftColumn = new VBox(16, createVersionCard(stage), createSettingsCard(stage), createUpdateCard());
        leftColumn.setFillWidth(true);
        HBox.setHgrow(leftColumn, Priority.ALWAYS);

        VBox rightColumn = new VBox(16, createCharacterCard(stage), createProfileCard());
        rightColumn.setPrefWidth(370);
        rightColumn.setMinWidth(340);
        rightColumn.setMaxWidth(410);

        HBox columns = new HBox(18, leftColumn, rightColumn);
        columns.setPadding(new Insets(22, 26, 18, 26));
        ScrollPane scroll = new ScrollPane(columns);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("main-scroll");
        root.setCenter(scroll);

        VBox footer = new VBox(7);
        statusLabel = new Label("Печать клиента ожидает проверки.");
        statusLabel.getStyleClass().add("status-label");
        Label footerLabel = new Label("FINIKI • Клиентская служба • Профиль хранится на этом компьютере");
        footerLabel.getStyleClass().add("footer-label");
        footer.setPadding(new Insets(0, 26, 14, 26));
        footer.getChildren().addAll(statusLabel, footerLabel);
        root.setBottom(footer);

        Scene scene = new Scene(root, 1160, 790);
        var css = getClass().getResource("/ru/finiki/launcher/launcher.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
        return scene;
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(18, 28, 18, 28));
        header.getStyleClass().add("header-panel");

        ImageView logo = new ImageView();
        try (InputStream input = getClass().getResourceAsStream("/ru/finiki/launcher/finiki.png")) {
            if (input != null) {
                logo.setImage(new Image(input));
                logo.setFitWidth(70);
                logo.setFitHeight(70);
                logo.setPreserveRatio(true);
                logo.setSmooth(true);
            }
        } catch (Exception error) {
            logException("Не удалось загрузить герб", error);
        }

        VBox brand = new VBox(4);
        Label title = new Label("FINIKI");
        title.getStyleClass().add("brand-title");
        Label subtitle = new Label("СРЕДА ИГРОВОГО КЛИЕНТА");
        subtitle.getStyleClass().add("brand-subtitle");
        brand.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        VBox account = new VBox(4);
        account.setAlignment(Pos.CENTER_RIGHT);
        headerProfileName = new Label(profileDisplayName());
        headerProfileName.getStyleClass().add("profile-name");
        Label accountState = new Label("ЛОКАЛЬНЫЙ ПРОФИЛЬ");
        accountState.getStyleClass().add("account-state");
        account.getChildren().addAll(headerProfileName, accountState);

        header.getChildren().addAll(logo, brand, spacer, account);
        return header;
    }

    private VBox createVersionCard(Stage stage) {
        VBox card = card("Игровая версия", "Выбери установленную сборку FINIKI.");
        Label versionLabel = fieldLabel("ВЕРСИЯ СБОРКИ");
        versionBox = new ComboBox<>();
        versionBox.getItems().setAll(VERSION_LABEL);
        versionBox.setValue(VERSION_LABEL);
        versionBox.setMaxWidth(Double.MAX_VALUE);
        versionBox.valueProperty().addListener((observable, oldValue, newValue) -> {
            config.selectedVersion = newValue;
            saveConfig();
        });

        versionStatusLabel = new Label("Сборка ещё не установлена");
        versionStatusLabel.getStyleClass().add("version-label");
        Label loader = new Label("Загрузчик: Forge 47.x • Minecraft 1.20.1");
        loader.getStyleClass().add("muted-text");

        Button playButton = new Button("ИГРАТЬ");
        playButton.getStyleClass().add("play-button");
        playButton.setMaxWidth(Double.MAX_VALUE);
        playButton.setOnAction(event -> showGameLaunchNotice());

        Button browseGame = new Button("Открыть папку клиента");
        browseGame.getStyleClass().add("text-button");
        browseGame.setOnAction(event -> openGameDirectory());

        card.getChildren().addAll(versionLabel, versionBox, versionStatusLabel, loader, playButton, browseGame);
        return card;
    }

    private VBox createSettingsCard(Stage stage) {
        VBox card = card("Настройки", "Параметры будущего запуска Minecraft.");

        Label memoryLabel = fieldLabel("ВЫДЕЛЕНИЕ ОПЕРАТИВНОЙ ПАМЯТИ");
        memorySlider = new Slider(2, 12, clamp(config.memoryGb, 2, 12));
        memorySlider.setShowTickMarks(true);
        memorySlider.setShowTickLabels(true);
        memorySlider.setMajorTickUnit(2);
        memorySlider.setMinorTickCount(1);
        memorySlider.setSnapToTicks(true);
        memoryValueLabel = new Label(config.memoryGb + " ГБ");
        memoryValueLabel.getStyleClass().add("setting-value");
        memorySlider.valueProperty().addListener((observable, oldValue, newValue) -> {
            config.memoryGb = (int) Math.round(newValue.doubleValue());
            memoryValueLabel.setText(config.memoryGb + " ГБ");
        });
        HBox memoryRow = new HBox(12, memorySlider, memoryValueLabel);
        memoryRow.setAlignment(Pos.CENTER);
        HBox.setHgrow(memorySlider, Priority.ALWAYS);

        Label resolutionLabel = fieldLabel("РАЗРЕШЕНИЕ ИГРЫ");
        resolutionBox = new ComboBox<>();
        resolutionBox.getItems().setAll("Автоматически", "1280 × 720", "1600 × 900", "1920 × 1080", "2560 × 1440");
        resolutionBox.setValue(config.resolution);
        resolutionBox.setMaxWidth(Double.MAX_VALUE);

        fullscreenCheck = new CheckBox("Полноэкранный режим");
        fullscreenCheck.setSelected(config.fullscreen);
        fullscreenCheck.getStyleClass().add("setting-check");

        Label folderLabel = fieldLabel("ПАПКА ИГРОВОГО КЛИЕНТА");
        gameDirectoryField = new TextField(config.gameDirectory);
        gameDirectoryField.setPromptText("Путь к папке клиента");
        Button chooseFolder = new Button("Обзор…");
        chooseFolder.getStyleClass().add("secondary-button");
        chooseFolder.setOnAction(event -> chooseGameDirectory(stage));
        HBox folderRow = new HBox(8, gameDirectoryField, chooseFolder);
        HBox.setHgrow(gameDirectoryField, Priority.ALWAYS);
        folderRow.setAlignment(Pos.CENTER_LEFT);

        Button saveSettings = new Button("Сохранить настройки");
        saveSettings.getStyleClass().add("secondary-button");
        saveSettings.setOnAction(event -> {
            saveCurrentSettings();
            statusLabel.setText("Настройки сохранены на этом компьютере.");
            log("Настройки клиента сохранены.");
        });

        card.getChildren().addAll(memoryLabel, memoryRow, resolutionLabel, resolutionBox,
                fullscreenCheck, folderLabel, folderRow, saveSettings);
        return card;
    }

    private VBox createUpdateCard() {
        VBox card = card("Обновление клиента", "Проверка файлов по манифесту FINIKI.");
        Label manifestLabel = fieldLabel("АДРЕС МАНИФЕСТА");
        manifestUrlField = new TextField(config.manifestUrl);
        manifestUrlField.setPromptText("Адрес предоставит администрация FINIKI");

        checkButton = new Button("Проверить обновления");
        checkButton.getStyleClass().add("secondary-button");
        installButton = new Button("Установить обновление");
        installButton.getStyleClass().add("primary-button");
        installButton.setDisable(true);
        checkButton.setOnAction(event -> checkUpdates());
        installButton.setOnAction(event -> installUpdates());
        HBox actions = new HBox(8, checkButton, installButton);
        actions.setAlignment(Pos.CENTER_LEFT);

        Label note = new Label("До публикации рабочего манифеста проверка обновлений недоступна.");
        note.getStyleClass().add("privacy-note");
        note.setWrapText(true);
        card.getChildren().addAll(manifestLabel, manifestUrlField, actions, note);
        return card;
    }

    private VBox createCharacterCard(Stage stage) {
        VBox card = card("Персонаж", "Предпросмотр локального скина Minecraft.");
        skinPreview = new SkinPreviewCanvas();
        skinPreview.setSkin(loadSkinImage());
        StackPane previewHolder = new StackPane(skinPreview);
        previewHolder.getStyleClass().add("character-preview");
        previewHolder.setAlignment(Pos.CENTER);

        Button changeSkin = new Button("Сменить скин");
        changeSkin.getStyleClass().add("secondary-button");
        changeSkin.setMaxWidth(Double.MAX_VALUE);
        changeSkin.setOnAction(event -> chooseSkin(stage));

        Label skinNote = new Label("PNG 64×64 или 64×32. Скин сохраняется локально; применение к аккаунту Minecraft потребует авторизации.");
        skinNote.getStyleClass().add("privacy-note");
        skinNote.setWrapText(true);
        card.getChildren().addAll(previewHolder, changeSkin, skinNote);
        return card;
    }

    private VBox createProfileCard() {
        VBox card = card("Профиль игрока", "Данные отображения персонажа.");
        firstNameField = new TextField(config.firstName);
        firstNameField.setPromptText("Имя");
        lastNameField = new TextField(config.lastName);
        lastNameField.setPromptText("Фамилия");
        nicknameField = new TextField(config.nickname);
        nicknameField.setPromptText("Игровой ник");
        discordField = new TextField(config.discord);
        discordField.setPromptText("Discord (необязательно)");

        card.getChildren().addAll(field("ИМЯ", firstNameField), field("ФАМИЛИЯ", lastNameField),
                field("ИГРОВОЙ НИК", nicknameField), field("DISCORD", discordField));

        Button saveProfile = new Button("Сохранить профиль");
        saveProfile.getStyleClass().add("primary-button");
        saveProfile.setMaxWidth(Double.MAX_VALUE);
        saveProfile.setOnAction(event -> saveProfile());
        profileStatusLabel = new Label(profileComplete() ? "Профиль сохранён" : "Заполни имя, фамилию и игровой ник");
        profileStatusLabel.getStyleClass().add("profile-status");
        profileStatusLabel.setWrapText(true);
        card.getChildren().addAll(saveProfile, profileStatusLabel);
        return card;
    }

    private void saveProfile() {
        String first = clean(firstNameField.getText());
        String last = clean(lastNameField.getText());
        String nickname = clean(nicknameField.getText());
        if (first.isBlank() || last.isBlank() || nickname.isBlank()) {
            profileStatusLabel.setText("Имя, фамилия и игровой ник обязательны.");
            return;
        }
        config.firstName = first;
        config.lastName = last;
        config.nickname = nickname;
        config.discord = clean(discordField.getText());
        saveConfig();
        profileStatusLabel.setText("Профиль сохранён.");
        if (headerProfileName != null) headerProfileName.setText(profileDisplayName());
        statusLabel.setText("Профиль игрока обновлён.");
        log("Профиль сохранён локально.");
    }

    private VBox card(String titleText, String subtitleText) {
        VBox card = new VBox(12);
        card.getStyleClass().add("surface-card");
        Label title = new Label(titleText);
        title.getStyleClass().add("section-title");
        Label subtitle = new Label(subtitleText);
        subtitle.getStyleClass().add("muted-text");
        subtitle.setWrapText(true);
        card.getChildren().addAll(title, subtitle);
        return card;
    }

    private VBox field(String labelText, TextField input) {
        Label label = fieldLabel(labelText);
        return new VBox(5, label, input);
    }

    private Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private void chooseGameDirectory(Stage stage) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Выберите папку игрового клиента FINIKI");
        Path current = Path.of(gameDirectoryField.getText().isBlank() ? defaultGameDirectory() : gameDirectoryField.getText());
        Path initial = current.toAbsolutePath().normalize();
        while (initial != null && !Files.isDirectory(initial)) initial = initial.getParent();
        if (initial != null) chooser.setInitialDirectory(initial.toFile());
        var selected = chooser.showDialog(stage);
        if (selected != null) {
            gameDirectoryField.setText(selected.getAbsolutePath());
            saveCurrentSettings();
        }
    }

    private void openGameDirectory() {
        try {
            Path directory = Path.of(gameDirectoryField.getText()).toAbsolutePath().normalize();
            Files.createDirectories(directory);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile());
            else statusLabel.setText("Проводник недоступен в этой среде.");
        } catch (Exception error) {
            statusLabel.setText("Не удалось открыть папку: " + error.getMessage());
            logException("Ошибка открытия каталога клиента", error);
        }
    }

    private void chooseSkin(Stage stage) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Выберите скин Minecraft");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Скин Minecraft (*.png)", "*.png"));
        var selected = chooser.showOpenDialog(stage);
        if (selected == null) return;
        try {
            Image image = new Image(selected.toURI().toString(), false);
            if (image.isError() || image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) {
                throw new IOException("Поддерживаются PNG-скины размером 64×64 или 64×32.");
            }
            Path skinDirectory = DATA_DIRECTORY.resolve("skins");
            Files.createDirectories(skinDirectory);
            Path destination = skinDirectory.resolve("player-skin.png");
            Files.copy(selected.toPath(), destination, StandardCopyOption.REPLACE_EXISTING);
            config.skinPath = destination.toString();
            skinPreview.setSkin(image);
            saveConfig();
            statusLabel.setText("Скин выбран и сохранён локально.");
            log("Выбран локальный скин: " + selected.getName());
        } catch (Exception error) {
            statusLabel.setText("Не удалось загрузить скин: " + error.getMessage());
            logException("Ошибка загрузки скина", error);
            showError("Не удалось загрузить скин", error.getMessage());
        }
    }

    private Image loadSkinImage() {
        if (config.skinPath == null || config.skinPath.isBlank()) return null;
        try {
            Path path = Path.of(config.skinPath);
            if (!Files.isRegularFile(path)) return null;
            Image image = new Image(path.toUri().toString(), false);
            if (image.isError() || image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) return null;
            return image;
        } catch (Exception error) {
            logException("Не удалось восстановить скин", error);
            return null;
        }
    }

    private void checkUpdates() {
        saveCurrentSettings();
        String url = manifestUrlField.getText().trim();
        if (url.isBlank()) {
            statusLabel.setText("Адрес манифеста пока не опубликован администрацией FINIKI.");
            return;
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            statusLabel.setText("Адрес манифеста должен начинаться с HTTPS:// или HTTP://.");
            return;
        }
        Path directory = Path.of(gameDirectoryField.getText().trim());
        setBusy(true);
        currentPlan = null;
        installButton.setDisable(true);
        log("Проверка обновлений клиента.");
        executor.submit(() -> {
            try {
                UpdateService service = new UpdateService(GSON);
                UpdateService.UpdatePlan plan = service.check(url, directory);
                Platform.runLater(() -> {
                    currentPlan = plan;
                    versionStatusLabel.setText("Сборка: " + plan.manifest().version());
                    statusLabel.setText(plan.hasChanges() ? "Обнаружены изменения клиентской сборки." : "Клиент соответствует манифесту.");
                    log("Скачать или заменить: " + plan.downloads().size());
                    log("Удалить устаревшие: " + plan.deletions().size());
                    log("Без изменений: " + plan.unchanged());
                    installButton.setDisable(!plan.hasChanges());
                    setBusy(false);
                });
            } catch (Exception error) {
                Platform.runLater(() -> {
                    statusLabel.setText("Проверка не выполнена: " + error.getMessage());
                    logException("Ошибка проверки обновлений", error);
                    setBusy(false);
                });
            }
        });
    }

    private void installUpdates() {
        if (currentPlan == null || !currentPlan.hasChanges()) return;
        setBusy(true);
        installButton.setDisable(true);
        executor.submit(() -> {
            try {
                new UpdateService(GSON).apply(currentPlan, message -> Platform.runLater(() -> log(message)));
                Platform.runLater(() -> {
                    statusLabel.setText("Клиент FINIKI обновлён.");
                    versionStatusLabel.setText("Сборка: " + currentPlan.manifest().version());
                    log("Обновление завершено.");
                    currentPlan = null;
                    setBusy(false);
                });
            } catch (Exception error) {
                Platform.runLater(() -> {
                    statusLabel.setText("Установка остановлена: " + error.getMessage());
                    logException("Ошибка установки обновлений", error);
                    setBusy(false);
                });
            }
        });
    }

    private void showGameLaunchNotice() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Запуск FINIKI");
        alert.setHeaderText("Игровой запуск ещё не подключён");
        alert.setContentText("Экран выбора сборки и профиль готовы. Для запуска Minecraft ещё требуется Microsoft OAuth, проверка лицензии, установка Forge 1.20.1 и передача параметров запуска.");
        alert.showAndWait();
    }

    private void saveCurrentSettings() {
        if (gameDirectoryField != null) config.gameDirectory = clean(gameDirectoryField.getText());
        if (manifestUrlField != null) config.manifestUrl = clean(manifestUrlField.getText());
        if (memorySlider != null) config.memoryGb = (int) Math.round(memorySlider.getValue());
        if (resolutionBox != null && resolutionBox.getValue() != null) config.resolution = resolutionBox.getValue();
        if (fullscreenCheck != null) config.fullscreen = fullscreenCheck.isSelected();
        if (versionBox != null && versionBox.getValue() != null) config.selectedVersion = versionBox.getValue();
        saveConfig();
    }

    private LauncherConfig loadConfig() {
        try {
            if (Files.isRegularFile(CONFIG_FILE)) {
                LauncherConfig loaded = GSON.fromJson(Files.readString(CONFIG_FILE), LauncherConfig.class);
                if (loaded != null) {
                    if (loaded.gameDirectory == null || loaded.gameDirectory.isBlank()) loaded.gameDirectory = defaultGameDirectory();
                    if (loaded.manifestUrl == null) loaded.manifestUrl = "";
                    if (loaded.firstName == null) loaded.firstName = "";
                    if (loaded.lastName == null) loaded.lastName = "";
                    if (loaded.nickname == null) loaded.nickname = "";
                    if (loaded.discord == null) loaded.discord = "";
                    if (loaded.resolution == null) loaded.resolution = "Автоматически";
                    if (loaded.memoryGb < 2 || loaded.memoryGb > 12) loaded.memoryGb = 4;
                    return loaded;
                }
            }
        } catch (Exception error) {
            logException("Не удалось прочитать конфигурацию; используется профиль по умолчанию", error);
        }
        return new LauncherConfig();
    }

    private void saveConfig() {
        try {
            Files.createDirectories(DATA_DIRECTORY);
            Files.writeString(CONFIG_FILE, GSON.toJson(config));
        } catch (IOException error) {
            logException("Не удалось сохранить конфигурацию", error);
            if (statusLabel != null) statusLabel.setText("Не удалось сохранить настройки: " + error.getMessage());
        }
    }

    private void installExceptionHandlers() {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            logException("Необработанная ошибка в потоке " + thread.getName(), error);
            if (Platform.isFxApplicationThread()) showFatalError(error);
            else Platform.runLater(() -> showFatalError(error));
        });
    }

    private void showFatalError(Throwable error) {
        try {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("FINIKI Launcher — ошибка");
            alert.setHeaderText("Не удалось запустить лаунчер");
            alert.setContentText(error.getClass().getSimpleName() + ": " + clean(error.getMessage())
                    + "\n\nЖурнал ошибки: " + LOG_FILE);
            alert.showAndWait();
        } catch (Exception ignored) {
            // Ошибка может возникнуть до создания JavaFX-окна.
        }
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("FINIKI Launcher");
        alert.setHeaderText(title);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void setWindowIcon(Stage stage) {
        try (InputStream input = getClass().getResourceAsStream("/ru/finiki/launcher/finiki.png")) {
            if (input != null) stage.getIcons().add(new Image(input));
        } catch (Exception error) {
            logException("Не удалось установить иконку окна", error);
        }
    }

    private boolean profileComplete() {
        return !clean(config.firstName).isBlank() && !clean(config.lastName).isBlank() && !clean(config.nickname).isBlank();
    }

    private String profileDisplayName() {
        return config == null || clean(config.nickname).isBlank() ? "Профиль игрока" : config.nickname;
    }

    private String defaultGameDirectory() {
        return Path.of(System.getProperty("user.home"), "FINIKI", "client").toString();
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private void setBusy(boolean busy) {
        checkButton.setDisable(busy);
        if (busy) installButton.setDisable(true);
    }

    private void log(String message) {
        String line = "[" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "] " + message;
        try {
            Files.createDirectories(DATA_DIRECTORY);
            Files.writeString(LOG_FILE, line + System.lineSeparator(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // Отсутствие файла журнала не блокирует работу лаунчера.
        }
        if (logArea != null) logArea.appendText(line + System.lineSeparator());
    }

    private void logException(String title, Throwable error) {
        StringWriter writer = new StringWriter();
        error.printStackTrace(new PrintWriter(writer));
        log(title + System.lineSeparator() + writer);
    }

    @Override
    public void stop() {
        if (config != null) saveCurrentSettings();
        executor.shutdownNow();
    }

    private static final class LauncherConfig {
        private String gameDirectory = Path.of(System.getProperty("user.home"), "FINIKI", "client").toString();
        private String manifestUrl = "";
        private String selectedVersion = VERSION_LABEL;
        private int memoryGb = 4;
        private String resolution = "Автоматически";
        private boolean fullscreen;
        private String firstName = "";
        private String lastName = "";
        private String nickname = "";
        private String discord = "";
        private String skinPath = "";
    }
}
