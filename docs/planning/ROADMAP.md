# TvSama — Feuille de route (sources web, torrent et Vidrift)

## Règle d'or

La lecture reste dans le lecteur TvSama. Une source affichée doit fournir un flux natif HLS, DASH ou MP4 et respecter le filtre de langue choisi.

## État vérifié sur Waydroid

Voir [SOURCE_AUDIT.md](../../verification/SOURCE_AUDIT.md) pour le parcours dans l'interface et les résultats par titre. *Retour vers le futur* (1985), *Inception* (2010), *Stranger Things* S3E1 et *Super Mario Galaxy, le film* (2026) ont chacun démarré avec trois fournisseurs web VF distincts et un torrent VF dans le lecteur intégré. Une première image et une piste audio ont été détectées pour chacun. Waydroid peut donc lire les torrents testés ; un torrent isolé peut toujours échouer faute de pairs, de format décodable ou de piste française.

La recherche « Sources » conserve les liens web déjà vérifiés pendant un rafraîchissement. Les liens qui expirent ou ne renvoient pas de vidéo exploitable sont retirés après validation. Les recherches de repli, les alias de titres et l'identité des séries ont été corrigés dans le code ; le build et les tests unitaires ont réussi lors du dernier contrôle.

## Exigences de la feuille de route initiale

- Garder les fournisseurs de films français et les fournisseurs d'anime enregistrés et testables ; la joignabilité d'un catalogue ne vaut pas validation d'un flux.
- Garder le bouton d'activation des torrents, le filtrage VF/VOSTFR/VO, le démarrage sans crash du torrent et la lecture dans le lecteur natif.
- Vérifier le film *Spider-Man* cité dans le plan initial avec au moins trois fournisseurs web et un torrent VF. Les autres films validés ne remplacent pas ce test nommé.
- Vérifier une série sur plusieurs saisons et une série à résultats homonymes, dont Saiki K. dans la demande initiale, avec au moins trois fournisseurs web VF et un torrent VF pour chaque contenu contrôlé.
- Vérifier Vidrift sur l'appareil via `/api/boot` et `/api/source`, puis la lecture native avec une langue audio confirmée.
- Conserver les préférences et la bibliothèque lors des mises à jour de la base de données. Le détail des phases de téléchargement et de résolution reste dans [ROADMAP_SOURCES_DOWNLOADS.md](ROADMAP_SOURCES_DOWNLOADS.md).

## Travail restant

1. Vérifier une série à homonymes de bout en bout avec trois fournisseurs web VF et un torrent VF. *The Office* 2005 rejette les fiches 2001 et 2024, mais la lecture VF de ses sources n'est pas encore validée. Certains liens Coflix portent un nom de fichier « The Office 2024 » : contrôler l'identité réelle avant de les compter.
2. Continuer l'audit de Saiki. Anime-Sama VOSTFR démarre dans le lecteur ; aucune combinaison de trois fournisseurs web VF et d'un torrent VF n'a encore été démontrée pour S1E1. Ne pas compter une piste VOSTFR comme VF.
3. Repasser sur les fournisseurs restants avec l'interface « Sources » et contrôler les langues, les saisons et la première image. Une réponse HTTP 200 d'un site ou d'un catalogue ne prouve pas qu'un lecteur vidéo fonctionne.
4. Mesurer la résolution à froid et les rafraîchissements sur Waydroid, puis corriger les fournisseurs qui dépassent le délai sans supprimer des serveurs réellement utilisables.
5. Vérifier Vidrift dans le lecteur pour un programme dont l'API fournit une piste audio identifiée. Garder la capture WebView comme entrée cachée ; la lecture finale doit rester native.
6. Exécuter le test *Spider-Man* demandé dans la version initiale du plan ; aucun résultat actuel ne prouve son seuil particulier.

## Stockage

Les préférences de fournisseurs et de torrents résident dans `SharedPreferences`. Les données utilisateur de l'application doivent être conservées pendant les changements de schéma et les mises à jour.
