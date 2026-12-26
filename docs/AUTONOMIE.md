# TvSama sans entretien

Objectif : une version installée doit encore trouver des sources fiables dans cinq ou dix ans, sans
que personne ne touche au code. Les sites de streaming changent d'adresse, ferment, réapparaissent ;
les annuaires disparaissent ; les certificats et les trackers vieillissent. Ce document fait l'état
des lieux : ce qui s'adapte seul, comment, et ce qui ne peut pas l'être.

Revue faite le 25 décembre 2026 (v2.0.2).

## Principes

- **Aucun point unique.** Chaque ressource extérieure a plusieurs origines, essayées dans l'ordre de
  ce qui a réellement marché.
- **Tout est vérifié avant d'être utilisé.** Une adresse proposée par un annuaire, devinée ou
  ancienne ne remplace rien tant que le vrai catalogue du site n'a pas répondu
  (`SourceAddressValidation`). Une extension de torrents n'est retenue que si elle renvoie de vrais
  torrents sur un film de référence. La langue d'une source est confirmée par ses pistes réelles.
- **Mémoire sur l'appareil.** Ce qui a été appris (adresses, annuaire, santé des sites, extensions,
  trackers) est gardé d'un lancement à l'autre ; un redémarrage ne fait pas revenir à l'état de la
  version.
- **Au repos seulement.** Les vérifications tournent quand rien ne se passe (pas de lecture, pas de
  recherche, pas de chargement), au plus toutes les trois heures, et s'arrêtent dès que
  l'utilisateur reprend la main : le projecteur n'est jamais ralenti.
- **Jamais de contournement.** Pas de résolution de captcha, pas d'usurpation d'en-têtes : une page
  qui demande une validation humaine reste une validation humaine.

## Ce qui s'adapte seul

### Adresses des sites

Ordre d'essai pour chaque site, toutes les trois heures au repos (`refreshDirectory`) :

1. l'annuaire OùStreamer (son API refuse les applications depuis décembre 2026 : il est laissé au
   repos six heures après un refus) ;
