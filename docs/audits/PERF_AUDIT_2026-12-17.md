# Audit performance & sources — 2026-12-17 (v1.11.88, versionCode 110)

Appareil de mesure : Waydroid x86_64 Android 13 (adb). Ce n'est pas le projecteur : les valeurs absolues
y seront plus élevées, les rapports entre versions restent valables.

## Mesures

| Mesure | Avant | Après |
|---|---|---|
| Démarrage à froid `am start -W` (debug) | 2129 / 1078 / 1302 ms | — |
| Démarrage à froid (release R8 + baseline profile) | — | 509 / 415 / 424 ms, puis 258 / 220 / 223 ms (build finale) |
| Taille APK | debug universel 140,5 Mo | release par ABI 34–41 Mo |
| Résolutions DNS au lancement | doublées (DoH sans cache, requêtes concurrentes) | cache TTL 10 min + verrou par hôte |
| Premier frame torrent Saiki Reawakened 1080p | — | 1332 ms |

Au lancement, on observait environ 50 Mo d'allocations et de GC, dont une partie due aux intercepteurs de log HTTP
du niveau BODY. Ils ne sont plus actifs en release.

## Correctifs de chargement et de stabilité

- **DnsResolver** : cache DoH avec TTL et requêtes dédupliquées par hôte. Le cache est vidé quand l'URL DoH change.
- **Logs** : `HttpLoggingInterceptor` (OkHttp et Glide) uniquement en debug. R8 supprime `Log.v` et `Log.d` en release.
- **Disjoncteur de providers** : un provider en échec (timeout ou exception autre que 404) est relégué
  pendant 10 minutes. Sur l'accueil, l'ordre des catégories est figé à la page 1 pour que les rangées ne bougent pas.
- **Téléchargements hors ligne** : les écritures SQLite de `onDownloadChanged` passent sur un exécuteur dédié
  au lieu du thread principal, ce qui évitait des risques d'ANR pendant un téléchargement.
- **Crash en release** : la lecture torrent échouait avec « CLEARTEXT communication to 127.0.0.1 not permitted ».
  Ajout de `network_security_config.xml` : le cleartext n'est autorisé que pour la boucle locale.
- **Fiche** : l'année était affichée deux fois. Corrigé.
- **Sous-titres** : en VF, seuls les sous-titres forcés s'affichent. En VOSTFR, la piste FR est préférée.

## Sources

- **Movix** : `movix.paris` n'a plus de DNS. L'alias est conservé et redirigé vers `movix.ninja`.
  Les API suivantes sont interrogées en parallèle (11 s maximum chacune) :
  - PurStream (HLS natif, MULTI scindé en VF et VOSTFR)
  - Wiflix
  - FStream
  - anime (TMDb)
  - links

  SwiftFlow et VoltaFlux sont ignorés car ils sont protégés par Turnstile (aucun contournement).
- **Torrentio** : identifiant IMDb obtenu via Wikidata, puis la page TMDb, puis Cinemeta par titre.
  - Les releases « Multi-Audio » sont proposées en « VF à confirmer ».
  - À la lecture, les pistes réelles sont enregistrées (`TorrentTrackVerdicts`, 400 entrées au maximum) et le verdict
    remplace l'heuristique. Vérifié : après la lecture du DragsterPS 1080p, Saiki Reawakened passe de « VF à confirmer »
    à « VF ».
  - Les releases « Multi Subs 🇫🇷 » sans audio multiple sont classées VOSTFR.

## Problèmes constatés, non corrigés

- WarFlix : certificat TLS invalide (warflix.im sert CN=daddyl).
- Wiflix (direct) et FrenchAnime : erreur 403. Kidraz : 404. Coflix : 429. Papadustream demande une validation anti-bot.
- La carte Reawakened regroupe toute la franchise. Anime-Sama y propose S1E1 VOSTFR de la série d'origine
  (contenu erroné, problème antérieur à ces changements).
