<p align="center">
  <img src="docs/assets/banner.png" alt="TvSama" width="820">
</p>

<p align="center">
  <img alt="Version" src="https://img.shields.io/badge/version-v2.0.2-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Android" src="https://img.shields.io/badge/Android%20TV%20%26%20t%C3%A9l%C3%A9phone-6.0%2B-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Lecteur" src="https://img.shields.io/badge/lecteur-Media3-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Tests" src="https://img.shields.io/badge/tests-621-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Plateformes" src="https://img.shields.io/badge/aussi-Windows%20%26%20Linux-C8F36B?style=flat-square&labelColor=080A0B">
  <img alt="Licence" src="https://img.shields.io/badge/licence-Apache%202.0-C8F36B?style=flat-square&labelColor=080A0B">
</p>

<p align="center">
  <a href="https://github.com/Leonwaar/TvSama/releases/latest"><b>Télécharger</b></a> ·
  <a href="#fonctionnalités">Fonctionnalités</a> ·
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
- **Au cinéma** : les films à l'affiche et les prochaines sorties.
- **Rien que pour vous** : des suggestions tirées de ce que vous regardez, de Ma liste et
  de vos téléchargements. Les programmes télé et les catalogues régionaux que vous ne
  suivez pas en sont écartés.
- **Mixer** : combinez ambiance, format, époque, note et durée pour trouver le film de la soirée.
- 68 fournisseurs intégrés pour les films, les séries et les animés.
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
- Sources torrent en option, lues en continu.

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

1. Téléchargez `app-universal-release.apk` depuis les [Releases](https://github.com/Leonwaar/TvSama/releases/latest).
2. Autorisez l'installation d'applications inconnues sur l'appareil, puis ouvrez l'APK.

Android 6.0 ou plus récent, sur Android TV, box, vidéoprojecteur ou téléphone.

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

TvSama est distribué sous licence [Apache 2.0](LICENSE) (voir aussi [NOTICE](NOTICE)).

## Crédits

- Fournisseurs : [StreamFlix Reborn](streamflix/LICENSE), sous licence Apache 2.0.
- Données : [TMDb](https://www.themoviedb.org) (ce produit utilise l'API TMDb sans être
  approuvé ni certifié par TMDb), [TVmaze](https://www.tvmaze.com) (CC BY-SA),
  jeux de données [IMDb](https://developer.imdb.com/non-commercial-datasets/) et
  [AniList](https://anilist.co).
- Lecture : [AndroidX Media3](https://developer.android.com/media/media3) sur Android,
  [libVLC](https://www.videolan.org/vlc/libvlc.html) (LGPL) sous Windows et Linux.

<p align="center"><sub>Fait par Leon &lt;3</sub></p>
