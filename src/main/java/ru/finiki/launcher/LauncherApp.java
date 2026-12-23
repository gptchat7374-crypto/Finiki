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
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

public final class LauncherApp extends Application {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DATA_DIRECTORY = Path.of(
            System.getenv().getOrDefault("APPDATA", System.getProperty("user.home")), "FINIKI");
    private static final Path CONFIG_FILE = DATA_DIRECTORY.resolve("launcher.json");
    private static final Path LOG_FILE = DATA_DIRECTORY.resolve("launcher.log");
    private static final String VERSION_LABEL = "Forge 1.20.1";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LauncherConfig config;

    private BorderPane workspace;
    private VBox rightPanel;
    private VBox sidebar;
    private VBox contentList;
    private TextField contentSearch;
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
    private SkinPreviewCanvas rightAvatar;
    private SkinPreviewCanvas largeSkinPreview;
    private Label skinNameLabel;
    private ToggleGroup contentGroup;
    private String activePage = "content";
    private String activeContentType = "mods";
    private UpdateService.UpdatePlan currentPlan;

    @Override
    public void start(Stage stage) {
        installExceptionHandlers();
        try {
            config = loadConfig();
            ensureDefaultSkins();
            setWindowIcon(stage);
            stage.setTitle("FINIKI Launcher");
            stage.setMinWidth(1080);
            stage.setMinHeight(720);
            stage.setWidth(1440);
            stage.setHeight(900);
            stage.setScene(createMainScene(stage));
            stage.setOnCloseRequest(event -> saveCurrentSettings());
            stage.show();
            log("FINIKI Launcher 1.0.3 запущен.");
            if (!profileComplete()) {
                statusLabel.setText("Профиль не заполнен. Открой раздел «Профиль игрока».");
            }
        } catch (Throwable error) {
            logException("Ошибка запуска лаунчера", error);
            showFatalError(error);
        }
    }

    private Scene createMainScene(Stage stage) {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("app-root");
        root.setTop(createTopBar());

        sidebar = createSidebar();
        workspace = new BorderPane();
        workspace.getStyleClass().add("workspace");
        rightPanel = createRightPanel(stage);
        rightPanel.setPrefWidth(286);
        rightPanel.setMinWidth(260);
        rightPanel.setMaxWidth(320);

        HBox body = new HBox(0, sidebar, workspace, rightPanel);
        HBox.setHgrow(workspace, Priority.ALWAYS);
        root.setCenter(body);

        VBox footer = new VBox(4);
        statusLabel = new Label("Печать клиента ожидает проверки.");
        statusLabel.getStyleClass().add("status-label");
        Label footerLabel = new Label("FINIKI • Minecraft 1.20.1 • Forge 47.x • локальный профиль");
        footerLabel.getStyleClass().add("footer-label");
        footer.setPadding(new Insets(8, 18, 12, 18));
        footer.getChildren().addAll(statusLabel, footerLabel);
        root.setBottom(footer);

        showPage("content", stage);
        Scene scene = new Scene(root, 1440, 900);
        var css = getClass().getResource("/ru/finiki/launcher/launcher.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
        return scene;
    }

    private HBox createTopBar() {
        HBox bar = new HBox(14);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(9, 18, 9, 18));
        bar.getStyleClass().add("top-bar");

        ImageView logo = new ImageView();
        try (InputStream input = getClass().getResourceAsStream("/ru/finiki/launcher/finiki.png")) {
            if (input != null) {
                logo.setImage(new Image(input));
                logo.setFitWidth(34);
                logo.setFitHeight(34);
                logo.setPreserveRatio(true);
            }
        } catch (Exception error) {
            logException("Не удалось загрузить герб", error);
        }

        Label brand = new Label("FINIKI");
        brand.getStyleClass().add("top-brand");
        Label divider = new Label("/ ");
        divider.getStyleClass().add("top-muted");
        Label gameVersion = new Label(VERSION_LABEL);
        gameVersion.getStyleClass().add("top-version");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label status = new Label("●  КЛИЕНТСКИЙ ПРОФИЛЬ");
        status.getStyleClass().add("top-status");
        headerProfileName = new Label(profileDisplayName());
        headerProfileName.getStyleClass().add("top-profile");
        bar.getChildren().addAll(logo, brand, divider, gameVersion, spacer, status, headerProfileName);
        return bar;
    }

    private VBox createSidebar() {
        VBox sidebar = new VBox(8);
        sidebar.setAlignment(Pos.TOP_CENTER);
        sidebar.setPadding(new Insets(15, 8, 12, 8));
        sidebar.setPrefWidth(66);
        sidebar.setMinWidth(66);
        sidebar.getStyleClass().add("sidebar");

        sidebar.getChildren().addAll(
                navButton("⌂", "Главная", "home"),
                navButton("▦", "Контент", "content"),
                navButton("♙", "Скины", "skins"),
                navButton("▤", "Журнал", "logs")
        );
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        sidebar.getChildren().addAll(spacer,
                navButton("⚙", "Настройки", "settings"));
        return sidebar;
    }

    private Button navButton(String glyph, String tooltip, String page) {
        Button button = new Button(glyph);
        button.getStyleClass().add("side-nav-button");
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(event -> showPage(page, getStage(button)));
        if (activePage.equals(page)) button.getStyleClass().add("selected");
        return button;
    }

    private Stage getStage(Node node) {
        return (Stage) node.getScene().getWindow();
    }