- Saiki S1 et S2 : aucune VF chez Anime-Sama, FRAnime ou Movix (VOSTFR uniquement). Seul Reawakened a une VF (torrent Multi-Audio).

## Critère d'acceptation, vérifié à l'écran sur l'appareil

| Titre | Torrents VF | Liens directs VF | Lecture |
|---|---|---|---|
| Saiki Kusuo no Ψ Nan : Le retour (Reawakened) S1E1 | 3 (le DragsterPS 1080p passe en « VF » confirmé après la lecture) | 0 (aucun site ne propose de VF) | torrent : avc 1080p, eac3 **fr**, premier frame 1,3 s |
| Fight Club (1999) | 7 | 13 (Frembed ×3, FrenchStream, Movix PurStream 1080p, Wiflix ×6, Rumble) | Movix PurStream : audio mp4a **fr** |
| Breaking Bad S5E1 | 5 | 5 (Movix PurStream 1080p, Wiflix ×3, FStream) | — |

L'audit réseau Robolectric (DirectSourcesNetworkAuditTest) a été abandonné : il restait bloqué indéfiniment
parce qu'un extracteur attend le Looper principal, occupé par `runBlocking`. La vérification sur l'appareil est plus fiable.

## Passe 2 (v1.12.88, versionCode 111)

- **Sorties cinéma « Indisponible »** : les cartes AlloCiné n'avaient pas de provider, donc l'affiche les marquait indisponibles.
  Elles affichent maintenant « Sources à chercher », et le cache ancien est corrigé à la lecture.
  Les films en salle ont des sources une fois la fiche ouverte (exemple : Hunger Games 2026, 4 Frembed en VF et 1 en VOSTFR).
- **Lecteur** : OK sur la télécommande met en pause ou relance directement. Une touche OK maintenue ne bascule pas deux fois.
  Les icônes sont plus grandes (76 dp au centre, 56 dp ailleurs) et le focus est mieux visible (anneau vert).
- **« à confirmer » supprimé** : le lecteur vérifie lui-même l'audio. Une release sans la piste demandée est enregistrée,
  écartée, et la source suivante démarre. En VOSTFR, la piste japonaise est préférée à l'anglaise.
- **Anime-Sama / Saiki** : 3 lecteurs VOSTFR résolus et lus en 1080p. Anime-Sama ne publie pas de VF pour Saiki
  (`saison1/vf` répond 404).
- **Téléchargements** :
  - un torrent en cours de lecture était téléchargé depuis 127.0.0.1 ; il l'est maintenant depuis son magnet ;
  - « Retirer » appelait la base sur le thread principal et échouait sans message ; c'est corrigé ;
  - ajout de « Réessayer », de la vitesse des torrents, d'un tri (en cours, en file, échecs, terminés) et d'une boîte de choix lisible ;
  - nouveau bouton « ↓ Toute la saison N », qui résout les épisodes un par un et met en file la meilleure source enregistrable.
- **Directs** :
  - les chaînes TV fonctionnent (234 chaînes ; TF1 et Canal+ en clair testés) ;
  - Streamed a fermé définitivement. Son successeur PPV a un calendrier public, mais ses flux ont des jetons liés à la page web (403 en natif) ;
  - PPV n'est donc pas intégré, car la lecture web-embed est interdite. Le sport reste couvert par les chaînes en clair (L'Équipe, France TV Sport, Red Bull…).
- **Annuaire** : l'API OùStreamer répond maintenant « accès réservé au site ». L'app utilise ses secours AdressesDirect et FMHY.
  WarFlix et Kidraz n'ont plus de DNS, FrenchAnime répond 403 et Coflix 429. Le disjoncteur les met de côté pendant 10 minutes.

## Passe 3 (v1.13.88, versionCode 112) : accueil et Saiki

Mesures de la release sur Waydroid, après 8 défilements de l'accueil (`dumpsys gfxinfo`) :

