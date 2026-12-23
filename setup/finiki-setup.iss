#ifndef AppVersion
  #define AppVersion "1.0.2"
#endif

[Setup]
AppId={{8F9D0C88-E0A1-4B9D-AF71-8C818D701A41}
AppName=FINIKI Launcher
AppMutex=FINIKI.Launcher.Instance
AppVersion={#AppVersion}
AppVerName=FINIKI Launcher {#AppVersion}
AppPublisher=FINIKI
AppPublisherURL=https://github.com/gptchat7374-crypto/Finiki
AppSupportURL=https://github.com/gptchat7374-crypto/Finiki/issues
DefaultDirName={localappdata}\Programs\FINIKI Launcher
DefaultGroupName=FINIKI Launcher
DisableProgramGroupPage=yes
DisableDirPage=no
PrivilegesRequired=lowest
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
WizardStyle=modern
WizardResizable=yes
SetupIconFile=..\assets\finiki.ico
WizardImageFile=..\assets\wizard-image.bmp
WizardSmallImageFile=..\assets\wizard-small.bmp
UninstallDisplayIcon={app}\FINIKI Launcher.exe
OutputDir=..\build\installer-output
OutputBaseFilename=FINIKI-Launcher-{#AppVersion}-Setup
Compression=lzma2/ultra64
SolidCompression=yes
ShowLanguageDialog=no
CloseApplications=yes
RestartApplications=no
VersionInfoVersion={#AppVersion}.0
VersionInfoCompany=FINIKI
VersionInfoDescription=Установщик FINIKI Launcher
VersionInfoProductName=FINIKI Launcher

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"

[Messages]
WelcomeLabel1=Установка FINIKI Launcher
WelcomeLabel2=Мастер установит лаунчер FINIKI на этот компьютер.%n%nВы сможете выбрать папку установки и нужные ярлыки.
FinishedHeadingLabel=Установка FINIKI Launcher завершена
FinishedLabel=Лаунчер FINIKI установлен. Можно открыть его сразу или завершить мастер установки.

[Tasks]
Name: "startmenuicon"; Description: "Создать ярлык в меню «Пуск»"; GroupDescription: "Ярлыки:"; Flags: checkedonce
Name: "desktopicon"; Description: "Создать ярлык на рабочем столе"; GroupDescription: "Ярлыки:"; Flags: checkedonce

[Files]
Source: "..\build\app-image\FINIKI Launcher\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\FINIKI Launcher"; Filename: "{app}\FINIKI Launcher.exe"; Tasks: startmenuicon
Name: "{autodesktop}\FINIKI Launcher"; Filename: "{app}\FINIKI Launcher.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\FINIKI Launcher.exe"; Description: "Запустить FINIKI Launcher после завершения установки"; Flags: postinstall nowait skipifsilent
