<p align="center">
  <img src="docs/assets/banner.png" alt="TvSama" width="820">
</p>

<p align="center">
  <img alt="Version" src="https://img.shields.io/badge/version-v2.0.4-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Android" src="https://img.shields.io/badge/Android%20TV%20%26%20t%C3%A9l%C3%A9phone-6.0%2B-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Plateformes" src="https://img.shields.io/badge/aussi-Windows%20%26%20Linux-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Licence" src="https://img.shields.io/badge/licence-Apache%202.0-C8F36B?style=flat-square&labelColor=080A0B">
</p>

<p align="center">
  <a href="https://github.com/Leonwaar/TvSama/releases/latest"><b>Télécharger</b></a> ·
  <a href="#fonctionnalités">Fonctionnalités</a> ·
  <a href="#installer-sur-une-télévision">Installer sur une TV</a> ·
  <a href="#compiler">Compiler</a> ·
  <a href="#structure-du-dépôt">Structure</a>
</p>

TvSama rassemble des catalogues francophones de films, séries, animés et chaînes en
direct, et les lit dans son propre lecteur. L'application se pilote entièrement à la
télécommande et reste fluide sur du matériel modeste, comme un vidéoprojecteur peu
puissant. Sur téléphone, elle sert aussi de télécommande pour la télévision.

<table>
  <tr>
    <td><img src="docs/assets/screens/accueil.jpg" alt="Accueil"></td>
    <td><img src="docs/assets/screens/fiche.jpg" alt="Fiche d'une série"></td>
  </tr>
  <tr>
    <td align="center"><sub>Accueil : à l'affiche, reprises, suggestions</sub></td>
    <td align="center"><sub>Fiche : note, genres, saisons datées, VF ou VOSTFR</sub></td>
  </tr>
  <tr>
    <td><img src="docs/assets/screens/recherche.jpg" alt="Recherche"></td>
    <td><img src="docs/assets/screens/reglages.jpg" alt="Réglages"></td>
  </tr>
  <tr>
    <td align="center"><sub>Recherche sur toutes les sources à la fois</sub></td>
    <td align="center"><sub>Réglages</sub></td>
  </tr>
</table>

## Fonctionnalités

### Catalogue
- Accueil par catégories : Films, Séries, Animation, TV, Diffusions en direct.
- **Au cinéma** : les films à l'affiche, quelques sorties récentes dont tout le monde parle
  (films et nouvelles séries) et les prochaines sorties.
- **Rien que pour vous** : des suggestions tirées de ce que vous regardez, de Ma liste et
  de vos téléchargements. Les programmes télé et les catalogues régionaux que vous ne
  suivez pas en sont écartés.
- **Mixer** : combinez ambiance, format, époque, note et durée pour trouver le film de la soirée.
- Des dizaines de fournisseurs intégrés pour les films, les séries et les animés.
- Les adresses des sites changent souvent : TvSama les retrouve seul (OùStreamer, puis
  AdressesDirect et FMHY en secours) et les vérifie en arrière-plan quand l'application
  est au repos.

### Recherche
- Interroge toutes les sources activées en même temps et classe les résultats par pertinence.
- Écarte les résultats sans rapport avec la recherche, au lieu de remplir la page.
- Les résultats qui arrivent en retard s'ajoutent à la fin, sans déplacer la sélection.
- Recherche vocale et recherches récentes.

### Fiches
- Synopsis en français, années, genres et note IMDb.
- Année de sortie de chaque saison, et date prévue pour une saison à venir.
- VF ou VOSTFR au choix. Une VOSTFR n'est proposée que si des sous-titres français sont confirmés.
- Progression par épisode et titres similaires.

### Lecture
- Lecteur natif Media3 (HLS, DASH, MP4). Pas de navigateur, pas de page web intégrée.
- Source automatique : la meilleure qualité, puis la plus rapide. Si un serveur échoue,
  le suivant prend le relais.