2. la redirection du site lui-même (la plupart envoient l'ancien domaine vers le nouveau) ;
3. **les adresses numérotées suivantes** (`fs27.lol` → `fs28.lol`, `w16.…` → `w17.…`), un nom
   inexistant échoue en quelques millisecondes ;
4. l'annuaire AdressesDirect ;
5. **le wiki FMHY**, lu sur fmhy.net puis, si ce domaine disparaît, **dans sa source sur GitHub**
   (`fmhy/edit`), miroirs « 2 » compris ;
6. **les anciennes adresses du site** connues de l'appareil (certains sites y reviennent).

Le dernier annuaire reçu est **gardé sur l'appareil** ; la liste livrée avec la version ne sert
qu'à défaut de tout le reste. Les anciennes adresses restent routées vers la nouvelle : favoris et
historique suivent les changements de domaine.

### Santé des sites

Chaque réponse et chaque échec sont notés et gardés (`ProviderReliability`) :

- un site qui échoue deux fois de suite passe derrière ceux qui répondent ;
- un site mort depuis trois jours (cinq échecs de suite) est mis en sommeil : il n'est plus
  interrogé à chaque recherche, il est réessayé toutes les 12 heures, et se réveille dès qu'il
  répond ou qu'une nouvelle adresse est trouvée pour lui ;
- un échec ne compte que si un autre site a répondu dans les dix dernières minutes : une panne de
  Wi-Fi ou un appareil resté hors ligne ne fait condamner personne ;
- si tous les sites dorment, tous sont essayés.

### Lecteurs d'un site qui change de mise en page

Quand l'adaptateur d'un site ne trouve plus de lecteur sur une page (thème refait, lecteurs
déplacés), une lecture de secours (`PlayerPageScan`) relit la page du film ou de l'épisode et reprend
chaque lien vers un hébergeur vidéo que l'app sait lire nativement (Uqload, Vidmoly, Voe…). La
langue vient de la marque écrite à côté du lien, sinon de l'adresse ou du titre de la page
(« …/vostfr/episode-11/ ») ; un lien entouré de deux langues est écarté, un lien sans marque n'est
repris que si la page ne propose aucune autre version. Seule une page propre au film ou à l'épisode
est lue, jamais une page qui réunit plusieurs épisodes. Chaque vidéo passe ensuite par l'extracteur
natif, le filtrage VF/VOSTFR et la vérification du flux. Concerne la vingtaine de sites lus page par
page (Coflix, WarFlix, FrenchStreaming, Purstream, Vostfree, FRAnime, Animoflix, sites WordPress…),
pas ceux qui passent par une API (FrenchStream, Wiflix, Movix).

### Torrents

- **Plusieurs extensions Stremio** (protocole public `/stream/…`) interrogées en parallèle, réponses
  fusionnées (même torrent, une seule source) : Torrentio, Peerflix et d'autres instances
  (`StremioAddons`).
- Chaque extension est notée ; une instance qui ne répond plus passe derrière, puis n'est ressondée
  qu'une fois par jour.
- **Découverte** : la collection publique de Stremio est relue une fois par semaine ; une extension
  inconnue, sans réglage, qui renvoie de vrais torrents sur un film de référence rejoint la liste.
- **Trackers** renouvelés chaque semaine depuis la liste communautaire `ngosang/trackerslist`, la
  liste livrée restant en renfort ; sans tracker, le DHT trouve encore des pairs.
- Pistes réelles enregistrées par version de torrent : une version VF annoncée à tort est écartée,
  et le verdict vaut pour les prochaines fois.
- **État réel de chaque essaim** demandé aux trackers juste avant de proposer les torrents (scrape
  UDP, BEP 15 : quelques dizaines d'octets, 2,5 s au plus, rien n'est téléchargé). Le nombre de
  sources publié par les extensions date de leur indexation et ne sert plus qu'en l'absence de
  réponse. Un torrent sans source sur deux trackers n'est plus proposé (`TorrentHealth`).
- **Choix selon la connexion** : la taille du fichier est comparée au débit nécessaire pour le
  lire, avec ce que l'essaim et la connexion peuvent donner. La connexion est apprise lecture après
  lecture (`TorrentBandwidth`). La meilleure qualité tenable passe en tête ; sur une connexion
  légère, une copie plus légère démarre avant un 1080p qui s'arrêterait (`StreamQualityPicker`).
- **Démarrage** : l'index d'un MP4 (en fin de fichier) et le début sont demandés ensemble. Un pair
  qui garde nos demandes sans presque rien envoyer est écarté pendant la lecture (`TorrentSession`).
  Sur Sintel, la première image arrivait après 30 à 37 s ; elle arrive maintenant après 14 à 23 s.

### Certificats HTTPS

- **Android** : autorités du système **plus** la liste Mozilla de décembre 2026
  (`res/raw/extra_roots.crt`). Un projecteur dont Android n'est jamais mis à jour garde sinon un
  magasin figé, et les sites passés à des autorités récentes (ISRG Root X2…) cesseraient de répondre.
- **Bureau** : autorités du Java embarqué **plus** celles du système (Windows, ou la distribution
  Linux, qui les met à jour) **plus** la liste Mozilla (`SystemTrust`). Rien n'est retiré.

### Dates

Aucune année écrite en dur dans les catalogues : les rangées « de l'année » suivent l'horloge de
l'appareil.

### Séries homonymes et épisodes spéciaux

Les sites ne disent pas toujours de quelle série ils parlent (« Doctor Who » de 1963, 2005 ou 2024),
et publient souvent les épisodes spéciaux comme des films. La liste officielle des épisodes
(Cinemeta, sans clé, gardée 7 jours et relue hors ligne) fixe chaque saison, son année et ses
spéciaux dès l'ouverture de la fiche. Un film « <série> : <épisode> » de la même année y est rangé
et lui prête ses sources. Une fiche sans année ni identifiant disparaît devant ses homonymes datés,
et un torrent daté hors de la diffusion de la série est écarté. Aucun nom de série n'est écrit
dans le code : la règle vaut pour toutes. Si Cinemeta disparaît, la fiche revient aux seules
saisons publiées par les sites.

Une page de saison est datée de la diffusion de cette saison, pas du début de la série : son année
ne sert pas à écarter une édition, sauf si la page nomme l'année de la série (« Doctor Who (2005) -
Saison 13 », de 2021, reste dans la série de 2005). La liste officielle prête aussi son image à
chaque épisode qu'un site publie sans aperçu (`SeriesCanon.complete`).

### Identification du navigateur

Les requêtes utilisent l'identité du vrai moteur web de l'appareil (WebView d'Android, Chromium de
JCEF sur le bureau), jamais une chaîne figée qui vieillirait.

## Ce qui ne peut pas s'adapter seul