| | Avant | Après |
|---|---|---|
| Images saccadées | 3,01 % (ancien critère 11,1 %) | 0,78–0,95 % (ancien critère 3,1–3,8 %) |
| 90e centile d'image | 8 ms | 5 ms |
| Tas natif | 101 Mo | 85–92 Mo |

Changements :

- **Cache « À découvrir »** (`HomeDiscoveryCache`, 48 cartes sans épisodes) : le flux s'affiche dès le lancement, puis est rafraîchi en silence.
- **Chargement différé du catalogue** : le premier chargement de l'accueil attend que l'écran soit posé (2,5 s avec cache, 0,7 s sans) ou que l'utilisateur fasse défiler.
- **Pas de remaniement pendant le chargement** : le flux n'est plus re-classé à chaque résultat partiel d'un fournisseur, une seule fusion a lieu à la fin.
- **Affiches par fenêtres** : 30 au départ, puis 24 de plus à l'approche de la fin.
- **Réutilisation des vues d'affiche** (`onReset`) et suppression de la miniature Glide, qui décodait chaque image deux fois.
- **Barre de progression** visible seulement quand l'écran est vide.
- **Saiki « aucune source »** : la VF de la saison 1 n'existe pas. Les releases Multi-Audio étaient proposées en VF puis rejetées à la lecture (audio en+ja seulement).
  Désormais, une fiche sans VF bascule sur la VOSTFR, et un lecteur dont toutes les VF échouent continue en VOSTFR.
  Vérifié sur l'appareil : 2 releases rejetées, puis la lecture VOSTFR démarre.

## Passe 4 (v1.14.88, versionCode 113) : téléchargements, son, réglages, Saiki

- **Affiches** : plus de mention « Sources à chercher » / « Source désactivée » / « Disponible ».
- **Langue** : seul le réglage « Version par défaut » décide de la version de chaque nouveau titre. Le choix fait sur une fiche, ou la bascule automatique, ne vaut que pour ce titre. Nouvelle option « Autre version si absente » (VF ↔ VOSTFR), sur la fiche comme pendant la lecture.
- **Téléchargements** :
  - Grille d'affiches par film ou série, puis liste des épisodes par saison (✓ taille, % et vitesse, Regarder, Réessayer, Supprimer, Tout supprimer). Espace utilisé et espace libre en en-tête. Plus de texte explicatif.
  - Option « Source automatique » : meilleure qualité d'abord (4K écarté sur petit matériel), puis la plus rapide (pairs, lien direct, latence).
  - Saisons plus rapides : résolution de 2 à 4 épisodes en parallèle. Un pack de saison partagé par plusieurs épisodes est privilégié et téléchargé en un seul torrent. La session libtorrent reste ouverte pour toute la file. Media3 utilise 3 à 6 fils (segments HLS) et 2 téléchargements en parallèle.
  - Les épisodes téléchargés ne sont plus ajoutés à « Reprendre ». La fiche affiche ✓, % ou … sur chaque épisode.