- Saut du générique, épisode suivant automatique, reprise là où vous vous étiez arrêté.
- Sous-titres français, égaliseur de volume, mise en veille, assombrissement en pause,
  image dans l'image et Chromecast.
- Sources torrent en option, lues en continu ; l'épisode suivant se précharge quand
  l'appareil a de la marge.

### TV en direct
- Chaînes françaises et événements sportifs, avec un rappel dix minutes avant le début.

### Bibliothèque
- Reprendre, Ma liste et historique.
- Téléchargement d'un épisode ou d'une saison entière, pour regarder hors ligne.
- Export et restauration de la bibliothèque.

### Télécommande sur téléphone

<img src="docs/assets/screens/telecommande.jpg" alt="Télécommande sur téléphone" width="260" align="right">

- Le téléphone cherche les appareils TvSama du Wi-Fi (télévision, PC Windows ou Linux) :
  on en touche un, on autorise sur l'écran, le même code s'affiche des deux côtés. Le QR
  code reste possible. Si l'adresse de la télévision change, le téléphone la retrouve seul.
- Lecture et pause, ±15 secondes, épisode précédent ou suivant, volume.
- Changement de source et minuteur de mise en veille depuis le téléphone.
- Le téléphone cherche les sources et prépare l'épisode suivant : la télévision n'a plus
  qu'à lire.
- Historique et Ma liste partagés dans les deux sens. Ils ne sont échangés que lorsqu'ils
  changent, la télévision ne fait rien le reste du temps.

<br clear="right">

### Appareils peu puissants
- Mode « Appareil peu puissant », détecté automatiquement : moins d'animations, moins
  de requêtes simultanées, mémoire libérée dès qu'elle ne sert plus.
- Les tâches de fond n'ont lieu que lorsque l'application ne fait rien d'autre.

### Sans entretien
- Adresses des sites retrouvées seules (annuaires, wiki FMHY y compris depuis GitHub, redirections,
  adresses numérotées suivantes, anciennes adresses), toujours vérifiées sur le vrai catalogue.
- Sites notés d'après ce qu'ils font réellement : ceux qui répondent passent devant, ceux qui sont
  morts depuis des jours sont mis en sommeil puis réessayés.
- Torrents depuis plusieurs extensions Stremio à la fois, nouvelles extensions découvertes seules,
  trackers renouvelés chaque semaine.
- Détails et limites : [docs/AUTONOMIE.md](docs/AUTONOMIE.md).