    private VBox createRightPanel(Stage stage) {
        VBox panel = new VBox(13);
        panel.setPadding(new Insets(18, 14, 16, 14));
        panel.getStyleClass().add("right-rail");

        Label nowPlaying = new Label("ПРОФИЛЬ ИГРОКА");
        nowPlaying.getStyleClass().add("rail-heading");
        HBox account = new HBox(10);
        account.setAlignment(Pos.CENTER_LEFT);
        rightAvatar = new SkinPreviewCanvas(58, 82);
        rightAvatar.setSkin(loadSkinImage());
        VBox accountText = new VBox(4);
        Label playerName = new Label(profileDisplayName());
        playerName.getStyleClass().add("rail-player-name");
        Label accountType = new Label("Локальный профиль");
        accountType.getStyleClass().add("rail-muted");
        accountText.getChildren().addAll(playerName, accountType);
        account.getChildren().addAll(rightAvatar, accountText);
        account.getStyleClass().add("rail-account-card");

        Button changeSkin = new Button("Сменить скин");
        changeSkin.getStyleClass().add("rail-button");
        changeSkin.setMaxWidth(Double.MAX_VALUE);
        changeSkin.setOnAction(event -> showPage("skins", stage));
        Button profile = new Button("Изменить профиль");
        profile.getStyleClass().add("rail-button");
        profile.setMaxWidth(Double.MAX_VALUE);
        profile.setOnAction(event -> showPage("profile", stage));

        Separator separator = new Separator();
        Label buildHeading = new Label("СБОРКА FINIKI");
        buildHeading.getStyleClass().add("rail-heading");
        VBox buildCard = new VBox(7);
        buildCard.getStyleClass().add("rail-info-card");
        Label buildName = new Label("Minecraft 1.20.1");
        buildName.getStyleClass().add("rail-strong");
        Label loader = new Label("Forge 47.x");
        loader.getStyleClass().add("rail-muted");
        Label localState = new Label("Папка клиента: " + shortPath(config.gameDirectory));
        localState.getStyleClass().add("rail-muted");
        localState.setWrapText(true);
        buildCard.getChildren().addAll(buildName, loader, localState);

        Label notesHeading = new Label("СВЕДЕНИЯ");
        notesHeading.getStyleClass().add("rail-heading");
        VBox notes = new VBox(7);
        notes.getStyleClass().add("rail-info-card");
        Label auth = new Label("Microsoft: не подключён");
        auth.getStyleClass().add("rail-muted");
        Label skin = new Label(config.skinPath == null || config.skinPath.isBlank()
                ? "Скин: стандартный предпросмотр" : "Скин: выбран локальный файл");
        skin.getStyleClass().add("rail-muted");
        skin.setWrapText(true);
        notes.getChildren().addAll(auth, skin);

        panel.getChildren().addAll(nowPlaying, account, changeSkin, profile, separator,
                buildHeading, buildCard, notesHeading, notes);
        return panel;
    }

    private String shortPath(String value) {
        if (value == null || value.isBlank()) return "не выбрана";
        String normalized = value.replace('\\', '/');
        if (normalized.length() <= 28) return normalized;
        return "…" + normalized.substring(normalized.length() - 25);
    }

    private void showPage(String page, Stage stage) {
        if (workspace != null && workspace.getScene() != null) saveCurrentSettings();
        activePage = page;
        updateSidebarSelection();
        workspace.setTop(createGameHeader(stage));
        switch (page) {
            case "home" -> workspace.setCenter(createHomePage(stage));
            case "content" -> workspace.setCenter(createContentPage(stage));
            case "skins" -> workspace.setCenter(createSkinPage(stage));
            case "profile" -> workspace.setCenter(createProfilePage(stage));
            case "settings" -> workspace.setCenter(createSettingsPage(stage));
            case "logs" -> workspace.setCenter(createLogsPage());
            default -> workspace.setCenter(createHomePage(stage));
        }
    }

    private void updateSidebarSelection() {
        if (sidebar == null) return;
        for (Node node : sidebar.getChildren()) {
            if (node instanceof Button button) {
                button.getStyleClass().remove("selected");
                String page = switch (button.getText()) {
                    case "⌂" -> "home";
                    case "▦" -> "content";
                    case "♙" -> "skins";
                    case "▤" -> "logs";
                    case "⚙" -> "settings";
                    default -> "";
                };
                if (page.equals(activePage)) button.getStyleClass().add("selected");
            }
        }
    }

    private VBox createGameHeader(Stage stage) {
        VBox header = new VBox(10);
        header.setPadding(new Insets(17, 22, 14, 22));
        header.getStyleClass().add("game-header");

        HBox row = new HBox(15);
        row.setAlignment(Pos.CENTER_LEFT);
        ImageView emblem = new ImageView();
        try (InputStream input = getClass().getResourceAsStream("/ru/finiki/launcher/finiki.png")) {
            if (input != null) {
                emblem.setImage(new Image(input));
                emblem.setFitWidth(58);
                emblem.setFitHeight(58);
                emblem.setPreserveRatio(true);
            }
        } catch (Exception ignored) {
            // Герб не обязателен для работы интерфейса.
        }
        VBox titleBox = new VBox(4);
        Label title = new Label("Forge 1.20.1");
        title.getStyleClass().add("game-title");
        Label sub = new Label("Minecraft 1.20.1  •  Forge 47.x  •  FINIKI");
        sub.getStyleClass().add("game-subtitle");
        Label lastLaunch = new Label("Последний запуск: пока не проводился");
        lastLaunch.getStyleClass().add("game-last-launch");
        titleBox.getChildren().addAll(title, sub, lastLaunch);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button play = new Button("▶  ИГРАТЬ");
        play.getStyleClass().add("play-button");
        play.setOnAction(event -> showGameLaunchNotice());
        Button quickSettings = new Button("⚙");
        quickSettings.getStyleClass().add("header-icon-button");
        quickSettings.setTooltip(new Tooltip("Настройки"));
        quickSettings.setOnAction(event -> showPage("settings", stage));
        row.getChildren().addAll(emblem, titleBox, spacer, play, quickSettings);
        header.getChildren().addAll(row, createWorkspaceTabs(stage));
        return header;
    }

