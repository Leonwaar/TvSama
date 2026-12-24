; Installateur Windows de TvSama (Inno Setup). Construit par : ./gradlew -p windows windowsInstaller
; ImageDir, OutputDir et AppVersion sont passés par la tâche Gradle.

[Setup]
AppId={{8F2C1B9E-6A4D-4D7E-9B3F-2A6C5E1D7B40}
AppName=TvSama
AppVersion={#AppVersion}
AppVerName=TvSama {#AppVersion}
AppPublisher=TvSama
VersionInfoVersion={#AppVersionNumeric}
VersionInfoProductName=TvSama
; Installation par utilisateur : pas de droits administrateur, mises à jour silencieuses possibles.
PrivilegesRequired=lowest
DefaultDirName={localappdata}\Programs\TvSama
DisableProgramGroupPage=yes
DisableDirPage=auto
DisableReadyPage=yes
OutputDir={#OutputDir}
OutputBaseFilename=TvSama-{#AppVersion}-windows-setup
SetupIconFile={#ImageDir}\TvSama.ico
UninstallDisplayIcon={app}\TvSama.exe
UninstallDisplayName=TvSama
Compression=lzma2/max
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
WizardStyle=modern
CloseApplications=force
RestartApplications=no

[Languages]
Name: "french"; MessagesFile: "compiler:Languages\French.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[InstallDelete]
; Une mise à jour remplace entièrement l'application (anciens jars, Java et VLC).
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\vlc"

[Files]
Source: "{#ImageDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\TvSama"; Filename: "{app}\TvSama.exe"; IconFilename: "{app}\TvSama.ico"
Name: "{autodesktop}\TvSama"; Filename: "{app}\TvSama.exe"; IconFilename: "{app}\TvSama.ico"; Tasks: desktopicon

[Registry]
; Liens de liaison tvsama://pair/… (QR de la télécommande), comme l'intent Android.
Root: HKCU; Subkey: "Software\Classes\tvsama"; ValueType: string; ValueName: ""; ValueData: "URL:TvSama"; Flags: uninsdeletekey
Root: HKCU; Subkey: "Software\Classes\tvsama"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\tvsama\DefaultIcon"; ValueType: string; ValueName: ""; ValueData: "{app}\TvSama.exe,0"
Root: HKCU; Subkey: "Software\Classes\tvsama\shell\open\command"; ValueType: string; ValueName: ""; ValueData: """{app}\TvSama.exe"" ""%1"""

[Run]
; Aussi en mode silencieux : la mise à jour depuis l'application relance TvSama.
Filename: "{app}\TvSama.exe"; Description: "{cm:LaunchProgram,TvSama}"; Flags: nowait postinstall

[UninstallDelete]
Type: filesandordirs; Name: "{app}"

[Code]
{ Empreinte du paquet (ce fichier) : l'application la compare à celle de la release, comme l'APK sur Android. }
procedure WritePackageHash;
begin
  SaveStringToFile(ExpandConstant('{app}\package.sha256'), GetSHA256OfFile(ExpandConstant('{srcexe}')), False);
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if CurStep = ssPostInstall then WritePackageHash;
end;