### Mises à jour
- L'application vérifie les versions publiées dans les
  [Releases](https://github.com/Leonwaar/TvSama/releases) de ce dépôt et propose de les installer.

## Installation

### Téléphone ou tablette Android

1. Téléchargez `app-universal-release.apk` depuis les [Releases](https://github.com/Leonwaar/TvSama/releases/latest).
2. Ouvrez le fichier et autorisez l'installation d'applications inconnues quand Android le demande.

Android 6.0 ou plus récent, sur Android TV, box, vidéoprojecteur ou téléphone.

### Installer sur une télévision

Une télévision n'a en général pas de navigateur pour télécharger l'APK. Le plus simple est
de l'y envoyer depuis un téléphone avec l'application gratuite **Send files to TV**.

1. **Sur la télévision**, installez *Send files to TV* depuis le Google Play Store.
2. **Sur le téléphone**, installez aussi *Send files to TV*, puis téléchargez
   `app-universal-release.apk` depuis les [Releases](https://github.com/Leonwaar/TvSama/releases/latest).
3. Reliez les deux appareils **au même Wi-Fi**.
4. Ouvrez *Send files to TV* sur la télévision et choisissez **Recevoir** (*Receive*).
5. Sur le téléphone, choisissez **Envoyer** (*Send*), sélectionnez l'APK téléchargé,
   puis la télévision dans la liste.
6. Sur la télévision, ouvrez le fichier reçu, puis **Installer**. La première fois,
   Android demande d'autoriser *Send files to TV* à installer des applications : acceptez
   (ou *Paramètres > Préférences de l'appareil > Sécurité et restrictions > Sources inconnues*,
   selon le modèle).
7. Lancez TvSama depuis l'écran d'accueil de la télévision. Les mises à jour suivantes
   s'installent depuis l'application elle-même, sans refaire ces étapes.

Sans Play Store (certains vidéoprojecteurs) : copiez l'APK sur une clé USB, branchez-la
et ouvrez le fichier avec le gestionnaire de fichiers de l'appareil.

Une fois installé, le téléphone peut aussi servir de télécommande : voir
[Télécommande sur téléphone](#télécommande-sur-téléphone).

### Windows

Téléchargez `TvSama-X.Y.Z-windows-setup.exe` et lancez-le : l'installation se fait pour
l'utilisateur, sans droits administrateur. Sans installation : `TvSama-X.Y.Z-windows-portable.zip`,
à décompresser une fois, puis `TvSama.exe` se lance sur place, données comprises. Windows 10 ou 11, 64 bits.
C'est la même application qu'à la télévision ; le clavier tient lieu de télécommande
(flèches, Entrée, Échap pour Retour, F11 pour le plein écran). Détails dans
[windows/README.md](windows/README.md).

### Linux

Téléchargez `TvSama-X.Y.Z-linux-x86_64.AppImage`, rendez-le exécutable (clic droit >
Propriétés > « Exécutable comme un programme », ou `chmod +x`), puis lancez-le : un seul
fichier, sans installation ni droits administrateur, avec Java et le lecteur inclus. Ubuntu
22.04 ou plus récent, et la plupart des distributions de 2022 et après (64 bits). Les données
sont dans `~/.local/share/TvSama` et l'AppImage se met à jour elle-même depuis les releases.

### Versions

Une release porte le numéro de l'application : la release `v2.0.0` contient l'APK et les
`.exe` de TvSama v2.0.0. Le dernier chiffre augmente pour un correctif (v2.0.1), le deuxième
pour des nouveautés (v2.1.0). Les builds de développement (`assembleDebug`) affichent un
suffixe, par exemple `v2.0.0-dev`, et ne sont jamais publiés.

## Compiler

Prérequis : JDK 17 et Android SDK 36.

```bash
git clone https://github.com/Leonwaar/TvSama.git
cd TvSama
```

### Clés

Aucune clé n'est versionnée. Le jeton de lecture TMDb se place **hors du dépôt**, dans
`~/.gradle/gradle.properties` :

```properties
tmdbReadToken=<votre jeton de lecture TMDb>
```

La variable d'environnement `TMDB_READ_TOKEN` fonctionne aussi. Le build intègre le jeton
à l'APK. Sans lui, l'application compile et fonctionne, mais sans les données TMDb
(suggestions, dates de saisons, compléments des fiches).

Les APK sont signés avec `debug.keystore` à la racine du projet, qui n'est pas versionné.
Gardez toujours le même fichier : une mise à jour signée avec une autre clé ne s'installe
pas par-dessus l'ancienne version.

### Commandes

```bash
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/ : un APK universel et un par architecture
```

### Tests

```bash
./gradlew :app:testDebugUnitTest :streamflix:testDebugUnitTest --offline
```

Les audits réseau, qui interrogent les vrais sites, sont désactivés par défaut. On les
active avec `-PnetworkAudit=true` ; leurs rapports sont écrits dans `verification/`.

## Structure du dépôt

```
app/               Application Android TV et téléphone (Kotlin, Compose, Media3)
streamflix/        Bibliothèque des fournisseurs, dérivée de StreamFlix Reborn
windows/           Version PC (Windows .exe, Linux AppImage) : mêmes sources que l'application Android
releases-server/   Petit serveur HTTP des sorties cinéma
scripts/           Outils de construction et de nettoyage
docs/              Visuels du README, fonctionnement sans entretien (AUTONOMIE.md)
verification/      Rapports des audits réseau (générés, non versionnés)
```

## Avertissement

TvSama n'héberge aucun contenu. L'application interroge des sites tiers accessibles
publiquement et lit les flux qu'ils proposent. Vous êtes responsable de l'usage que vous
en faites et du respect de la loi de votre pays.

## Licence

Le code de TvSama est publié sous licence [Apache 2.0](LICENSE) ; voir aussi [NOTICE](NOTICE).

Les paquets publiés intègrent deux composants sous licence GPL 3.0 : le décodeur FFmpeg de
Jellyfin dans l'APK, et vlcj dans les versions Windows et Linux. Chaque paquet, pris comme un
tout, est donc distribué selon les termes de la [GPL 3.0](app/src/main/assets/licenses/GPL-3.0.txt),
ce que permet la licence Apache 2.0. Ses sources correspondantes sont ce dépôt, à l'étiquette de
la version, et celles des composants cités dans
[THIRD-PARTY.txt](app/src/main/assets/licenses/THIRD-PARTY.txt).

La liste complète des composants tiers, avec leurs auteurs, leurs licences et les textes complets,
est dans [`app/src/main/assets/licenses/`](app/src/main/assets/licenses). Elle est livrée avec
chaque version : *Réglages > Crédits et licences* dans l'application, dossier `licenses` à côté
de `TvSama.exe` et dans l'AppImage.

## Crédits

**Code**
- Fournisseurs : [Streamflix Reborn](https://github.com/streamflix-reborn2/streamflix)
  (Apache 2.0), dérivé de Streamflix par Lory-Stan TANASI. Sa licence d'origine est conservée
  dans [streamflix/LICENSE](streamflix/LICENSE).
- Lecture : [AndroidX Media3](https://github.com/androidx/media) (Apache 2.0) et le
  [décodeur FFmpeg de Jellyfin](https://github.com/jellyfin/jellyfin-androidx-media) (GPL 3.0)
  sur Android ; [libVLC](https://www.videolan.org/vlc/libvlc.html) (LGPL 2.1+) et
  [vlcj](https://github.com/caprica/vlcj) (GPL 3.0) sous Windows et Linux.
- Torrents : [libtorrent4j](https://github.com/aldenml/libtorrent4j) (MIT), sur
  [libtorrent](https://github.com/arvidn/libtorrent) (BSD).
- Interface : [Jetpack Compose](https://developer.android.com/compose) et
  [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) (Apache 2.0),
  polices Roboto et Noto (SIL OFL 1.1) sur PC.
- Validation des sites sur PC : [JCEF](https://github.com/chromiumembedded/java-cef) et
  Chromium (BSD), via [jcefmaven](https://github.com/jcefmaven/jcefmaven) (Apache 2.0).
- Réseau et analyse : OkHttp, Retrofit (Apache 2.0), jsoup (MIT), Rhino (MPL 2.0), dnsjava (BSD).

**Données**
- Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB
  ([themoviedb.org](https://www.themoviedb.org)).
- Information courtesy of IMDb ([imdb.com](https://www.imdb.com)). Used with permission.
  ([jeux de données non commerciaux](https://developer.imdb.com/non-commercial-datasets/), usage
  personnel et non commercial).
- Séries : [TVmaze](https://www.tvmaze.com), sous licence CC BY-SA 4.0.
- Animés : [AniList](https://anilist.co).
- Métadonnées de secours : Cinemeta, de [Stremio](https://www.stremio.com).

Les noms et marques cités appartiennent à leurs propriétaires ; TvSama n'est affilié à aucun d'eux.

<p align="center"><sub>Made by <a href="https://github.com/Leonwaar"><b>Leonwaar</b></a> &lt;3</sub></p>