    private HBox createWorkspaceTabs(Stage stage) {
        HBox tabs = new HBox(5);
        tabs.getStyleClass().add("workspace-tabs");
        addWorkspaceTab(tabs, "Обзор", "home", stage);
        addWorkspaceTab(tabs, "Контент", "content", stage);
        addWorkspaceTab(tabs, "Скины", "skins", stage);
        addWorkspaceTab(tabs, "Профиль", "profile", stage);
        addWorkspaceTab(tabs, "Журнал", "logs", stage);
        return tabs;
    }

    private void addWorkspaceTab(HBox tabs, String title, String page, Stage stage) {
        Button button = new Button(title);
        button.getStyleClass().add("workspace-tab");
        if (activePage.equals(page)) button.getStyleClass().add("active");
        button.setOnAction(event -> showPage(page, stage));
        tabs.getChildren().add(button);
    }

    private Node createHomePage(Stage stage) {
        VBox page = pageContainer();
        VBox heading = headingBlock("Игровой клиент", "Управление сборкой FINIKI и подготовка к запуску.");

        HBox overviewCards = new HBox(12,
                metricCard("Minecraft", "1.20.1", "Версия игры"),
                metricCard("Загрузчик", "Forge 47.x", "Модлоадер"),
                metricCard("Профиль", profileComplete() ? "Заполнен" : "Не заполнен", "Локальные данные"));
        HBox.setHgrow(overviewCards.getChildren().get(0), Priority.ALWAYS);
        HBox.setHgrow(overviewCards.getChildren().get(1), Priority.ALWAYS);
        HBox.setHgrow(overviewCards.getChildren().get(2), Priority.ALWAYS);

        VBox install = card("Папка клиента", "Каталог, где хранится игровая сборка.");
        HBox path = new HBox(8);
        TextField location = new TextField(config.gameDirectory);
        location.setEditable(false);
        Button open = new Button("Открыть папку");
        open.getStyleClass().add("secondary-button");
        open.setOnAction(event -> openGameDirectory());
        path.getChildren().addAll(location, open);
        HBox.setHgrow(location, Priority.ALWAYS);
        install.getChildren().add(path);

        VBox update = createUpdateCard();
        page.getChildren().addAll(heading, overviewCards, install, update);
        return wrap(page);
    }

    private VBox metricCard(String eyebrow, String value, String caption) {
        VBox card = new VBox(7);
        card.getStyleClass().add("metric-card");
        Label top = new Label(eyebrow.toUpperCase(Locale.ROOT));
        top.getStyleClass().add("metric-eyebrow");
        Label main = new Label(value);
        main.getStyleClass().add("metric-value");
        Label small = new Label(caption);
        small.getStyleClass().add("rail-muted");
        card.getChildren().addAll(top, main, small);
        return card;
    }

    private Node createContentPage(Stage stage) {
        VBox page = pageContainer();
        VBox heading = headingBlock("Контент сборки", "Управляй модами, наборами ресурсов и данными установленного клиента.");

        HBox categories = new HBox(7);
        categories.getStyleClass().add("content-categories");
        contentGroup = new ToggleGroup();
        addContentCategory(categories, "Моды", "mods");
        addContentCategory(categories, "Наборы ресурсов", "resourcepacks");
        addContentCategory(categories, "Наборы данных", "datapacks");

        HBox searchRow = new HBox(8);
        contentSearch = new TextField();
        contentSearch.setPromptText("⌕  Поиск по названию…");
        contentSearch.textProperty().addListener((observable, oldValue, newValue) -> refreshContentList());
        Button add = new Button("＋  Добавить файл");
        add.getStyleClass().add("play-small-button");
        add.setOnAction(event -> addContentFile(stage));
        Button open = new Button("Открыть папку");
        open.getStyleClass().add("secondary-button");
        open.setOnAction(event -> openContentDirectory());
        Button refresh = new Button("⟳");
        refresh.getStyleClass().add("icon-button");
        refresh.setTooltip(new Tooltip("Обновить список"));
        refresh.setOnAction(event -> refreshContentList());
        searchRow.getChildren().addAll(contentSearch, add, open, refresh);
        HBox.setHgrow(contentSearch, Priority.ALWAYS);

        HBox filterRow = new HBox(8);
        Label installedLabel = new Label("Установленные файлы");
        installedLabel.getStyleClass().add("section-small-title");
        Label folderInfo = new Label(shortPath(contentDirectory().toString()));
        folderInfo.getStyleClass().add("muted-text");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button updateButton = new Button("Проверить обновления");
        updateButton.getStyleClass().add("text-button");
        updateButton.setOnAction(event -> showPage("home", stage));
        filterRow.getChildren().addAll(installedLabel, spacer, folderInfo, updateButton);

        contentList = new VBox(7);
        contentList.getStyleClass().add("content-list");
        ScrollPane listScroll = new ScrollPane(contentList);
        listScroll.setFitToWidth(true);
        listScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        listScroll.getStyleClass().add("list-scroll");
        VBox.setVgrow(listScroll, Priority.ALWAYS);

        page.getChildren().addAll(heading, categories, searchRow, filterRow, listScroll);
        VBox.setVgrow(listScroll, Priority.ALWAYS);
        refreshContentList();
        return wrap(page);
    }

