# TvSama pour Windows et Linux

La version Windows est l'application Android elle-même : les sources de `app/` et de
`streamflix/` sont compilées telles quelles pour le bureau (Kotlin JVM et Compose
Multiplatform). Seuls quelques fichiers propres à Android sont remplacés par un équivalent
de même rôle. Les écrans, la recherche, les sources, les règles VF/VOSTFR, la télécommande
et les téléchargements sont donc ceux de la télévision.

## Installer

- `TvSama-X.Y.Z-windows-setup.exe` : installation par utilisateur dans
  `%LOCALAPPDATA%\Programs\TvSama`, sans droits administrateur, avec un raccourci dans le menu
  Démarrer (et sur le bureau, en option) et les liens `tvsama://` du QR de la télécommande.
- `TvSama-X.Y.Z-windows-portable.exe` : la même application en un seul fichier, sans
  installation. Au premier lancement, elle se décompresse une fois dans
  `%LOCALAPPDATA%\TvSama\portable` (fenêtre « Premier lancement ») ; ensuite, l'exe l'ouvre
  directement. Ni raccourci, ni registre, ni désinstallation : supprimer l'exe et ce dossier
  suffit. Sa mise à jour remplace l'exe sur place, sous le même nom.

Les données (bibliothèque, réglages, téléchargements, cookies des sites validés) sont dans
`%APPDATA%\TvSama`. La désinstallation les conserve.

Les mises à jour suivent le même principe qu'Android : l'application trouve l'installateur
Windows dans la dernière release GitHub, le télécharge, vérifie son empreinte, puis se ferme le
temps de l'installation silencieuse et se relance.

## Utilisation

Le PC se comporte comme un téléviseur : l'interface est la même et s'adapte à la fenêtre. On
s'assoit plus près d'un écran d'ordinateur que d'une télévision : elle s'affiche par défaut à
60 % de sa taille TV (grille de 1600 × 900 dp au lieu de 960 × 540), soit 8 affiches par ligne.
Ctrl + / Ctrl − change la taille, de 50 à 125 %, Ctrl 0 revient à 60 % ; le choix est gardé.

| Touche | Action |
| --- | --- |
| Flèches | Croix directionnelle |
| Entrée | OK |
| Échap | Retour |
| Menu contextuel | Menu |
| F11 | Plein écran |
| Ctrl + / Ctrl − / Ctrl 0 | Taille de l'interface (aussi Ctrl + molette) |

La souris marche aussi. Le téléphone se jumelle comme avec la télévision (même Wi-Fi, QR
de la page Télécommande). Windows peut demander d'autoriser TvSama sur le réseau privé au
premier lancement : c'est nécessaire pour la télécommande.

## Ce qui remplace Android

| Android | Windows |
| --- | --- |
| Media3 / ExoPlayer | libVLC 3 (vlcj), image rendue dans Compose ; proxy local pour les en-têtes HTTP |
| WebView (validation des sites, capture des flux) | Chromium intégré (JCEF), téléchargé au premier besoin dans `%APPDATA%\TvSama\jcef` |
| Room sur SQLite Android | Room avec SQLite intégré |
| libtorrent4j (Android) | libtorrent4j pour Windows |
| Notifications | Notifications de la zone de notification |
| Installation de l'APK | Installateur Inno Setup silencieux |
| Polices du système | Roboto et Noto Symbols fournies (licence OFL) |

Le code partagé avec Android n'est pas modifié pour le bureau. Les fichiers exclus de la
compilation sont listés dans `shared-excludes.txt`, et leurs remplaçants sont dans
`src/main/kotlin` (même paquet, même API). Les classes Android utilisées par le code
partagé sont réimplémentées dans `src/main/java/android` et `src/main/kotlin/android`.

## Compiler

Prérequis : JDK 17. Depuis le dossier `TvSama_fixed/` :

```bash
./gradlew -p windows run                  # lancer sur ce PC (Windows ou Linux)
./gradlew -p windows test                 # tests du bureau
./gradlew -p windows windowsInstaller     # build/windows/TvSama-X.Y.Z-windows-setup.exe
./gradlew -p windows windowsPortable      # build/windows/TvSama-X.Y.Z-windows-portable.exe
./gradlew -p windows windowsImage         # build/windows/image/TvSama, sans archive
```

Les clés (TMDb, etc.) viennent des mêmes endroits que pour Android : `~/.gradle/gradle.properties`,
`local.properties` ou les variables d'environnement. Elles ne sont jamais écrites dans le dépôt.

Le paquet Windows peut se construire sous Linux. Il faut alors ces outils, dans
`../../outils/windows-dl` ou le dossier donné par `-PwindowsTools=…` :

```
jdk/jdk-17.x+y/        JDK 17 pour Windows décompressé (jmods et lanceur), même version que le JDK local
vlc/vlc-3.0.x/         VLC 3 pour Windows 64 bits décompressé
innosetup-*.exe        installateur d'Inno Setup, installé une fois sous Wine dans wineprefix/
```

