; Version portable de TvSama : un seul .exe, sans installation. Construit par : ./gradlew -p windows windowsPortable
; Au premier lancement, l'application est décompressée une fois dans %LOCALAPPDATA%\TvSama\portable\<compilation> ;
; ensuite, l'exe la lance directement. Ni raccourci, ni registre, ni désinstallation.
; AppVersion, PortableId, ImageDir et OutputDir sont passés par la tâche Gradle.

[Setup]
AppId={{3D7A9C41-5B2E-4F86-A1D0-6C8E2B9F4A17}
AppName=TvSama
AppVersion={#AppVersion}
AppPublisher=TvSama
VersionInfoVersion={#AppVersionNumeric}
VersionInfoProductName=TvSama
VersionInfoDescription=TvSama (portable)
PrivilegesRequired=lowest
DefaultDirName={localappdata}\TvSama\portable\{#PortableId}
UsePreviousAppDir=no
DisableWelcomePage=yes
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
DisableFinishedPage=yes
Uninstallable=no
CreateUninstallRegKey=no
UpdateUninstallLogAppName=no
CloseApplications=no
RestartApplications=no
OutputDir={#OutputDir}
OutputBaseFilename=TvSama-{#AppVersion}-windows-portable
SetupIconFile={#ImageDir}\TvSama.ico
Compression=lzma2/max
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
WizardStyle=modern

[Languages]
Name: "french"; MessagesFile: "compiler:Languages\French.isl"

[Messages]
SetupWindowTitle=TvSama
WizardInstalling=Premier lancement
InstallingLabel=Préparation de TvSama sur ce PC. Cela ne se fait qu'une fois par version.

[Files]
Source: "{#ImageDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Run]
; L'application reçoit le chemin de ce fichier : sa mise à jour le remplace sur place.
Filename: "{app}\TvSama.exe"; Parameters: "--portable=""{srcexe}"" {code:LinkArgument}"; Flags: nowait

[Code]
function AppExe: String;
begin
  Result := ExpandConstant('{localappdata}\TvSama\portable\{#PortableId}\TvSama.exe');
end;

{ Lien tvsama://… passé à l'exe (QR de la télécommande), transmis à l'application. }
function LinkArgument(Param: String): String;
var
  I: Integer;
begin
  Result := '';
  for I := 1 to ParamCount do
    if Pos('tvsama://', Lowercase(ParamStr(I))) = 1 then Result := '"' + ParamStr(I) + '"';
end;

{ Déjà décompressée : on la lance sans rien afficher. }
function InitializeSetup: Boolean;
var
  Code: Integer;
begin
  Result := True;
  if FileExists(AppExe) then begin
    Exec(AppExe, '--portable="' + ExpandConstant('{srcexe}') + '" ' + LinkArgument(''), '', SW_SHOWNORMAL, ewNoWait, Code);
    Result := False;
  end;
end;

{ Inno affiche toujours « Prêt à installer » quand aucune page ne la précède : un clic sur
  Suivant, traité dès que la fenêtre s'affiche, passe directement à la décompression. }
procedure CurPageChanged(CurPageID: Integer);
begin
  if CurPageID = wpReady then PostMessage(WizardForm.NextButton.Handle, $00F5, 0, 0);
end;

{ Empreinte du paquet (ce fichier) : l'application la compare à celle de la release, comme l'APK sur Android. }
procedure WritePackageHash;
begin
  SaveStringToFile(ExpandConstant('{app}\package.sha256'), GetSHA256OfFile(ExpandConstant('{srcexe}')), False);
end;

{ Les compilations précédentes ne servent plus : on libère leur place. }
procedure CurStepChanged(CurStep: TSetupStep);
var
  Found: TFindRec;
  Base: String;
begin
  if CurStep <> ssPostInstall then Exit;
  WritePackageHash;
  Base := ExpandConstant('{localappdata}\TvSama\portable\');
  if FindFirst(Base + '*', Found) then
    try
      repeat
        if ((Found.Attributes and FILE_ATTRIBUTE_DIRECTORY) <> 0) and (Found.Name <> '.') and (Found.Name <> '..')
            and (CompareText(Found.Name, '{#PortableId}') <> 0) then
          DelTree(Base + Found.Name, True, True, True);
      until not FindNext(Found);
    finally
      FindClose(Found);
    end;
end;
