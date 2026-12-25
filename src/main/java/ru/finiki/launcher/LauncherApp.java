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
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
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
import java.net.URI;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class LauncherApp extends Application {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DATA_DIRECTORY = Path.of(
            System.getenv().getOrDefault("APPDATA", System.getProperty("user.home")), "FINIKI");
    private static final Path CONFIG_FILE = DATA_DIRECTORY.resolve("launcher.json");
    private static final Path LOG_FILE = DATA_DIRECTORY.resolve("launcher.log");
    private static final String VERSION_LABEL = "Minecraft 1.20.1 • Forge";
    private static final String MINECRAFT_VERSION_LABEL = "1.20.1";
    private static final String APP_VERSION = "1.0.4";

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
    private SkinPreview3D rightAvatar;
    private MicrosoftAuthService.MinecraftAccount currentAccount;
    private String currentForgeVersion = "";
    private Label serverStatusLabel;
    private Label accountStatusLabel;
    private TextField microsoftClientIdField;
    private TextField manifestPublicKeyField;
    private TextField forgeVersionField;
    private TextField serverAddressField;
    private TextField newsUrlField;
    private TextField achievementsUrlField;
    private TextField mapUrlField;
    private TextField discordUrlField;
    private CheckBox allowUnsignedManifestCheck;
    private Label headerAccountStatus;
    private Button launchButton;
    private Button microsoftLoginButton;
    private Process gameProcess;
    private String lastLaunchText = "не проводился";
    private SkinPreview3D largeSkinPreview;
    private Label skinNameLabel;
    private ToggleGroup contentGroup;
    private String activePage = "home";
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
            log("FINIKI Launcher " + APP_VERSION + " запущен.");
            refreshServerStatus();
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

        showPage("home", stage);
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

        headerAccountStatus = new Label(currentAccount == null ? "●  ЛОКАЛЬНЫЙ ПРОФИЛЬ" : "●  MICROSOFT ПОДКЛЮЧЁН");
        headerAccountStatus.getStyleClass().add("top-status");
        headerProfileName = new Label(profileDisplayName());
        headerProfileName.getStyleClass().add("top-profile");
        bar.getChildren().addAll(logo, brand, divider, gameVersion, spacer, headerAccountStatus, headerProfileName);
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
                navButton("▤", "Новости", "news"),
                navButton("✧", "Достижения", "achievements"),
                navButton("⌖", "Карта мира", "map"),
                navButton("≡", "Журнал", "logs")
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
        rightAvatar = new SkinPreview3D(96, 142);
        rightAvatar.setSkin(loadSkinImage());
        VBox accountText = new VBox(4);
        Label playerName = new Label(profileDisplayName());
        playerName.getStyleClass().add("rail-player-name");
        Label accountType = new Label(currentAccount == null ? "Локальный профиль" : "Microsoft / Minecraft Java");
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
        Label loader = new Label(forgeDisplay());
        loader.getStyleClass().add("rail-muted");
        Label localState = new Label("Папка клиента: " + shortPath(config.gameDirectory));
        localState.getStyleClass().add("rail-muted");
        localState.setWrapText(true);
        buildCard.getChildren().addAll(buildName, loader, localState);

        Label notesHeading = new Label("СВЕДЕНИЯ");
        notesHeading.getStyleClass().add("rail-heading");
        VBox notes = new VBox(7);
        notes.getStyleClass().add("rail-info-card");
        Label auth = new Label(currentAccount == null ? "Microsoft: не подключён" : "Microsoft: " + currentAccount.username());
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
            case "news" -> workspace.setCenter(createNewsPage());
            case "achievements" -> workspace.setCenter(createAchievementsPage());
            case "map" -> workspace.setCenter(createMapPage(stage));
            default -> workspace.setCenter(createHomePage(stage));
        }
        if ("home".equals(page) && stage.isShowing()) refreshServerStatus();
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
                    case "▤" -> "news";
                    case "✧" -> "achievements";
                    case "⌖" -> "map";
                    case "≡" -> "logs";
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
        Label sub = new Label("Minecraft 1.20.1  •  " + forgeDisplay() + "  •  FINIKI");
        sub.getStyleClass().add("game-subtitle");
        Label lastLaunch = new Label("Последний запуск: " + lastLaunchText);
        lastLaunch.getStyleClass().add("game-last-launch");
        titleBox.getChildren().addAll(title, sub, lastLaunch);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button play = new Button("▶  ИГРАТЬ");
        launchButton = play;
        play.getStyleClass().add("play-button");
        play.setOnAction(event -> launchGame());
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
        addWorkspaceTab(tabs, "Новости", "news", stage);
        addWorkspaceTab(tabs, "Достижения", "achievements", stage);
        addWorkspaceTab(tabs, "Карта", "map", stage);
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
                metricCard("Загрузчик", forgeDisplay(), "Модлоадер"),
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

        VBox server = card("Состояние сервера", "Проверка доступности FINIKI по протоколу Minecraft Java.");
        serverStatusLabel = new Label(config.serverAddress.isBlank()
                ? "Адрес сервера ещё не указан в настройках."
                : "Статус пока не проверен.");
        serverStatusLabel.getStyleClass().add("status-label");
        serverStatusLabel.setWrapText(true);
        HBox serverActions = new HBox(8);
        Button ping = new Button("Проверить соединение");
        ping.getStyleClass().add("secondary-button");
        ping.setOnAction(event -> refreshServerStatus());
        Button discord = new Button("Discord FINIKI");
        discord.getStyleClass().add("secondary-button");
        discord.setOnAction(event -> openConfiguredUrl(config.discordUrl, "Ссылка Discord не задана в настройках."));
        serverActions.getChildren().addAll(ping, discord);
        server.getChildren().addAll(serverStatusLabel, serverActions);

        VBox updates = createUpdateCard();
        VBox news = card("Последние вести", "Объявления и обновления проекта FINIKI.");
        Button openNews = new Button("Открыть новости");
        openNews.getStyleClass().add("text-button");
        openNews.setOnAction(event -> showPage("news", stage));
        news.getChildren().add(openNews);
        page.getChildren().addAll(heading, overviewCards, install, server, updates, news);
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
        if (activeContentType.equals("mods")) {
            ModAnalysisService.Analysis analysis = new ModAnalysisService().analyze(directory);
            if (analysis.hasWarnings()) {
                VBox warning = new VBox(4);
                warning.getStyleClass().add("mod-warning-card");
                Label title = new Label("Обнаружены возможные проблемы модов");
                title.getStyleClass().add("warning-title");
                Label details = new Label(String.join("\n", java.util.stream.Stream.of(
                        analysis.duplicateIds(), analysis.missingDependencies(), analysis.invalidFiles())
                        .flatMap(List::stream).limit(7).toList()));
                details.getStyleClass().add("muted-text");
                details.setWrapText(true);
                warning.getChildren().addAll(title, details);
                contentList.getChildren().add(warning);
            }
        }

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
                    entries.forEach(files::add);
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

        boolean toggleSupported = activeContentType.equals("mods")
                ? file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")
                    || file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar.disabled")
                : file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")
                    || file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip.disabled")
                    || Files.isDirectory(file);
        if (toggleSupported) {
            boolean enabled = !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".disabled");
            boolean required = isRequiredManagedContent(file);
            String state = required ? "Обязательный" : enabled ? "Включён" : "Отключён";
            ToggleButton toggle = new ToggleButton(state);
            toggle.setSelected(enabled || required);
            toggle.setDisable(required);
            if (required) toggle.setTooltip(new Tooltip("Файл входит в обязательную сборку FINIKI и защищён от отключения."));
            toggle.getStyleClass().add("file-toggle");
            toggle.setOnAction(event -> toggleContent(file));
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

    private void toggleContent(Path file) {
        if (isRequiredManagedContent(file)) {
            showError("Обязательный файл сборки", "Этот файл закреплён администрацией FINIKI и не может быть отключён игроком.");
            refreshContentList();
            return;
        }
        try {
            String current = file.getFileName().toString();
            Path target = current.toLowerCase(Locale.ROOT).endsWith(".disabled")
                    ? file.resolveSibling(current.substring(0, current.length() - ".disabled".length()))
                    : file.resolveSibling(current + ".disabled");
            if (Files.exists(target)) throw new IOException("Файл с таким именем уже существует: " + target.getFileName());
            Files.move(file, target);
            statusLabel.setText(target.getFileName() + (target.toString().endsWith(".disabled") ? " отключён" : " включён"));
            log("Изменено состояние контента: " + target.getFileName());
            refreshContentList();
        } catch (IOException error) {
            showError("Не удалось изменить состояние файла", error.getMessage());
            logException("Ошибка переключения контента", error);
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
        VBox heading = headingBlock("Выбор скина", "Выбери скин из коллекции или добавь PNG. Перетаскивай персонажа мышью, чтобы повернуть его; двойной щелчок возвращает исходный ракурс.");
        HBox body = new HBox(16);
        body.getStyleClass().add("skin-selector-layout");

        VBox previewCard = card("Текущий персонаж", "3D-предпросмотр локального скина. Поверни модель мышью.");
        largeSkinPreview = new SkinPreview3D(250, 350);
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

        SkinPreview3D thumbnail = new SkinPreview3D(90, 126);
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
        VBox heading = headingBlock("Профиль игрока", "Личные данные FINIKI хранятся локально. Вход Microsoft выполняется через официальный код подтверждения.");
        HBox columns = new HBox(16);
        VBox avatar = card("Персонаж", "Текущий локальный скин.");
        SkinPreview3D preview = new SkinPreview3D(170, 238);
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
        microsoftLoginButton = new Button(currentAccount == null ? "Войти через Microsoft" : "Аккаунт: " + currentAccount.username());
        microsoftLoginButton.getStyleClass().add("secondary-button");
        microsoftLoginButton.setOnAction(event -> startMicrosoftLogin(stage));
        accountStatusLabel = new Label(currentAccount == null ? "Minecraft-аккаунт не подключён." : "Minecraft Java Edition подтверждён.");
        accountStatusLabel.getStyleClass().add("muted-text");
        Button disconnect = new Button("Выйти из аккаунта");
        disconnect.getStyleClass().add("text-button");
        disconnect.setOnAction(event -> disconnectMicrosoftAccount());
        profile.getChildren().addAll(save, profileStatusLabel, new Separator(), microsoftLoginButton, accountStatusLabel, disconnect);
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
        VBox heading = headingBlock("Настройки", "Параметры запуска, подключение аккаунта и адреса служб FINIKI.");
        VBox settings = card("Параметры запуска", "Лаунчер использует Java 17 из собственного комплекта. Настройки сохраняются локально.");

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
        manifestPublicKeyField = new TextField(config.manifestPublicKey);
        manifestPublicKeyField.setPromptText("Base64 публичного Ed25519 ключа");
        allowUnsignedManifestCheck = new CheckBox("Разрешить неподписанный манифест — только для тестов (небезопасно)");
        allowUnsignedManifestCheck.setSelected(config.allowUnsignedManifest);
        allowUnsignedManifestCheck.getStyleClass().add("setting-check");
        allowUnsignedManifestCheck.setTooltip(new Tooltip("Для рабочего сервера оставь выключенным и используй подпись Ed25519."));
        forgeVersionField = new TextField(config.forgeVersion);
        forgeVersionField.setPromptText("Пусто = точная Forge из подписанного манифеста FINIKI");
        microsoftClientIdField = new TextField(config.microsoftClientId);
        microsoftClientIdField.setPromptText("GUID Application (client) ID из Microsoft Entra");
        Label microsoftHint = new Label("Создай приложение для личных Microsoft-аккаунтов, включи Public client flows и используй Device code flow. Client Secret не нужен.");
        microsoftHint.getStyleClass().add("privacy-note");
        microsoftHint.setWrapText(true);
        Button registerMicrosoft = new Button("Открыть Microsoft Entra");
        registerMicrosoft.getStyleClass().add("text-button");
        registerMicrosoft.setOnAction(event -> openConfiguredUrl("https://entra.microsoft.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade", "Не удалось открыть Microsoft Entra."));
        serverAddressField = new TextField(config.serverAddress);
        serverAddressField.setPromptText("например play.example.net или play.example.net:25565");
        newsUrlField = new TextField(config.newsUrl);
        newsUrlField.setPromptText("HTTPS JSON endpoint новостей");
        achievementsUrlField = new TextField(config.achievementsUrl);
        achievementsUrlField.setPromptText("HTTPS JSON endpoint достижений");
        mapUrlField = new TextField(config.mapUrl);
        mapUrlField.setPromptText("HTTPS ссылка на карту мира");
        discordUrlField = new TextField(config.discordUrl);
        discordUrlField.setPromptText("HTTPS приглашение Discord");
        Button save = new Button("Сохранить настройки");
        save.getStyleClass().add("play-small-button");
        save.setOnAction(event -> {
            saveCurrentSettings();
            statusLabel.setText("Настройки сохранены.");
        });
        settings.getChildren().addAll(memoryLabel, memoryRow,
                field("РАЗРЕШЕНИЕ", resolutionBox), fullscreenCheck,
                field("ПАПКА ИГРОВОГО КЛИЕНТА", path),
                field("АДРЕС МАНИФЕСТА ОБНОВЛЕНИЙ (HTTPS)", manifestUrlField),
                field("ПУБЛИЧНЫЙ КЛЮЧ ED25519 ДЛЯ ПОДПИСИ МАНИФЕСТА", manifestPublicKeyField),
                allowUnsignedManifestCheck,
                field("ВЕРСИЯ FORGE 1.20.1 (ДОЛЖНА СОВПАДАТЬ С МАНИФЕСТОМ)", forgeVersionField),
                field("MICROSOFT APPLICATION CLIENT ID", microsoftClientIdField), microsoftHint, registerMicrosoft,
                field("АДРЕС СЕРВЕРА MINECRAFT", serverAddressField),
                field("АДРЕС JSON-ЛЕНТЫ НОВОСТЕЙ", newsUrlField),
                field("АДРЕС JSON ДОСТИЖЕНИЙ", achievementsUrlField),
                field("ССЫЛКА НА КАРТУ МИРА", mapUrlField),
                field("ПРИГЛАШЕНИЕ DISCORD", discordUrlField), save);
        page.getChildren().addAll(heading, settings);
        return wrap(page);
    }

    private Node createNewsPage() {
        VBox page = pageContainer();
        VBox heading = headingBlock("Вести FINIKI", "Объявления администрации, обновления сборки и события сервера.");
        VBox feed = new VBox(10);
        feed.getStyleClass().add("feed-list");
        if (config.newsUrl.isBlank()) {
            feed.getChildren().add(emptyFeedCard("Лента новостей пока не подключена",
                    "В настройках укажи HTTPS JSON endpoint. Формат описан в README проекта."));
        } else {
            feed.getChildren().add(emptyFeedCard("Получаем вести…", "Запрашиваем опубликованную ленту FINIKI."));
            executor.submit(() -> {
                try {
                    List<RemoteFeedService.FeedItem> items = new RemoteFeedService().load(config.newsUrl, "news");
                    Platform.runLater(() -> {
                        feed.getChildren().clear();
                        if (items.isEmpty()) feed.getChildren().add(emptyFeedCard("Новых объявлений нет", "Лента доступна, но не содержит записей."));
                        for (RemoteFeedService.FeedItem item : items) feed.getChildren().add(feedCard(item));
                    });
                } catch (Exception error) {
                    Platform.runLater(() -> {
                        feed.getChildren().clear();
                        feed.getChildren().add(emptyFeedCard("Не удалось получить вести", error.getMessage()));
                        logException("Ошибка загрузки ленты новостей", error);
                    });
                }
            });
        }
        Button refresh = new Button("Обновить ленту");
        refresh.getStyleClass().add("secondary-button");
        refresh.setOnAction(event -> showPage("news", getStage(workspace)));
        page.getChildren().addAll(heading, refresh, feed);
        return wrap(page);
    }

    private Node createAchievementsPage() {
        VBox page = pageContainer();
        VBox heading = headingBlock("Зал заслуг", "Достижения и активность профиля FINIKI.");
        VBox list = new VBox(10);
        list.getStyleClass().add("feed-list");
        if (config.achievementsUrl.isBlank()) {
            list.getChildren().addAll(
                    achievementCard("Печать личности", profileComplete(), "Заполни имя, фамилию и игровой ник."),
                    achievementCard("Знак отличия", config.skinPath != null && !config.skinPath.isBlank(), "Выбери или добавь собственный скин."),
                    achievementCard("Первый поход", config.launchCount > 0, "Запусти Minecraft через лаунчер FINIKI."),
                    achievementCard("Страж сборки", Files.isRegularFile(Path.of(config.gameDirectory).resolve(".finiki/installed-manifest.json")), "Установи клиент по официальному манифесту FINIKI."));
        } else {
            list.getChildren().add(emptyFeedCard("Получаем достижения…", "Запрашиваем данные сервера FINIKI."));
            executor.submit(() -> {
                try {
                    List<RemoteFeedService.FeedItem> items = new RemoteFeedService().load(config.achievementsUrl, "achievements");
                    Platform.runLater(() -> {
                        list.getChildren().clear();
                        if (items.isEmpty()) list.getChildren().add(emptyFeedCard("Достижений пока нет", "Сервер не вернул записи."));
                        for (RemoteFeedService.FeedItem item : items) list.getChildren().add(achievementCard(item.title(), item.unlocked(), item.summary()));
                    });
                } catch (Exception error) {
                    Platform.runLater(() -> {
                        list.getChildren().clear();
                        list.getChildren().add(emptyFeedCard("Не удалось получить достижения", error.getMessage()));
                        logException("Ошибка загрузки достижений", error);
                    });
                }
            });
        }
        Button refresh = new Button("Обновить достижения");
        refresh.getStyleClass().add("secondary-button");
        refresh.setOnAction(event -> showPage("achievements", getStage(workspace)));
        page.getChildren().addAll(heading, refresh, list);
        return wrap(page);
    }

    private Node createMapPage(Stage stage) {
        VBox page = pageContainer();
        VBox heading = headingBlock("Карта мира", "Открой карту FINIKI, если администрация подключила веб-карту.");
        VBox map = card("Картография", "Локации и маршруты мира FINIKI публикуются отдельным сервисом.");
        Label info = new Label(config.mapUrl.isBlank()
                ? "Адрес карты ещё не задан. Укажи HTTPS-ссылку на карту в настройках лаунчера."
                : "Карта FINIKI готова к открытию в браузере.");
        info.setWrapText(true);
        info.getStyleClass().add("muted-text");
        Button open = new Button("Открыть карту мира");
        open.getStyleClass().add("play-small-button");
        open.setDisable(config.mapUrl.isBlank());
        open.setOnAction(event -> openConfiguredUrl(config.mapUrl, "Ссылка на карту не задана."));
        map.getChildren().addAll(info, open);
        page.getChildren().addAll(heading, map);
        return wrap(page);
    }

    private VBox emptyFeedCard(String titleText, String description) {
        VBox item = new VBox(6);
        item.getStyleClass().add("surface-card");
        Label title = new Label(titleText);
        title.getStyleClass().add("section-title");
        Label body = new Label(description == null ? "" : description);
        body.getStyleClass().add("muted-text");
        body.setWrapText(true);
        item.getChildren().addAll(title, body);
        return item;
    }

    private VBox feedCard(RemoteFeedService.FeedItem data) {
        VBox item = emptyFeedCard(data.title(), data.summary());
        if (!data.date().isBlank() || !data.category().isBlank()) {
            Label meta = new Label(String.join(" • ", java.util.stream.Stream.of(data.category(), data.date())
                    .filter(value -> value != null && !value.isBlank()).toList()));
            meta.getStyleClass().add("privacy-note");
            item.getChildren().add(meta);
        }
        if (!data.url().isBlank()) {
            Button open = new Button("Подробнее");
            open.getStyleClass().add("text-button");
            open.setOnAction(event -> openConfiguredUrl(data.url(), "Ссылка объявления не задана."));
            item.getChildren().add(open);
        }
        return item;
    }

    private VBox achievementCard(String titleText, boolean unlocked, String description) {
        VBox item = new VBox(6);
        item.getStyleClass().add("surface-card");
        HBox heading = new HBox(10);
        heading.setAlignment(Pos.CENTER_LEFT);
        Label seal = new Label(unlocked ? "✦" : "◇");
        seal.getStyleClass().add(unlocked ? "achievement-unlocked" : "achievement-locked");
        Label title = new Label(titleText);
        title.getStyleClass().add("section-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label state = new Label(unlocked ? "ПОЛУЧЕНО" : "ЕЩЁ ВПЕРЕДИ");
        state.getStyleClass().add("privacy-note");
        heading.getChildren().addAll(seal, title, spacer, state);
        Label body = new Label(description == null ? "" : description);
        body.getStyleClass().add("muted-text");
        body.setWrapText(true);
        item.getChildren().addAll(heading, body);
        return item;
    }

    private void refreshServerStatus() {
        if (serverStatusLabel == null) return;
        String address = clean(config.serverAddress);
        if (address.isBlank()) {
            serverStatusLabel.setText("Адрес сервера не указан. Настрой его в разделе «Настройки».");
            return;
        }
        serverStatusLabel.setText("Проверяем соединение с " + address + "…");
        executor.submit(() -> {
            try {
                MinecraftStatusService.ServerStatus result = new MinecraftStatusService().ping(address, 25565);
                Platform.runLater(() -> {
                    if (serverStatusLabel == null) return;
                    String players = result.onlinePlayers() >= 0
                            ? result.onlinePlayers() + "/" + result.maximumPlayers() + " игроков" : "число игроков скрыто";
                    serverStatusLabel.setText("● Сервер доступен  •  " + players + "  •  " + result.latencyMs() + " мс\n"
                            + result.version() + "\n" + result.motd());
                    log("Проверка сервера: online, " + result.latencyMs() + " мс.");
                });
            } catch (Exception error) {
                Platform.runLater(() -> {
                    if (serverStatusLabel != null) serverStatusLabel.setText("● Сервер недоступен или адрес указан неверно. " + error.getMessage());
                    log("Проверка сервера не пройдена: " + error.getMessage());
                });
            }
        });
    }

    private void openConfiguredUrl(String value, String missingMessage) {
        try {
            if (value == null || value.isBlank()) throw new IOException(missingMessage);
            URI uri = URI.create(value.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || uri.getFragment() != null)
                throw new IOException("Разрешены только HTTPS-ссылки без логина, пароля и фрагмента.");
            if (!Desktop.isDesktopSupported()) throw new IOException("Открытие браузера недоступно в этой среде.");
            Desktop.getDesktop().browse(uri);
        } catch (Exception error) {
            showError("Не удалось открыть ссылку", error.getMessage());
        }
    }

    private void startMicrosoftLogin(Stage owner) {
        saveCurrentSettings();
        if (config.microsoftClientId.isBlank()) {
            showError("Microsoft OAuth не настроен",
                    "Сначала зарегистрируй приложение FINIKI в Microsoft Entra, выбери тип Public client/native application и вставь Application (client) ID в Настройки. Пароль Microsoft лаунчер не запрашивает.");
            showPage("settings", owner);
            return;
        }
        statusLabel.setText("Подготавливаем безопасный вход Microsoft…");
        final java.util.concurrent.atomic.AtomicReference<Dialog<Void>> dialogRef = new java.util.concurrent.atomic.AtomicReference<>();
        executor.submit(() -> {
            try {
                MicrosoftAuthService auth = new MicrosoftAuthService();
                MicrosoftAuthService.DeviceCode device = auth.beginDeviceFlow(config.microsoftClientId);
                Platform.runLater(() -> dialogRef.set(showDeviceCodeDialog(owner, device)));
                MicrosoftAuthService.MinecraftAccount account = auth.completeDeviceFlow(config.microsoftClientId, device,
                        message -> Platform.runLater(() -> statusLabel.setText(message)));
                Path skin = downloadMicrosoftSkin(account);
                Platform.runLater(() -> {
                    if (dialogRef.get() != null) dialogRef.get().close();
                    currentAccount = account;
                    if (headerAccountStatus != null) headerAccountStatus.setText("●  MICROSOFT ПОДКЛЮЧЁН");
                    if (microsoftLoginButton != null) microsoftLoginButton.setText("Аккаунт: " + account.username());
                    if (accountStatusLabel != null) accountStatusLabel.setText("Minecraft Java Edition подтверждён.");
                    if (headerProfileName != null && clean(config.nickname).isBlank()) headerProfileName.setText(account.username());
                    if (skin != null) {
                        config.skinPath = skin.toString();
                        updateSkinPreviews(readSkin(skin), skin.getFileName().toString());
                    }
                    if (nicknameField != null && clean(nicknameField.getText()).isBlank()) nicknameField.setText(account.username());
                    if (clean(config.nickname).isBlank()) config.nickname = account.username();
                    saveConfig();
                    statusLabel.setText("Microsoft подключён. Профиль Minecraft: " + account.username());
                    log("Подключён Minecraft-аккаунт. Токены остаются только в памяти процесса.");
                    refreshRightRail();
                    if (activePage.equals("profile")) showPage("profile", owner);
                });
            } catch (Exception error) {
                Platform.runLater(() -> {
                    if (dialogRef.get() != null) dialogRef.get().close();
                    statusLabel.setText("Вход Microsoft не завершён: " + error.getMessage());
                    logException("Ошибка Microsoft OAuth", error);
                    showError("Не удалось подключить Minecraft-аккаунт", error.getMessage());
                });
            }
        });
    }

    private Dialog<Void> showDeviceCodeDialog(Stage owner, MicrosoftAuthService.DeviceCode device) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Вход в Microsoft");
        dialog.setHeaderText("Подтверди вход в браузере");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Label message = new Label(device.message());
        message.setWrapText(true);
        Label code = new Label(device.userCode());
        code.getStyleClass().add("device-code");
        Button copy = new Button("Скопировать код");
        copy.getStyleClass().add("secondary-button");
        copy.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(device.userCode());
            Clipboard.getSystemClipboard().setContent(content);
            statusLabel.setText("Код Microsoft скопирован.");
        });
        Button open = new Button("Открыть страницу Microsoft");
        open.getStyleClass().add("play-small-button");
        open.setOnAction(event -> openConfiguredUrl(device.verificationUri(), "Адрес входа Microsoft не получен."));
        VBox body = new VBox(12, message, code, new HBox(8, copy, open),
                new Label("Не передавай этот код другим людям. Лаунчер не получает твой пароль."));
        body.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(body);
        dialog.show();
        return dialog;
    }

    private Path downloadMicrosoftSkin(MicrosoftAuthService.MinecraftAccount account) throws Exception {
        if (account.skinUrl() == null || account.skinUrl().isBlank()) return null;
        URI uri = URI.create(account.skinUrl());
        if (!"https".equalsIgnoreCase(uri.getScheme())) return null;
        Path skinDirectory = DATA_DIRECTORY.resolve("skins");
        Files.createDirectories(skinDirectory);
        java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(15))
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).build();
        Path target = skinDirectory.resolve("microsoft-" + account.uuid() + ".png");
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(uri)
                .timeout(java.time.Duration.ofSeconds(30)).GET().build();
        java.net.http.HttpResponse<Path> response = http.send(request,
                java.net.http.HttpResponse.BodyHandlers.ofFile(target,
                        java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE,
                        java.nio.file.StandardOpenOption.TRUNCATE_EXISTING));
        if (!"https".equalsIgnoreCase(response.uri().getScheme()) || response.statusCode() != 200) {
            Files.deleteIfExists(target);
            return null;
        }
        Path skin = response.body();
        if (readSkin(skin) == null) {
            Files.deleteIfExists(skin);
            return null;
        }
        return skin;
    }

    private void disconnectMicrosoftAccount() {
        currentAccount = null;
        if (headerAccountStatus != null) headerAccountStatus.setText("●  ЛОКАЛЬНЫЙ ПРОФИЛЬ");
        if (microsoftLoginButton != null) microsoftLoginButton.setText("Войти через Microsoft");
        if (accountStatusLabel != null) accountStatusLabel.setText("Minecraft-аккаунт не подключён.");
        statusLabel.setText("Microsoft отключён. Для игрового запуска потребуется повторный вход.");
        log("Microsoft-аккаунт отключён из текущего сеанса.");
        refreshRightRail();
        showPage("profile", getStage(workspace));
    }

    private void launchGame() {
        if (gameProcess != null && gameProcess.isAlive()) {
            showError("Minecraft уже запущен", "Сначала закрой текущий экземпляр Minecraft.");
            return;
        }
        saveCurrentSettings();
        if (config.manifestUrl == null || config.manifestUrl.isBlank()) {
            showError("Сборка FINIKI не настроена", "Администрация должна указать HTTPS-манифест и публичный ключ подписи в настройках. Запуск без проверки обязательной сборки запрещён.");
            showPage("settings", getStage(workspace));
            return;
        }
        if (currentAccount == null) {
            showError("Требуется аккаунт Microsoft", "Войди через Microsoft в разделе «Профиль». Нужен аккаунт с Minecraft: Java Edition.");
            showPage("profile", getStage(workspace));
            return;
        }
        if (launchButton != null) launchButton.setDisable(true);
        statusLabel.setText("Подготавливаем клиент FINIKI к запуску…");
        executor.submit(() -> {
            try {
                Path gameRoot = Path.of(config.gameDirectory).toAbsolutePath().normalize();
                Files.createDirectories(gameRoot);
                Platform.runLater(() -> statusLabel.setText("Проверяем обязательные файлы FINIKI…"));
                UpdateService updater = new UpdateService(GSON);
                UpdateService.UpdatePlan plan = updater.check(config.manifestUrl, gameRoot,
                        config.manifestPublicKey, false);
                if (plan.hasChanges()) {
                    Platform.runLater(() -> statusLabel.setText("Обновляем сборку FINIKI: " + plan.downloads().size() + " файлов…"));
                    updater.apply(plan, message -> Platform.runLater(() -> log(message)));
                }

                ForgeClientService forge = new ForgeClientService();
                String requestedForge = plan.manifest().forge();
                String configuredForge = clean(config.forgeVersion);
                if (!configuredForge.isBlank() && !configuredForge.equals(requestedForge)) {
                    throw new IOException("Выбранная Forge " + configuredForge + " не совпадает с версией "
                            + requestedForge + " из подписанного манифеста FINIKI. Очисти поле версии Forge в настройках.");
                }
                config.forgeVersion = requestedForge;
                saveConfig();
                String forgeId = forge.findInstalledForge(gameRoot, requestedForge);
                if (forgeId == null) {
                    forgeId = forge.installClient(gameRoot, requestedForge,
                            message -> Platform.runLater(() -> statusLabel.setText(message)));
                }
                currentForgeVersion = forgeId;
                String installedId = forgeId;
                Process process = forge.launch(gameRoot, installedId, currentAccount, config.microsoftClientId,
                        config.memoryGb, config.resolution, config.fullscreen,
                        message -> Platform.runLater(() -> statusLabel.setText(message)));
                config.launchCount++;
                config.lastLaunchText = java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
                lastLaunchText = config.lastLaunchText;
                saveConfig();
                Process running = process;
                gameProcess = process;
                Platform.runLater(() -> {
                    statusLabel.setText("Minecraft запущен через " + installedId + ". Журнал игры: "
                            + gameRoot.resolve("logs/finiki-launcher.log"));
                    log("Запущен процесс Minecraft PID " + running.pid() + ".");
                    if (launchButton != null) launchButton.setDisable(false);
                });
                process.onExit().thenAccept(exited -> Platform.runLater(() -> {
                    gameProcess = null;
                    statusLabel.setText("Minecraft завершил работу (код " + exited.exitValue() + ").");
                    log("Процесс Minecraft завершён с кодом " + exited.exitValue() + ".");
                }));
            } catch (Exception error) {
                Platform.runLater(() -> {
                    statusLabel.setText("Запуск остановлен: " + error.getMessage());
                    logException("Не удалось запустить Minecraft", error);
                    showError("Не удалось запустить FINIKI", error.getMessage());
                    if (launchButton != null) launchButton.setDisable(false);
                });
            }
        });
    }

    private boolean isRequiredManagedContent(Path file) {
        try {
            Path root = Path.of(config.gameDirectory).toAbsolutePath().normalize();
            Path absolute = file.toAbsolutePath().normalize();
            if (!absolute.startsWith(root)) return false;
            String relative = root.relativize(absolute).toString().replace('\\', '/');
            if (relative.endsWith(".disabled")) relative = relative.substring(0, relative.length() - ".disabled".length());
            Path installed = root.resolve(".finiki/installed-manifest.json");
            if (!Files.isRegularFile(installed)) return false;
            UpdateService.Manifest manifest = GSON.fromJson(Files.readString(installed), UpdateService.Manifest.class);
            if (manifest == null || manifest.files() == null) return false;
            String target = relative;
            return manifest.files().stream().anyMatch(entry -> entry.required()
                && entry.path().replace('\\', '/').equalsIgnoreCase(target));
        } catch (Exception ignored) {
            return false;
        }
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
        Button diagnostics = new Button("Собрать пакет диагностики…");
        diagnostics.getStyleClass().add("play-small-button");
        diagnostics.setOnAction(event -> createDiagnosticArchive(getStage(workspace)));
        Button openConfig = new Button("Открыть папку данных FINIKI");
        openConfig.getStyleClass().add("secondary-button");
        openConfig.setOnAction(event -> {
            try {
                Files.createDirectories(DATA_DIRECTORY);
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(DATA_DIRECTORY.toFile());
            } catch (Exception error) { showError("Не удалось открыть папку FINIKI", error.getMessage()); }
        });
        page.getChildren().addAll(heading, logArea, new HBox(8, openLog, diagnostics, openConfig));
        return wrap(page);
    }

    private void createDiagnosticArchive(Stage stage) {
        Alert consent = new Alert(Alert.AlertType.CONFIRMATION);
        consent.setTitle("Пакет диагностики FINIKI");
        consent.setHeaderText("Перед созданием архива проверь состав данных");
        consent.setContentText("В архив войдут журнал лаунчера, журнал последнего запуска Minecraft и сведения о версиях Java/Windows. Имя, фамилия, ник, Discord, Client ID и токены аккаунта удаляются из текста журналов. Папки профиля и launcher.json не добавляются. В журналах могут остаться технические пути и сообщения об ошибках. Архив никуда не отправляется автоматически.");
        if (consent.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Сохранить диагностический архив FINIKI");
        chooser.setInitialFileName("FINIKI-Diagnostics-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".zip");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP-архив", "*.zip"));
        var selected = chooser.showSaveDialog(stage);
        if (selected == null) return;
        Path gameLog = Path.of(config.gameDirectory).resolve("logs/finiki-launcher.log");
        String system = "FINIKI Launcher " + APP_VERSION + System.lineSeparator()
                + "Minecraft: " + MINECRAFT_VERSION_LABEL + System.lineSeparator()
                + "Java: " + System.getProperty("java.version") + System.lineSeparator()
                + "Java VM: " + System.getProperty("java.vm.name") + System.lineSeparator()
                + "OS: " + System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch") + ")" + System.lineSeparator()
                + "Forge: " + (config.forgeVersion == null || config.forgeVersion.isBlank() ? "из манифеста" : config.forgeVersion) + System.lineSeparator()
                + "Папка игры настроена: " + (!config.gameDirectory.isBlank()) + System.lineSeparator();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(selected.toPath()))) {
            zip.putNextEntry(new ZipEntry("system.txt"));
            zip.write(system.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
            addDiagnosticFile(zip, LOG_FILE, "launcher.log");
            addDiagnosticFile(zip, gameLog, "minecraft-launcher.log");
            statusLabel.setText("Диагностический архив сохранён: " + selected.getName());
            log("Создан диагностический архив: " + selected.getAbsolutePath());
        } catch (IOException error) {
            showError("Не удалось создать диагностический архив", error.getMessage());
            logException("Ошибка подготовки диагностики", error);
        }
    }

    private void addDiagnosticFile(ZipOutputStream zip, Path source, String entryName) throws IOException {
        if (!Files.isRegularFile(source)) return;
        String text = Files.readString(source);
        text = sanitizeDiagnosticText(text);
        zip.putNextEntry(new ZipEntry(entryName));
        zip.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private String sanitizeDiagnosticText(String text) {
        List<String> privateValues = List.of(config.firstName, config.lastName, config.nickname, config.discord,
                config.microsoftClientId, System.getProperty("user.name"),
                currentAccount == null ? "" : currentAccount.username());
        String sanitized = text;
        for (String value : privateValues) {
            if (value != null && !value.isBlank()) sanitized = sanitized.replace(value, "<скрыто>");
        }
        sanitized = sanitized.replaceAll("(?i)(access_token|refresh_token|device_code|client_secret|user_code)=([^\\s&]+)", "$1=<скрыто>");
        return sanitized.replaceAll("(?i)Bearer\\s+[A-Za-z0-9._~+/-]+=*", "Bearer <скрыто>");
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
        if (!url.startsWith("https://")) {
            statusLabel.setText("Адрес манифеста должен начинаться с HTTPS://.");
            return;
        }
        Path directory = Path.of(config.gameDirectory);
        setBusy(true);
        currentPlan = null;
        installButton.setDisable(true);
        log("Проверка обновлений клиента.");
        executor.submit(() -> {
            try {
                UpdateService.UpdatePlan plan = new UpdateService(GSON).check(url, directory, config.manifestPublicKey, config.allowUnsignedManifest);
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


    private void saveCurrentSettings() {
        if (gameDirectoryField != null) config.gameDirectory = clean(gameDirectoryField.getText());
        if (manifestUrlField != null) config.manifestUrl = clean(manifestUrlField.getText());
        if (memorySlider != null) config.memoryGb = (int) Math.round(memorySlider.getValue());
        if (resolutionBox != null && resolutionBox.getValue() != null) config.resolution = resolutionBox.getValue();
        if (fullscreenCheck != null) config.fullscreen = fullscreenCheck.isSelected();
        if (manifestPublicKeyField != null) config.manifestPublicKey = clean(manifestPublicKeyField.getText());
        if (allowUnsignedManifestCheck != null) config.allowUnsignedManifest = allowUnsignedManifestCheck.isSelected();
        if (forgeVersionField != null) config.forgeVersion = clean(forgeVersionField.getText());
        if (microsoftClientIdField != null) config.microsoftClientId = clean(microsoftClientIdField.getText());
        if (serverAddressField != null) config.serverAddress = clean(serverAddressField.getText());
        if (newsUrlField != null) config.newsUrl = clean(newsUrlField.getText());
        if (achievementsUrlField != null) config.achievementsUrl = clean(achievementsUrlField.getText());
        if (mapUrlField != null) config.mapUrl = clean(mapUrlField.getText());
        if (discordUrlField != null) config.discordUrl = clean(discordUrlField.getText());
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
                    if (loaded.microsoftClientId == null) loaded.microsoftClientId = "";
                    if (loaded.manifestPublicKey == null) loaded.manifestPublicKey = "";
                    if (loaded.serverAddress == null) loaded.serverAddress = "";
                    if (loaded.newsUrl == null) loaded.newsUrl = "";
                    if (loaded.achievementsUrl == null) loaded.achievementsUrl = "";
                    if (loaded.mapUrl == null) loaded.mapUrl = "";
                    if (loaded.discordUrl == null) loaded.discordUrl = "";
                    if (loaded.forgeVersion == null) loaded.forgeVersion = "";
                    lastLaunchText = loaded.lastLaunchText == null || loaded.lastLaunchText.isBlank() ? "не проводился" : loaded.lastLaunchText;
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

    private String forgeDisplay() {
        return config == null || config.forgeVersion == null || config.forgeVersion.isBlank()
                ? "Forge из манифеста" : "Forge " + config.forgeVersion;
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
        private String microsoftClientId = "";
        private String manifestPublicKey = "";
        private boolean allowUnsignedManifest;
        private String serverAddress = "";
        private String newsUrl = "";
        private String achievementsUrl = "";
        private String mapUrl = "";
        private String discordUrl = "";
        private String forgeVersion = "";
        private long launchCount;
        private String lastLaunchText = "не проводился";
    }
}