Sous Windows, le JDK qui lance Gradle et `ISCC.exe` (dans le `PATH`, ou `-PinnoCompiler=…`)
suffisent ; seul VLC est à fournir. Le workflow `.github/workflows/windows-desktop.yml` fait
exactement cela, et joint l'installateur et la version portable aux releases publiées.

Le paquet contient :

- `TvSama.exe` : le lanceur de jpackage, avec l'icône et la version de TvSama ;
- `runtime/` : Java 17 réduit aux modules utilisés (jlink) ;
- `app/` : les jars de l'application, avec seulement les icônes Material qu'elle utilise ;
- `vlc/` : libVLC sans interface, encodeurs ni modules de capture.

## Linux

Le même module construit la version Linux : une AppImage, un seul fichier sans installation.

```bash
./gradlew -p windows linuxAppImage        # build/linux/TvSama-X.Y.Z-linux-x86_64.AppImage
```

Il faut `mksquashfs` (paquet `squashfs-tools`), libVLC (`vlc-bin`, `vlc-plugin-base`) et le
runtime AppImage `runtime-x86_64` de [AppImage/type2-runtime](https://github.com/AppImage/type2-runtime)
dans `../../outils/linux-dl` (ou `-PlinuxTools=…`). L'AppImage reprend le Java, la glibc et
le libVLC de la machine qui la construit : construite sur Ubuntu 22.04 (workflow
`.github/workflows/linux-desktop.yml`), elle tourne sur Ubuntu 22.04 et les distributions plus
récentes. Les pilotes graphiques, le son (PulseAudio ou PipeWire), les polices et X11/Wayland
restent ceux du système.

- Données : `~/.local/share/TvSama` (ou `$XDG_DATA_HOME/TvSama`), conservées d'une version à
  l'autre.
- Mise à jour : l'application trouve l'AppImage dans la dernière release, vérifie son empreinte
  et remplace le fichier sur place, sous le même nom, puis se relance.
- Sans FUSE (certains conteneurs) : `APPIMAGE_EXTRACT_AND_RUN=1 ./TvSama-….AppImage`.

## Vérifié

Sous Wine 11 (bureau virtuel 1920 × 1080), avec l'installateur construit sous Linux et le Java
Windows qu'il contient :

- installation silencieuse et relance ; accueil, recherche, fiche, Réglages ;
- lecture HLS (Movix), TV en direct (TF1), fichier local (adresse `file:///`) ;
- téléchargements : taille réellement occupée, espace libéré à l'annulation ;
- Chromium intégré : interception d'un flux, `evaluateJavascript`, interface JavaScript
  (`gradlew -p windows webSmoke`), et la fenêtre de validation d'un site sur une page locale :
  « J'ai validé · réessayer » relit la page, garde la session et relance la recherche ;
- télécommande sur l'adresse Wi-Fi du PC : un téléphone simulé avec le client de l'application
  (`gradlew -p windows remoteSmoke`) se jumelle par l'adresse du QR, lit l'état, synchronise la
  bibliothèque et ouvre un film, que la TV lance ; et l'application Android elle-même (APK
  v1.24.1 sous Waydroid) se jumelle par le lien `tvsama://pair`, affiche « Télévision
  connectée », et « Reprendre sur la télévision » lance le film sur l'exe ;
- mise à jour : vraie API GitHub et vrai téléchargement de release (redirections, taille,
  empreinte) ; puis, avec une release simulée en local (proxy HTTPS d'essai, code inchangé),
  le parcours complet dans l'interface : « Mise à jour v1.24.2 » s'affiche et choisit
  l'installateur Windows plutôt que l'APK, « Mettre à jour » télécharge (redirection vers le
  serveur des fichiers), vérifie, ferme TvSama, Inno Setup installe et relance, et la nouvelle
  version ne repropose pas la release ;
- version portable : premier lancement sans assistant (décompression en une quinzaine de
  secondes, puis l'application s'ouvre), relance en une seconde ; bibliothèque, historique et
  recherches récentes conservés d'un lancement à l'autre ; mise à jour depuis une release
  simulée : l'exe est remplacé sur place sous le même nom, l'ancienne version décompressée est
  supprimée, l'application se relance avec les mêmes données et ne repropose pas la release ;
- jumelage par QR : le QR affiché par l'exe, lu comme par un appareil photo, ouvre la page de
  l'exe dans le navigateur Android (Waydroid), qui lance TvSama ; la page Télécommande affiche
  « Télévision connectée » avec l'historique de l'exe, et « Reprendre sur la télévision » lance
  le film sur l'exe ;
- décodage matériel : libVLC essaie D3D11VA puis DXVA2 (mode copie) et revient au décodage
  logiciel quand le pilote ne décode pas, ce qui est le cas sous Wine. Le même lecteur sous
  Linux décode sur le GPU (NVIDIA VDPAU) avec cette option, et en logiciel sans elle.

Pour voir le choix du décodeur sur un PC Windows : `-Dtvsama.debugPlayer=2` dans
`app\TvSama.cfg` écrit le journal de libVLC.

Pour publier : le workflow joint l'installateur aux releases publiées ; il lui faut le secret
`TMDB_READ_TOKEN` du dépôt (le même jeton que pour Android).