    private void addContentCategory(HBox row, String title, String type) {
        ToggleButton button = new ToggleButton(title);
        button.setToggleGroup(contentGroup);
        button.getStyleClass().add("category-tab");
        button.setSelected(activeContentType.equals(type));
        button.setOnAction(event -> {
            activeContentType = type;
            refreshContentList();
        });
        row.getChildren().add(button);
    }

    private void refreshContentList() {
        if (contentList == null) return;
        contentList.getChildren().clear();
        Path directory = contentDirectory();
        String query = contentSearch == null ? "" : clean(contentSearch.getText()).toLowerCase(Locale.ROOT);

        List<Path> files = new ArrayList<>();
        try {
            if (activeContentType.equals("datapacks")) {
                Path saves = Path.of(config.gameDirectory).resolve("saves");
                if (Files.isDirectory(saves)) {
                    try (Stream<Path> worlds = Files.list(saves)) {
                        for (Path world : worlds.filter(Files::isDirectory).toList()) {
                            Path packs = world.resolve("datapacks");
                            if (Files.isDirectory(packs)) {
                                try (Stream<Path> entries = Files.list(packs)) {
                                    entries.forEach(files::add);
                                }
                            }
                        }
                    }
                }
            } else if (Files.isDirectory(directory)) {
                try (Stream<Path> entries = Files.list(directory)) {
                    entries.filter(Files::isRegularFile).forEach(files::add);
                }
            }
        } catch (IOException error) {
            logException("Не удалось прочитать список контента", error);
        }

        files.sort(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)));
        List<Path> filtered = files.stream()
                .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).contains(query))
                .toList();

        if (filtered.isEmpty()) {
            VBox empty = new VBox(8);
            empty.getStyleClass().add("empty-state");
            Label title = new Label(query.isBlank() ? "Здесь пока пусто" : "Ничего не найдено");
            title.getStyleClass().add("empty-title");
            String pathText = activeContentType.equals("datapacks")
                    ? "Наборы данных ищутся в папках saves/<мир>/datapacks."
                    : "Каталог: " + directory;
            Label hint = new Label(query.isBlank()
                    ? pathText + " Добавь файл или выбери другой каталог клиента в настройках."
                    : "Измени поисковый запрос.");
            hint.getStyleClass().add("muted-text");
            hint.setWrapText(true);
            empty.getChildren().addAll(title, hint);
            contentList.getChildren().add(empty);
            return;
        }

        for (Path file : filtered) contentList.getChildren().add(contentRow(file));
    }

    private Node contentRow(Path file) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("content-row");

        Label icon = new Label(activeContentType.equals("mods") ? "✦" : activeContentType.equals("resourcepacks") ? "▧" : "▣");
        icon.getStyleClass().add("file-icon");
        VBox details = new VBox(3);
        Label name = new Label(file.getFileName().toString());
        name.getStyleClass().add("content-file-name");
        Label meta = new Label(fileMeta(file));
        meta.getStyleClass().add("content-file-meta");
        details.getChildren().addAll(name, meta);
        Region spacer = new Region();
        HBox.setHgrow(details, Priority.ALWAYS);
        HBox.setHgrow(spacer, Priority.ALWAYS);

        if (activeContentType.equals("mods") && (file.toString().endsWith(".jar") || file.toString().endsWith(".jar.disabled"))) {
            boolean enabled = file.getFileName().toString().endsWith(".jar");
            ToggleButton toggle = new ToggleButton(enabled ? "Включён" : "Отключён");
            toggle.setSelected(enabled);
            toggle.getStyleClass().add("file-toggle");
            toggle.setOnAction(event -> toggleMod(file));
            row.getChildren().addAll(icon, details, spacer, toggle);
        } else {
            row.getChildren().addAll(icon, details, spacer);
        }

        Button reveal = new Button("Открыть");
        reveal.getStyleClass().add("row-action");
        reveal.setOnAction(event -> revealFile(file));
        row.getChildren().add(reveal);
        return row;
    }

    private String fileMeta(Path file) {
        try {
            if (Files.isDirectory(file)) return "Папка набора данных";
            long size = Files.size(file);
            String sizeText = size >= 1024 * 1024
                    ? String.format(Locale.ROOT, "%.1f МБ", size / 1024d / 1024d)
                    : String.format(Locale.ROOT, "%.0f КБ", size / 1024d);
            return sizeText + "  •  " + file.toAbsolutePath();
        } catch (IOException ignored) {
            return file.toAbsolutePath().toString();
        }
    }

    private Path contentDirectory() {
        Path root = Path.of(config.gameDirectory);
        return switch (activeContentType) {
            case "resourcepacks" -> root.resolve("resourcepacks");
            case "datapacks" -> root.resolve("saves");
            default -> root.resolve("mods");
        };
    }

    private void addContentFile(Stage stage) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Добавить в FINIKI");
        if (activeContentType.equals("mods")) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Моды Minecraft (*.jar)", "*.jar"));
        } else {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Архивы (*.zip)", "*.zip"));
        }
        var selected = chooser.showOpenDialog(stage);
        if (selected == null) return;

        Path destinationDirectory = contentDirectory();
        if (activeContentType.equals("datapacks")) {
            DirectoryChooser directoryChooser = new DirectoryChooser();
            directoryChooser.setTitle("Выберите папку datapacks нужного мира");
            if (Files.isDirectory(destinationDirectory)) directoryChooser.setInitialDirectory(destinationDirectory.toFile());
            var selectedDirectory = directoryChooser.showDialog(stage);
            if (selectedDirectory == null) return;
            destinationDirectory = selectedDirectory.toPath();
        }

        try {
            Files.createDirectories(destinationDirectory);
            Path destination = uniqueDestination(destinationDirectory, selected.getName());
            Files.copy(selected.toPath(), destination, StandardCopyOption.COPY_ATTRIBUTES);
            statusLabel.setText("Файл добавлен: " + destination.getFileName());
            log("Добавлен файл контента: " + destination);
            refreshContentList();
        } catch (IOException error) {
            showError("Не удалось добавить файл", error.getMessage());
            logException("Ошибка добавления контента", error);
        }
    }

    private Path uniqueDestination(Path directory, String fileName) {
        Path destination = directory.resolve(fileName);
        if (!Files.exists(destination)) return destination;
        String name = fileName;
        String extension = "";
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            name = fileName.substring(0, dot);
            extension = fileName.substring(dot);
        }
        int index = 2;
        do {
            destination = directory.resolve(name + " (" + index++ + ")" + extension);
        } while (Files.exists(destination));
        return destination;
    }

    private void toggleMod(Path file) {
        try {
            String current = file.getFileName().toString();
            Path target;
            if (current.endsWith(".jar.disabled")) {
                target = file.resolveSibling(current.substring(0, current.length() - ".disabled".length()));
            } else if (current.endsWith(".jar")) {
                target = file.resolveSibling(current + ".disabled");
            } else {
                return;
            }
            Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
            statusLabel.setText(target.getFileName() + (target.toString().endsWith(".disabled") ? " отключён" : " включён"));
            log("Изменено состояние мода: " + target.getFileName());
            refreshContentList();
        } catch (IOException error) {
            showError("Не удалось изменить состояние мода", error.getMessage());
            logException("Ошибка переключения мода", error);
        }
    }

    private void openContentDirectory() {
        Path directory = contentDirectory();
        try {
            Files.createDirectories(directory);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile());
        } catch (Exception error) {
            showError("Не удалось открыть папку", error.getMessage());
        }
    }

    private void revealFile(Path file) {
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(Files.isDirectory(file) ? file.toFile() : file.getParent().toFile());
        } catch (Exception error) {
            showError("Не удалось открыть расположение", error.getMessage());
        }
    }

    private Node createSkinPage(Stage stage) {
        VBox page = pageContainer();
        VBox heading = headingBlock("Выбор скина", "Выбери один из сохранённых скинов или добавь новый PNG-файл.");
        HBox body = new HBox(16);
        body.getStyleClass().add("skin-selector-layout");

        VBox previewCard = card("Текущий персонаж", "Предпросмотр локального скина.");
        largeSkinPreview = new SkinPreviewCanvas(250, 350);
        largeSkinPreview.setSkin(loadSkinImage());
        StackPane previewHolder = new StackPane(largeSkinPreview);
        previewHolder.getStyleClass().add("large-skin-preview");
        skinNameLabel = new Label(activeSkinName());
        skinNameLabel.getStyleClass().add("skin-current-name");
        Button change = new Button("✎  Добавить или сменить скин");
        change.getStyleClass().add("play-small-button");
        change.setMaxWidth(Double.MAX_VALUE);
        change.setOnAction(event -> addSkin(stage));
        Button openSkins = new Button("Открыть папку со скинами");
        openSkins.getStyleClass().add("text-button");
        openSkins.setOnAction(event -> openSkinDirectory());
        previewCard.getChildren().addAll(previewHolder, skinNameLabel, change, openSkins);
        previewCard.setPrefWidth(315);
        previewCard.setMinWidth(280);

        VBox gallery = new VBox(13);
        gallery.getStyleClass().add("gallery-card");
        HBox titleRow = new HBox(10);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        Label savedTitle = new Label("Сохранённые и стандартные скины");
        savedTitle.getStyleClass().add("section-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        TextField search = new TextField();
        search.setPromptText("⌕  Поиск по скинам");
        search.setPrefWidth(190);
        Button add = new Button("＋  Добавить скин");
        add.getStyleClass().add("play-small-button");
        add.setOnAction(event -> addSkin(stage));
        titleRow.getChildren().addAll(savedTitle, spacer, search, add);

        FlowPane skinGrid = new FlowPane(12, 12);
        skinGrid.setPrefWrapLength(590);
        skinGrid.getStyleClass().add("skin-grid");
        Runnable refresh = () -> refreshSkinGrid(skinGrid, search.getText());
        search.textProperty().addListener((observable, oldValue, newValue) -> refresh.run());
        refresh.run();
        VBox.setVgrow(skinGrid, Priority.ALWAYS);
        gallery.getChildren().addAll(titleRow, skinGrid);
        HBox.setHgrow(gallery, Priority.ALWAYS);
        body.getChildren().addAll(previewCard, gallery);
        VBox.setVgrow(body, Priority.ALWAYS);
        page.getChildren().addAll(heading, body);
        VBox.setVgrow(body, Priority.ALWAYS);
        return wrap(page);
    }

    private void refreshSkinGrid(FlowPane grid, String queryValue) {
        grid.getChildren().clear();
        String query = clean(queryValue).toLowerCase(Locale.ROOT);
        Path directory = DATA_DIRECTORY.resolve("skins");
        List<Path> skins = new ArrayList<>();
        try {
            if (Files.isDirectory(directory)) {
                try (Stream<Path> files = Files.list(directory)) {
                    files.filter(Files::isRegularFile)
                            .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                            .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).contains(query))
                            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)))
                            .forEach(skins::add);
                }
            }
        } catch (IOException error) {
            logException("Не удалось прочитать сохранённые скины", error);
        }

        if (skins.isEmpty()) {
            VBox empty = new VBox(7);
            empty.getStyleClass().add("empty-state");
            Label title = new Label(query.isBlank() ? "Сохранённых скинов пока нет" : "Скины не найдены");
            title.getStyleClass().add("empty-title");
            Label hint = new Label("Нажми «Добавить скин» и выбери PNG размером 64×64 или 64×32.");
            hint.getStyleClass().add("muted-text");
            hint.setWrapText(true);
            empty.getChildren().addAll(title, hint);
            grid.getChildren().add(empty);
            return;
        }
        for (Path skin : skins) grid.getChildren().add(skinCard(skin));
    }

    private VBox skinCard(Path skin) {
        VBox card = new VBox(7);
        card.getStyleClass().add("skin-card");
        boolean selected = config.skinPath != null && Path.of(config.skinPath).toAbsolutePath().normalize().equals(skin.toAbsolutePath().normalize());
        if (selected) card.getStyleClass().add("skin-card-selected");

        SkinPreviewCanvas thumbnail = new SkinPreviewCanvas(90, 126);
        thumbnail.setSkin(readSkin(skin));
        StackPane thumbHolder = new StackPane(thumbnail);
        thumbHolder.setMinHeight(132);
        thumbHolder.setPrefHeight(132);
        Label name = new Label(displaySkinName(skin.getFileName().toString()));
        name.getStyleClass().add("skin-card-name");
        name.setMaxWidth(112);
        name.setWrapText(true);
        Button choose = new Button(selected ? "Выбран" : "Выбрать");
        choose.getStyleClass().add(selected ? "skin-selected-button" : "secondary-button");
        choose.setMaxWidth(Double.MAX_VALUE);
        choose.setOnAction(event -> selectSkin(skin));
        card.getChildren().addAll(thumbHolder, name, choose);
        card.setPrefWidth(125);
        card.setMinWidth(115);
        return card;
    }

    private void addSkin(Stage stage) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Добавить скин Minecraft");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Скин Minecraft (*.png)", "*.png"));
        var selected = chooser.showOpenDialog(stage);
        if (selected == null) return;
        try {
            Image image = new Image(selected.toURI().toString(), false);
            if (image.isError() || image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) {
                throw new IOException("Поддерживаются PNG-скины размером 64×64 или 64×32.");
            }
            Path directory = DATA_DIRECTORY.resolve("skins");
            Files.createDirectories(directory);
            Path destination = uniqueDestination(directory, selected.getName());
            Files.copy(selected.toPath(), destination, StandardCopyOption.COPY_ATTRIBUTES);
            config.skinPath = destination.toString();
            saveConfig();
            updateSkinPreviews(image, destination.getFileName().toString());
            statusLabel.setText("Скин добавлен в локальную коллекцию.");
            log("Добавлен скин: " + destination.getFileName());
            showPage("skins", stage);
        } catch (Exception error) {
            showError("Не удалось добавить скин", error.getMessage());
            logException("Ошибка добавления скина", error);
        }
    }

    private void selectSkin(Path path) {
        Image image = readSkin(path);
        if (image == null) {
            showError("Не удалось открыть скин", "Файл повреждён или имеет неподдерживаемый размер.");
            return;
        }
        config.skinPath = path.toString();
        saveConfig();
        updateSkinPreviews(image, path.getFileName().toString());
        statusLabel.setText("Выбран скин: " + path.getFileName());
        log("Активный скин изменён: " + path.getFileName());
        showPage("skins", getStage(workspace));
    }

    private void updateSkinPreviews(Image image, String name) {
        if (largeSkinPreview != null) largeSkinPreview.setSkin(image);
        if (rightAvatar != null) rightAvatar.setSkin(image);
        if (skinNameLabel != null) skinNameLabel.setText(displaySkinName(name));
    }

    private void openSkinDirectory() {
        Path directory = DATA_DIRECTORY.resolve("skins");
        try {
            Files.createDirectories(directory);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile());
        } catch (Exception error) {
            showError("Не удалось открыть папку со скинами", error.getMessage());
        }
    }

    private String activeSkinName() {
        if (config.skinPath == null || config.skinPath.isBlank()) return "Стандартный предпросмотр";
        try { return displaySkinName(Path.of(config.skinPath).getFileName().toString()); }
        catch (Exception ignored) { return "Выбранный скин"; }
    }

    private String displaySkinName(String fileName) {
        return switch (fileName.toLowerCase(Locale.ROOT)) {
            case "finiki-guard.png" -> "Страж FINIKI";
            case "finiki-crusader.png" -> "Крестоносец FINIKI";
            default -> stripExtension(fileName);
        };
    }

    private String stripExtension(String value) {
        int dot = value.lastIndexOf('.');
        return dot > 0 ? value.substring(0, dot) : value;
    }

    private Image readSkin(Path path) {
        try {
            if (!Files.isRegularFile(path)) return null;
            Image image = new Image(path.toUri().toString(), false);
            if (image.isError() || image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) return null;
            return image;
        } catch (Exception error) {
            logException("Ошибка чтения скина", error);
            return null;
        }
    }

    private Image loadSkinImage() {
        if (config.skinPath == null || config.skinPath.isBlank()) return null;
        return readSkin(Path.of(config.skinPath));
    }

    private void ensureDefaultSkins() throws IOException {
        Path directory = DATA_DIRECTORY.resolve("skins");
        Files.createDirectories(directory);
        copyDefaultSkin(directory, "finiki-guard.png");
        copyDefaultSkin(directory, "finiki-crusader.png");
        if (config.skinPath == null || config.skinPath.isBlank() || !Files.isRegularFile(Path.of(config.skinPath))) {
            config.skinPath = directory.resolve("finiki-guard.png").toString();
            saveConfig();
        }
    }

    private void copyDefaultSkin(Path directory, String fileName) throws IOException {
        Path destination = directory.resolve(fileName);
        if (Files.exists(destination)) return;
        String resource = "/ru/finiki/launcher/skins/" + fileName;
        try (InputStream input = getClass().getResourceAsStream(resource)) {
            if (input == null) throw new IOException("Не найден встроенный скин: " + fileName);
            Files.copy(input, destination);
        }
    }

    private Node createProfilePage(Stage stage) {
        VBox page = pageContainer();
        VBox heading = headingBlock("Профиль игрока", "Локальная карточка игрока FINIKI. Сейчас данные не отправляются на сервер.");
        HBox columns = new HBox(16);
        VBox avatar = card("Персонаж", "Текущий локальный скин.");
        SkinPreviewCanvas preview = new SkinPreviewCanvas(170, 238);
        preview.setSkin(loadSkinImage());
        StackPane holder = new StackPane(preview);
        holder.getStyleClass().add("large-skin-preview");
        Button skins = new Button("Открыть выбор скина");
        skins.getStyleClass().add("secondary-button");
        skins.setMaxWidth(Double.MAX_VALUE);
        skins.setOnAction(event -> showPage("skins", stage));
        avatar.getChildren().addAll(holder, skins);
        avatar.setPrefWidth(240);

        VBox profile = card("Личные данные", "Имя и фамилия отображаются в профиле. Игровой ник используется как имя персонажа в лаунчере.");
        firstNameField = new TextField(config.firstName);
        firstNameField.setPromptText("Имя");
        lastNameField = new TextField(config.lastName);
        lastNameField.setPromptText("Фамилия");
        nicknameField = new TextField(config.nickname);
        nicknameField.setPromptText("Игровой ник");
        discordField = new TextField(config.discord);
        discordField.setPromptText("Discord (необязательно)");
        profile.getChildren().addAll(field("ИМЯ", firstNameField), field("ФАМИЛИЯ", lastNameField),
                field("ИГРОВОЙ НИК", nicknameField), field("DISCORD", discordField));
        Button save = new Button("Сохранить профиль");
        save.getStyleClass().add("play-small-button");
        save.setOnAction(event -> saveProfile());
        profileStatusLabel = new Label(profileComplete() ? "Профиль сохранён" : "Заполни обязательные поля.");
        profileStatusLabel.getStyleClass().add("muted-text");
        profile.getChildren().addAll(save, profileStatusLabel);
        HBox.setHgrow(profile, Priority.ALWAYS);
        columns.getChildren().addAll(avatar, profile);
        page.getChildren().addAll(heading, columns);
        return wrap(page);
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
        profileStatusLabel.setText("Профиль сохранён на этом компьютере.");
        if (headerProfileName != null) headerProfileName.setText(profileDisplayName());
        statusLabel.setText("Профиль игрока обновлён.");
        log("Профиль игрока сохранён.");
        refreshRightRail();
    }

    private void refreshRightRail() {
        Stage stage = (Stage) workspace.getScene().getWindow();
        // Переотрисовываем только профильную колонку.
        if (rightPanel != null) {
            VBox rebuilt = createRightPanel(stage);
            rebuilt.setPrefWidth(286);
            rebuilt.setMinWidth(260);
            rebuilt.setMaxWidth(320);
            HBox parent = (HBox) rightPanel.getParent();
            int index = parent.getChildren().indexOf(rightPanel);
            parent.getChildren().set(index, rebuilt);
            rightPanel = rebuilt;
        }
    }

    private Node createSettingsPage(Stage stage) {
        VBox page = pageContainer();
        VBox heading = headingBlock("Настройки", "Параметры будущего запуска Minecraft и расположение клиента.");
        VBox settings = card("Параметры запуска", "Значения сохраняются локально. Полноценный запуск будет подключён позднее.");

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

        resolutionBox = new ComboBox<>();
        resolutionBox.getItems().setAll("Автоматически", "1280 × 720", "1600 × 900", "1920 × 1080", "2560 × 1440");
        resolutionBox.setValue(config.resolution);
        resolutionBox.setMaxWidth(Double.MAX_VALUE);
        fullscreenCheck = new CheckBox("Полноэкранный режим");
        fullscreenCheck.setSelected(config.fullscreen);
        fullscreenCheck.getStyleClass().add("setting-check");

        gameDirectoryField = new TextField(config.gameDirectory);
        Button choose = new Button("Обзор…");
        choose.getStyleClass().add("secondary-button");
        choose.setOnAction(event -> chooseGameDirectory(stage));
        HBox path = new HBox(8, gameDirectoryField, choose);
        HBox.setHgrow(gameDirectoryField, Priority.ALWAYS);
        path.setAlignment(Pos.CENTER_LEFT);

        manifestUrlField = new TextField(config.manifestUrl);
        manifestUrlField.setPromptText("HTTPS-адрес манифеста FINIKI");
        Button save = new Button("Сохранить настройки");
        save.getStyleClass().add("play-small-button");
        save.setOnAction(event -> {
            saveCurrentSettings();
            statusLabel.setText("Настройки сохранены.");
        });
        settings.getChildren().addAll(memoryLabel, memoryRow,
                field("РАЗРЕШЕНИЕ", resolutionBox), fullscreenCheck,
                field("ПАПКА ИГРОВОГО КЛИЕНТА", path),
                field("АДРЕС МАНИФЕСТА ОБНОВЛЕНИЙ", manifestUrlField), save);
        page.getChildren().addAll(heading, settings);
        return wrap(page);
    }

    private Node createLogsPage() {
        VBox page = pageContainer();
        VBox heading = headingBlock("Журнал", "Технические события, ошибки и действия лаунчера.");
        logArea = new TextArea();
        logArea.setEditable(false);
        logArea.setWrapText(true);
        logArea.getStyleClass().add("log-area");
        try {
            if (Files.isRegularFile(LOG_FILE)) logArea.setText(Files.readString(LOG_FILE));
        } catch (IOException error) {
            logException("Не удалось прочитать журнал", error);
        }
        VBox.setVgrow(logArea, Priority.ALWAYS);
        Button openLog = new Button("Открыть файл журнала");
        openLog.getStyleClass().add("secondary-button");
        openLog.setOnAction(event -> revealFile(LOG_FILE));
        page.getChildren().addAll(heading, logArea, openLog);
        return wrap(page);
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

    private VBox pageContainer() {
        VBox page = new VBox(15);
        page.setPadding(new Insets(18, 22, 22, 22));
        page.getStyleClass().add("page-container");
        return page;
    }

    private Node wrap(VBox page) {
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("page-scroll");
        return scroll;
    }

    private VBox headingBlock(String title, String description) {
        Label heading = new Label(title);
        heading.getStyleClass().add("page-heading");
        Label subtitle = new Label(description);
        subtitle.getStyleClass().add("page-description");
        subtitle.setWrapText(true);
        return new VBox(4, heading, subtitle);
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

    private VBox field(String labelText, Node input) {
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
            refreshRightRail();
        }
    }

    private void openGameDirectory() {
        try {
            Path directory = Path.of(config.gameDirectory).toAbsolutePath().normalize();
            Files.createDirectories(directory);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile());
        } catch (Exception error) {
            statusLabel.setText("Не удалось открыть папку: " + error.getMessage());
            logException("Ошибка открытия каталога клиента", error);
        }
    }

    private void checkUpdates() {
        saveCurrentSettings();
        String url = clean(manifestUrlField.getText());
        if (url.isBlank()) {
            statusLabel.setText("Адрес манифеста пока не опубликован администрацией FINIKI.");
            return;
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            statusLabel.setText("Адрес манифеста должен начинаться с HTTPS:// или HTTP://.");
            return;
        }
        Path directory = Path.of(config.gameDirectory);
        setBusy(true);
        currentPlan = null;
        installButton.setDisable(true);
        log("Проверка обновлений клиента.");
        executor.submit(() -> {
            try {
                UpdateService.UpdatePlan plan = new UpdateService(GSON).check(url, directory);
                Platform.runLater(() -> {
                    currentPlan = plan;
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
        alert.setContentText("Интерфейс сборки и профиль готовы. Для запуска Minecraft ещё требуется Microsoft OAuth, проверка лицензии, установка Forge 1.20.1 и передача параметров запуска.");
        alert.showAndWait();
    }

    private void saveCurrentSettings() {
        if (gameDirectoryField != null) config.gameDirectory = clean(gameDirectoryField.getText());
        if (manifestUrlField != null) config.manifestUrl = clean(manifestUrlField.getText());
        if (memorySlider != null) config.memoryGb = (int) Math.round(memorySlider.getValue());
        if (resolutionBox != null && resolutionBox.getValue() != null) config.resolution = resolutionBox.getValue();
        if (fullscreenCheck != null) config.fullscreen = fullscreenCheck.isSelected();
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
                    if (loaded.skinPath == null) loaded.skinPath = "";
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
            alert.setHeaderText("Не удалось открыть лаунчер");
            alert.setContentText(error.getClass().getSimpleName() + ": " + clean(error.getMessage())
                    + "\n\nЖурнал ошибки: " + LOG_FILE);
            alert.showAndWait();
        } catch (Exception ignored) {
            // Ошибка может возникнуть до создания графического интерфейса.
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
        if (config == null || clean(config.nickname).isBlank()) return "Профиль игрока";
        return config.nickname;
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
        if (checkButton != null) checkButton.setDisable(busy);
        if (busy && installButton != null) installButton.setDisable(true);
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