- **Suppression = espace rendu** (vérifié avec `df` sur l'appareil) :
  - Media3 : 2,35 Go libérés environ 45 s après « Tout supprimer ».
  - Torrent : 867 Mo libérés immédiatement, y compris les fichiers creux du pack et `.parts`.
  - Au démarrage, les données sans tâche associée (suppression interrompue, anciennes versions) sont nettoyées.
- **Son** : nouvel égaliseur logiciel dans la chaîne PCM d'ExoPlayer (`AudioLeveler`), actif sur tous les appareils. L'ancien était désactivé sous 2 Go de RAM et son expandeur baissait les dialogues.
  - Niveau cible -16 dBFS, de +20 dB à -14 dB.
  - Gain qui baisse en 150 ms et remonte en 1,5 s ; seuil de bruit à -55 dBFS.
  - Limiteur à -1 dBFS et écrêtage doux : jamais au-delà de la pleine échelle.
- **Réglages** : sections Lecture, Téléchargements, Sources, Affichage, Téléphone et Cast, Bibliothèque, Avancé. Les boutons ont deux largeurs fixes. Les clés API et le journal sont repliés.
- **Saiki** :
  - La recherche Anime-Sama est mise en cache par titre, avec une seconde tentative (9 s puis 14 s).
  - Changer de saison ramène à l'épisode 1 : avant, la liste défilait jusqu'au numéro de l'épisode en cours.
  - Les titres « Épisode N VOSTFR » sont affichés sans la version.
  - Vérifié : S1, S2, S3E1 et S4E1 ont des sources. S3E0 est un spécial TVmaze sans source nulle part.
- **Petite puissance** :
  - Lecteur : tampon de 30 s plafonné à 32 Mo.
  - Accueil : 18 affiches au départ.
  - Animations désactivées par défaut, de façon cohérente partout.

Mesures v1.14.88 sur Waydroid :

- Défilement de l'accueil : 0,32–0,42 % d'images saccadées (ancien critère 1,4–1,6 %), 90e centile à 5 ms, tas natif 80–85 Mo.
- Démarrage à froid : 520–540 ms, chiffre non représentatif. L'app tournait sans code compilé (`run-from-apk`). Waydroid compile avec `dex2oat32`, qui se bloque dès que les PID dépassent 65535 (« 32 bit bionic libc only accepts pid <= 65535 »), ce qui arrive après une longue session. installd l'arrête alors au bout de 570 s. Le même APK passe la vérification en 1,3 s avec `dex2oat64`. Pour retrouver une mesure valide (220–250 ms en v1.13), il faut redémarrer Waydroid.

Lecture sur Waydroid en fin de session : toute vidéo cale. Les décodeurs sont créés, les pistes sélectionnées, 13 s de média chargées, mais aucune première image ne sort.

Cause : environnement, pas l'app.
- Le service `android.hardware.media.omx@1.0-service` est un binaire 32 bits (i386).
- Après des heures de session, les PID dépassent 65535 (~69 800). La libc bionic 32 bits rejette alors ses mutex, comme pour dex2oat32.
- Contre-test A/B : une build sans la nouvelle sortie audio échoue de la même façon. En début de session, le même scénario (Saiki S1E2) jouait normalement.
- Remède : redémarrer Waydroid (`waydroid session stop` puis relancer). Le projecteur n'est pas concerné.

## Passe 5 (v1.15.88)

- **Fiches** : une seule ligne de dates (« 2016 – 2018 · Comédie »). Elle remplace l'année, le « Du … au … » et les dates ISO brutes.
- **Synopsis** : seul un texte français est affiché, sans balises HTML ni crédits. Faute de texte français, l'app prend celui de la recherche publique TMDb en fr-FR (sans clé, car `TMDB_READ_TOKEN` est vide en release), sinon elle n'affiche rien. Le badge « Synopsis original · non traduit » a disparu.
- **Textes** : « LE CINÉMA, CHEZ VOUS. » et les sous-titres explicatifs sont retirés.
- **Réglages** :
  - cartes minimalistes avec un titre discret en majuscules et des séparations fines ;
  - interrupteurs alignés sur les boutons ;
  - « Téléchargements » et « Sources » regroupés ;
  - bloc « Mises à jour » masqué quand aucun dépôt n'est configuré.
- **Saiki et la VF** :
  - Anime-Sama ne publie que la VOSTFR (saison 1, 2, 3, OAV ; les pages `/vf/` renvoient 404) ;
  - FRAnime n'a aucune VF pour Saiki (0 épisode VF), alors qu'il en publie 28 425 au total ;
  - le seul torrent Multi-Audio (DragsterPS) a été vérifié piste par piste : japonais et anglais, sans français.
  Correctifs : la page VF d'Anime-Sama est retentée 3 fois et une saison incomplète n'est plus mise en cache. La bascule vers l'autre version marche aussi quand on choisit un épisode.
- **Cast** :
  - le QR s'affiche sur projecteur, boîtier ou tablette (avant : seulement si Android se déclarait « TV ») ;
  - l'adresse annoncée privilégie le Wi-Fi ou l'Ethernet, pas les VPN ni les ponts virtuels ;
  - la recherche n'est plus recopiée en direct et la navigation au pavé directionnel est supprimée ;
  - sur un téléphone associé, « Regarder » demande « Sur la télévision / Sur ce téléphone » ;
  - les titres torrent ou hors ligne sont envoyés à la TV comme « open », et la TV trouve elle-même ses sources ;
  - la synchronisation passe de 3 s en permanence à 2 s sur la page Télécommande, 60 s ailleurs ;
  - le serveur LAN ne démarre que sur les écrans qui reçoivent du contenu.

## Passe 6 (v1.16.88)

- **Saiki VF** : Netflix France, Belgique et Suisse ne proposent Saiki K. qu'en audio japonais et anglais, avec sous-titres français. **Corrigé le 18 décembre** : cela ne vaut que pour la série d'origine. « Le retour » (Reawakened, saison 4) a un doublage français, vérifié à la lecture (torrent DragsterPS, piste « French »).
- **Profil de démarrage ART** : `app/src/main/baseline-prof.txt` couvre le code de l'app, Compose, Media3, Glide, OkHttp, Gson, Jsoup et les coroutines. Il compte 49 691 règles, dont 7 556 pour le code TvSama. Il est installé par profileinstaller, déjà présent, même pour un APK installé à la main. Les écrans, le défilement et le démarrage du lecteur sont compilés à l'avance au lieu d'être interprétés.
- **Affiches** : l'URL demandée au CDN est la plus petite qui couvre la taille décodée. Chez TMDb, une carte prend w342 au lieu de w500/w780, ou w185 sur petite config. Chez Kitsu, c'est `small` au lieu de `large`. Les pixels affichés sont identiques, avec environ deux fois moins d'octets téléchargés et de travail de décodage.

## v1.16.89 : APK universel

- `isUniversalApk = true` produit `app-universal-release.apk`, 112 Mo, qui contient arm64-v8a, armeabi-v7a, x86 et x86_64. Les APK par architecture sont toujours générés.
- La mémoire de Gradle passe de 2 à 4 Go (`-Xmx4g -XX:+UseParallelGC`). Avec 2 Go, R8 échouait par intermittence sur 25 Mo de dex (« BUILD FAILED » sans détail). La release se construit maintenant du premier coup, en 3 min 53 s.

## v1.16.90 : affichage téléphone

- **Réglages** : sous 600 dp de large, la ligne de titre et les choix s'empilent, les choix se partagent la largeur, et les boutons d'action occupent toute la largeur (`FlowRow`). Les interrupteurs restent sur la ligne du titre.
- **Téléchargements** : sous 600 dp, la grille passe à 104 dp, la fiche est empilée (affiche + Retour / Tout supprimer au-dessus de la liste) et les boutons d'épisode sont placés sous le titre.
- Test `PhoneLayoutTest` : sur 360 dp, les choix sont sous le titre et restent dans l'écran ; en TV, ils restent sur la ligne du titre.

## v1.16.92 : mises à jour et lecture hors ligne

- **Mises à jour** : `UPDATE_REPOSITORY` avait été vidé dans le commit 7fa5051, ce qui désactivait la vérification et le bouton. Il pointe de nouveau vers `Leonwaar/TvSama` (modifiable avec `-PupdateRepository=…`). Réglages › Bibliothèque affiche « Rechercher une mise à jour » avec la version et l'état. Au lancement, la vérification silencieuse attend 30 s.
- **Lecture hors ligne** : un fichier téléchargé (Media3, torrent `file://` ou `content://`) est lu tel quel.
  - Il n'est plus soumis au contrôle de langue des pistes (`LANGUAGE_MISMATCH_ERROR`) ni au contrôle de durée.
  - En cas d'erreur, il n'y a plus de recherche de sources en ligne : un message propre au fichier s'affiche.
  - En VOSTFR, la piste de sous-titres français intégrée reste sélectionnée.
