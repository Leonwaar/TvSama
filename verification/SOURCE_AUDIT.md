# Audit des sources — 2026-12-04T13:04:24.008719046Z

Appels réels aux adaptateurs dans une JVM Android simulée. Signature média et, pour HLS, segment vérifiés. Aucun décodage vidéo ni essai matériel. Un échantillon par source.

| Source | Catalogue | Recherche | Fiche / épisodes | Extraction / média |
|---|---|---|---|---|
| Annuaire | 384 entrées françaises analysées | — | — | — |
| Vostfree | OK | OK | OK | OK |
| FRAnime | OK | OK | OK | IllegalStateException: Aucun média vérifié (filemoon VF:FRAnime : validation de sécurité requise — ouvrez l’accès à la source, sibnet VF:FRAnim |
| FrenchStreaming | OK | OK | OK | OK |
| WarFlix | OK | OK | OK | OK |
| Coflix | OK | OK | OK | OK |
| Anime-Ultime | OK | OK | OK | OK |
| Animes-Sama | OK | IllegalStateException: Animes-Sama : HTTP 404 | OK | OK |
| AnimeSite | OK | OK | OK | IllegalStateException: Aucun média vérifié (Lecteur 1 · VO:VOE : lecteur absent, Lecteur 2 · VO:HTTP 403 Forbidden) |
| Voiranime | OK | OK | OK | OK |
| Anime-Sama | OK | OK | OK | OK |
| AnimeKO | OK | OK | OK | SourceValidationRequired: Validation requise sur la nouvelle adresse |
| MyFluneo | OK | OK | OK | OK |
| Papadustream | OK | IllegalStateException: Papadustream : validation de sécurité requise — ouvrez l’accès à la source | OK | IllegalStateException: Papadustream : validation captcha requise sur le site |
| Movix | OK | OK | OK | IllegalStateException: Movix : HTTP 404 |
| Wiflix | OK | OK | OK | OK |
| FrenchAnime | OK | HttpException: HTTP 403  | OK | OK |
| FrenchStream | OK | OK | OK | OK |
| Frembed | OK | OK | OK | OK |
| Kidraz | HttpException: HTTP 404  | HttpException: HTTP 404  | IllegalStateException: Pas de fiche accessible | Non testable |
| FrenchManga | OK | OK | OK | IllegalStateException: Aucun média vérifié (Vidzy (VF):Extrait HLS trop court pour le programme, Luluvid (VF):HTTP 504 , Vidzy (VOSTFR):Extrait |
| Pluto TV FR | OK | OK | OK | IllegalStateException: Aucun média vérifié (Stream Directo:Segment chiffré invalide) |
| Vidrift (lien externe) | Non testé : https://vidrift.net/ | Pas d’adaptateur | Pas d’adaptateur | Non intégrée |
| AnimeOVF (lien externe) | Non testé : https://animeovf.fr/ | Pas d’adaptateur | Pas d’adaptateur | Non intégrée |
| AniWatch (lien externe) | Non testé : https://aniwatch.co.ba/ | Pas d’adaptateur | Pas d’adaptateur | Non intégrée |
| ActVid (lien externe) | Non testé : https://actvid.sx/home/ | Pas d’adaptateur | Pas d’adaptateur | Non intégrée |
| DessinAnime (lien externe) | Non testé : https://dessinanime.cc/ | Pas d’adaptateur | Pas d’adaptateur | Non intégrée |

Streamed : calendrier indisponible.

Métadonnées Jujutsu Kaisen : IMDb tt12343534, première diffusion 2020-10-02, null.

IntroDB (tt0944947 S1E1) : IntroSegment(start=446150, end=545184).

## Essais dans TvSama sur Waydroid — 7 décembre 2026

Parcours effectué dans l'interface : recherche, fiche, filtre de langue, « Sources », puis choix du lecteur. Un média est compté comme lisible uniquement après la première image et la détection d'une piste audio dans le lecteur intégré.

| Contenu | VF web vérifiée | Torrent VF vérifié | État |
|---|---|---|---|
| Retour vers le futur (1985) | Wiflix, Coflix, Frembed : première image et piste audio | Torrentio, x264/DTS français : première image, piste audio française | Seuil de 3 fournisseurs web et 1 torrent atteint |
| Inception (2010) | Wiflix, Coflix et Frembed : première image et piste audio dans Waydroid | Torrentio, x264/AC3 français : première image, piste audio française | Seuil de 3 fournisseurs web et 1 torrent atteint |
| Stranger Things S1E1 et S3E1 | S3E1 : Wiflix, Coflix et Frembed ont chacun donné une première image avec audio ; Coflix S1E1 a aussi démarré | Torrentio S3E1 x264/EAC3 français : première image et piste audio française ; S1E1 vérifié auparavant | Seuil atteint pour S3E1 après correction de l'année des séries ; S1E1 a les 3 fournisseurs affichés, mais 2 lectures web restent à confirmer |
| Saiki Kusuo S1E1 | Aucune source VF publiée et vérifiée. Anime-Sama VOSTFR : première image et piste audio ; AnimeSite VOSTFR affiché. FRAnime, AnimeKO et MyFluneo publient S1E1 uniquement en VOSTFR dans le parcours contrôlé | Aucun torrent VF vérifié | Seuil VF non atteint ; ne pas assimiler VOSTFR à VF |
| Film très récent | Quasimodo : trois fournisseurs web vus ; torrent VF seulement en HEVC 10 bits non décodé sur Waydroid | Aucun torrent VF lu | Seuil non atteint |
| Super Mario Galaxy, le film (2026) | Wiflix, Frembed et Coflix VF : première image et piste audio dans Waydroid après rapprochement du titre français | Torrentio VFF WEBRip : première image et audio français (43 s après le premier morceau) | Seuil de 3 fournisseurs web et 1 torrent atteint après rafraîchissement « Sources » |
| The Office (2005), S1E1, parmi les homonymes 2001/2005/2024/2025 | Frembed et Coflix VF extraits, lecture à contrôler ; StreamingCommunity 2024 rejeté comme mauvaise édition | Résolution Torrentio lancée, lecture VF à contrôler | Seuil non atteint ; les liens de téléchargement Coflix portent parfois « The Office 2024 », donc vérifier aussi l'identité de la vidéo |
| Flash (2014), S1E1, parmi les titres 1990/2014/2022/2023 | Wiflix et Frembed VF : première image et piste audio ; Coflix ne renvoie aucun flux natif utilisable, FrenchStream 1990 rejeté | Torrentio « FRENCH LD » AVI : première image et piste audio MPEG, mais langue audio non déclarée par le fichier | Deux fournisseurs web seulement ; VF du torrent déduite du nom, non confirmée par métadonnées audio |
| The Walking Dead (2010), S1E1, parmi les titres 1995/2010/2024 | Coflix : première image avec audio après 72 s ; Frembed : première image avec audio au passage suivant ; Wiflix : première image 704×400 avec piste audio en 1,54 s | Torrent AV1 MULTi : morceau reçu, piste audio française détectée, mais aucune première image ; x265 FRENCH : métadonnées reçues, aucun premier morceau en 30 s ; deux AVI « FRENCH » : aucune métadonnée utilisable, dont un avec 1 pair connecté ; repli automatique sur Frembed/Wiflix | Trois fournisseurs web VF lus ; torrent VF décodable encore à trouver |

Rafraîchir « Sources » effaçait visuellement les liens web déjà vérifiés pendant leur nouvelle résolution. Le lecteur garde désormais les anciens résultats visibles pendant le rafraîchissement, puis retire ceux que la résolution finale ne confirme pas. En cas de délai global dépassé, il conserve uniquement les résultats partiels vérifiés pendant cette recherche. Un rafraîchissement de Retour vers le futur a maintenu Wiflix, Coflix et Frembed visibles dès le début, et les a retrouvés en fin de recherche.

Les disparitions finales restantes correspondent à des échecs réels : FRAnime réclame une validation du site ; plusieurs lecteurs Coflix et Wiflix expirent, refusent la connexion ou ne publient aucun flux exploitable. Sur Super Mario, la première résolution n'a pas terminé Coflix dans les 45 s, tandis que le rafraîchissement a trouvé un flux VF lu par le lecteur. La recherche de serveurs Coflix reste fraîche à chaque appel pour que « Sources » puisse retrouver un lecteur publié après un premier échec. L'audit complet demandé reste ouvert.

StreamingCommunity associait `last_air_date` à la date de sortie des séries : *Stranger Things* était datée 2025, ce qui excluait ses autres fiches de 2016 et empêchait aussi l'identification du torrent. L'adaptateur utilise maintenant `release_date` (2016 sur la fiche du site) et ignore la date de dernière diffusion dans les cartes de recherche. Le badge d'année Coflix est également omis pour les séries lorsqu'il représente leur saison la plus récente. Nouveau parcours Waydroid : *Stranger Things* apparaît en 2016, avec IMDb tt4574334 et TMDB 66732, puis S3E1 atteint le seuil indiqué ci-dessus.

Sur *Inception*, le filtre VO a affiché des torrents VO et écarté les lecteurs web explicitement VF ; le filtre VF a affiché les trois fournisseurs web lus dans Waydroid. La recherche « The Office » distingue les homonymes dans l'interface, et la fiche 2005 écarte explicitement la fiche StreamingCommunity 2024. Waydroid a figé son conteneur pendant ce contrôle (`lxc-info: FROZEN` dans `waydroid log`) ; `waydroid show-full-ui` l'a réactivé et ADB répond à nouveau. Aucune trace `AndroidRuntime` n'a indiqué un crash TvSama.

Le nouveau contrôle Saiki S1E1 explique le journal « aucun épisode » : FRAnime (48 épisodes), AnimeKO (24) et MyFluneo (24) ont bien S1E1, mais avec `language=VOSTFR`. Le message de diagnostic inclut désormais la langue demandée et quelques numéros réellement publiés. Le test `ColdSourceResolutionTest` a aussi révélé qu'en profil à ressources limitées un seul fournisseur pouvait occuper les deux extracteurs ; le plafond par fournisseur passe à un extracteur quand plusieurs fournisseurs sont interrogés. La recherche Anime-Sama ne démarre plus pour une série sans indice d'animation. Le test ciblé puis les suites `app:testDebugUnitTest` et `streamflix:testDebugUnitTest` passent après ces corrections.

Après cette correction, un nouveau parcours VF sur *Inception* a trouvé Frembed (2 flux) et Wiflix (6 flux) lors de la première recherche. Coflix figurait dans les références mais n'a pas terminé ce passage ; au rafraîchissement, ses lecteurs ont répondu, mais plusieurs liens publiés échouaient (Vidzy : extrait rejeté ; Uqload : aucune vidéo publiée ; Vidmoly : 404). Le profil Waydroid est à 12 processeurs et 15 Go de RAM annoncée, donc la limite réservée aux appareils à faibles ressources ne s'y applique pas. La lecture Coflix réussie dans un parcours précédent reste une preuve ponctuelle, pas une garantie de disponibilité constante.

Le contrôle de *Flash* (2014) S1E1 a donné une première image avec audio sur Wiflix, Frembed et un torrent AVI « FRENCH LD ». Le fichier AVI ne déclare pas de langue audio, donc ce torrent n'est pas compté comme VF confirmée. Coflix a publié 12 lecteurs, mais leurs réponses 429/404, extraits et pages sans média ont laissé zéro flux natif. FrenchStream a renvoyé la série *Flash* (1990), écartée comme mauvaise édition.

La recherche « The Walking Dead » a affiché des homonymes 1995/2010/2024. Un résultat Torrentio intitulé *The Flemish Bandits* pointait vers `Thieves.of.the.Wood.S01E01` sous la fiche 2010 ; le parseur écarte désormais les fichiers d'une autre série qui portent explicitement une saison et un épisode. Après installation, la liste UI est passée de huit à sept torrents et ne contient plus ce fichier. Pendant la recherche précédente, la position d'une carte avait changé avant le toucher et ouvert *The Walking Dead: The Return* ; les mises à jour partielles et finales conservent maintenant la position des cartes déjà visibles. Après installation, la carte 2010 est restée à la même position sur deux relevés espacés de 10 s et son toucher a ouvert la bonne fiche. Les contenus de la fiche peuvent encore déplacer les boutons « Sources » pendant le chargement : toujours relever leur position juste avant le toucher dans les tests ADB.

La fiche peut aussi recevoir de nouvelles références après le lancement de « Sources ». La résolution relance désormais ces références même si la première passe a déjà trouvé un torrent ou un lecteur web, en conservant les résultats précédents. Le rapprochement compare chaque fiche précise : une saison Wiflix découverte tardivement n'est plus ignorée parce qu'une autre saison du même fournisseur était déjà connue. Ces deux cas expliquaient une partie des fournisseurs qui apparaissaient sur un passage et manquaient sur un autre selon le moment où la fiche finissait de charger.