Limites connues, par ordre de risque :

1. **Structure des pages.** Chaque site a son adaptateur (lecture de ses pages et de ses lecteurs).
   Un site qui refait entièrement son code casse son adaptateur ; seule une nouvelle version le
   répare. Les lecteurs d'une page sont relus en secours (voir plus haut), mais pas la recherche
   ni le catalogue d'un site refait. L'application compense en multipliant les sources (sites, torrents, Vidrift) et en
   écartant d'elle-même les sites cassés, mais n'écrit pas de nouvel adaptateur.
2. **Nouveaux sites.** Un site apparu après la version n'est connu que s'il passe par les extensions
   Stremio (découverte automatique). Les sites web, eux, demandent un adaptateur. Piste étudiée en
   décembre 2026 et écartée : les sites français récents de l'annuaire FMHY (FlixVision, Miaw,
   Aether, Movix, Bowd…) sont des applications web (Next.js et autres) qui ont chacune leur API
   privée, souvent derrière un anti-robot ; seuls les anciens clones (DLE, WordPress DooPlay) ont
   un moteur commun, et ceux de l'annuaire ont déjà leur adaptateur. Un adaptateur « par moteur »
   n'aurait rien couvert de neuf, et deviner la structure d'un site inconnu risquerait de proposer
   une autre œuvre ou une mauvaise langue. Le recueil officiel des extensions Stremio ne contient
   pas non plus d'extension française à liens directs. Ce qui se remplace seul : les adresses (même
   site, nouvelle adresse), les extensions de torrents, et les lecteurs d'une page relue en secours.
3. **Moteur web du bureau.** Le Chromium de JCEF est figé avec la version ; dans plusieurs années,
   certaines protections anti-robots pourraient refuser un navigateur trop ancien. Sur Android, la
   WebView se met à jour avec le système (si le projecteur reçoit ses mises à jour).
4. **Autorités de certification.** La liste livrée prolonge la vie des appareils figés jusqu'à
   l'expiration de ces racines (2035 à 2046 pour les principales) ; au-delà, seul un système à jour
   ou une nouvelle version suit.
5. **Métadonnées.** TMDb (affiches, résumés) dépend d'une clé. Une clé refusée (révoquée ou
   expirée) est mise de côté pendant 24 heures au lieu d'être envoyée à chaque fiche ; une clé saisie
   dans les réglages prend alors le relais (après la v2.0.2). Sans clé valable, ou si TMDb ne répond
   pas, Cinemeta (catalogue public de Stremio, sans clé) complète la fiche : affiche, fond, année,
   genres, note IMDb, identifiants, et classe la recherche. Le résumé français du site reste
   prioritaire ; un titre n'est repris que s'il correspond sans ambiguïté (même nom, même année).
   Les sorties cinéma passent alors par AlloCiné. Les rangées « Pour toi » et « Similaires »,
   propres à TMDb, restent vides tant qu'aucune clé n'est valable.
6. **Clé, annuaires, wiki.** S'ils disparaissent tous en même temps, il reste les redirections des
   sites, les adresses numérotées suivantes et les anciennes adresses.

## Vérifier

- Tests : `./gradlew :app:testDebugUnitTest :streamflix:testDebugUnitTest` et `./gradlew -p windows test`
  (`StremioAddonsTest`, `TrackerListTest`, `ProviderReliabilityTest`, `SourceDirectoryTest`,
  `SystemTrustTest`, `TmdbAccessTest`, `CinemetaMetadataTest`, `PlayerPageScanTest`, `SeriesCanonTest`,
  `TorrentHealthTest`, `TorrentPlayabilityTest`, `TorrentStartTest`).
- Sur le vrai réseau (pages publiques, lecture seule) : `AutonomySmoke` (extensions, trackers, wiki
  FMHY depuis GitHub), `TorrentSmoke` (un film libre lu de bout en bout, avec le temps jusqu'à la première image),
  `TorrentStartProbe` (le démarrage d'un torrent morceau par morceau) et `PageScanSmoke` (lecture
  de secours des pages données en arguments) et `SearchSmoke` (une recherche, une fiche et les
  sources d'un épisode), dans les classes de test du module `windows`.
- Dans l'application : Réglages, puis Sources. L'état de chaque site et l'origine de chaque adresse
  y sont affichés. Sur le bureau, le journal `logs/journal.txt` garde les échecs de sources et de
  torrents.
