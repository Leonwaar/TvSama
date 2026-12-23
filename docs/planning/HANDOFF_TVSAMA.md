# TvSama — HANDOFF NEXT AGENT

**À lire en premier au prochain passage IA. État actualisé : 29/11/2026.**

À lire en premier avant toute reprise de ce chantier.

## Mission demandée

- Prendre TvSama v1.4.2 comme référence et ignorer les régressions ultérieures.
- Préserver les scrapers et extracteurs existants ; rendre les sources fonctionnelles pour la recherche, l’affichage des serveurs, la lecture et la langue VF/VOSTFR.
- Corriger l’historique de recherche : ne garder que les recherches validées/affichées, longueur minimale de 2 caractères, sans doublons et en remontant la requête répétée.
- Auditer chaque provider de bout en bout, corriger isolément, puis compiler et lancer les tests existants.
- Livrer des commits séparés par correctif et un tableau d’état avant/après.

## État du dépôt et base de référence

- Répertoire : `/home/leon/TvSama_fixed_v2/TvSama_fixed`.
- Base de référence confirmée par l’utilisateur : **l’état local est la dernière release fonctionnelle**. Pour ce chantier, traiter l’arbre local présent avant nos modifications comme référence ; ne pas remplacer cette base par `origin/main` ni chercher à revenir à un ancien tag.
- L’utilisateur a cité v1.4.2 dans le brief initial, puis précisé explicitement que le code local est la dernière release. En cas de divergence documentaire, sa précision la plus récente s’applique.
- L’historique Git local visible est limité à `7fa5051` et `25d0a0e`; `main` est annoncé `ahead 2, behind 11` par rapport à `origin/main`. Cela ne remet pas en cause la confirmation utilisateur sur la base locale.
- Ne pas faire de reset, checkout destructif, nettoyage ou synchronisation sans protéger les changements déjà présents.
- `git status` au démarrage signalait beaucoup de fichiers non suivis, notamment tout `streamflix/`, ainsi qu’un `gradlew` modifié. Ces fichiers sont préexistants et doivent être préservés. Aucun commit n’a été créé.
- La demande « toutes les corrections précédentes » ne contient pas de liste : le texte fourni est le placeholder `[COLLE ICI LA LISTE...]`.

## Travail effectué dans cette reprise

- Modifié `app/src/main/java/fr/nekotv/MainActivity.kt` : le debounce après perte de focus et le clic sur un titre utilisent désormais `SearchHistoryPolicy.isRecordable`, donc refusent aussi les recherches vides/trop courtes.
- L’historique a déjà une politique commune (min. 2 caractères, déduplication, déplacement en tête) dans `LibraryStore.kt`. La validation clavier et le clic résultat existaient déjà.
- La clé du cache de sources dans `StreamFlixProviderManager.kt` contient l’identité du contenu, saison, numéro et ID d’épisode, et langue.
- Le résolveur de sources filtre strictement la langue sélectionnée et vérifie les flux natifs avant de les garder ; aucune vérification de lecture réelle sur appareil n’a été faite.
- À la demande « patch tout pour permettre la compilation », Gradle 8.13 a été installé dans `/tmp/tvsama-gradle-home`; les sorties générées de `streamflix` ont été nettoyées pour éliminer le cache KSP.
- Modèles de `streamflix` : les déclarations historiques de `Models.kt` ont été isolées dans le package `models.legacy` car `Movie`, `TvShow`, `Season`, `Episode`, `Genre`, `Video` et `Category` existaient aussi dans les fichiers de modèles actuels. Les `@Entity` Room ont été rendus explicites avec `tableName = ...`.
- La seconde déclaration d’`ExtractionProvider`/`extractionProvider()` a été retirée de `utils/Utils.kt`; la définition conservée est `utils/ExtractionProvider.kt`.
- L’utilisateur a signalé que Saiki Kusuo et ses épisodes sont absents malgré leur présence chez FRAnime/Anime-Sama. Le dépôt contient déjà des alias de Saiki dans `TitleAliases.kt`, une correspondance de saison et les providers FRAnime/Anime-Sama/Animes-Sama. La cause d’absence et les pages réelles ne sont pas encore validées.

## Limites constatées

- Il existe des dizaines de providers et de nombreux extracteurs. Un audit réseau et lecture exhaustive n’a pas été effectué ; aucune lecture Android réelle n’a été confirmée.
- Les providers enregistrés sont déclarés dans `streamflix/app/src/main/java/com/streamflixreborn/streamflix/providers/Provider.kt` et dans `app/src/main/java/fr/nekotv/StreamFlixProviderManager.kt`.
- Ne pas attribuer « OK » aux colonnes serveurs/lecture/VF/VOSTFR sans essai du parcours réel.
- `:streamflix:kspDebugKotlin` passe après la correction locale des entités Room et le rétablissement provisoire de `AppAdapter.Type`/`Item.itemType`. Ce contrat ne représentait pas un adaptateur UI complet ; le stub ajouté pendant le diagnostic a été retiré pour ne pas laisser une correction trompeuse.
- `:streamflix:compileDebugKotlin` échoue ensuite avec environ 2 361 diagnostics. Les causes racines visibles incluent l’adaptateur UI incomplet, les méthodes DAO Room absentes du `AppDatabase` SQLite helper, des providers qui ne correspondent pas au contrat `Provider` (`name`, `mainUrl`, `aliasUrls`/autres overrides), et plusieurs symboles utilitaires/activités manquants ou dupliqués. L’arbre local `streamflix/` est donc une intégration partielle, pas un simple défaut de compilation corrigeable sans rétablir de larges composants manquants.
- Un keystore debug existe dans `/home/leon/.android/debug.keystore`, mais la config Gradle pointe vers `${rootDir}/debug.keystore`. Je n’ai pas copié une clé privée ni modifié la configuration de signature. Le build complet reste non validé et l’APK présent est antérieur à cette reprise.

## À faire ensuite

1. Continuer depuis l’état local confirmé comme dernière release, en protégeant les nombreux fichiers locaux préexistants.
2. Rétablir les sources complètes de l’intégration Streamflix, particulièrement l’adaptateur UI et le contrat Provider, avant de reprendre le build. Ne pas ajouter des stubs pour obtenir un APK qui ne fonctionne pas.
3. Décider comment raccorder le stockage attendu par Room au `AppDatabase` actuel : inventorier les données SQLite déjà persistées et prévoir une migration non destructive avant toute bascule.
4. Une fois les modules cohérents, relancer KSP, compilation Kotlin puis `assembleDebug`; utiliser le keystore attendu sans intégrer de secret au dépôt.
5. Auditer Saiki sur les parcours de recherche FRAnime/Anime-Sama : comparer titres aliasés, éditions/années, saisons et épisodes ; ne fusionner que les mêmes œuvres et garder les épisodes de chaque saison accessibles.
6. Inventorier les providers actifs et bâtir le tableau d’audit demandé ; distinguer tests de code, disponibilité HTTP et lecture réelle.
7. Auditer les gaps de VF/VOSTFR, referer/headers, sélection de serveurs et cache contenu par contenu ; corriger seulement les défauts confirmés, sans réécrire les extracteurs.
8. Vérifier avec les tests existants puis `assembleDebug` une fois la compilation redevenue possible.
9. Produire des commits séparés uniquement pour les modifications de cette mission, sans embarquer les nombreux fichiers locaux préexistants, puis compléter le rapport final.

## Vérifications de cette reprise

- Lecture statique des flux d’historique de recherche et de résolution/cache des sources.
- `:streamflix:kspDebugKotlin` : SUCCESS après les changements Room locaux et la tentative temporaire d’interface d’adapter.
- `:streamflix:compileDebugKotlin` : FAILED (~2 361 diagnostics; voir `/tmp/tvsama-compile.log` sur cette machine, causes racines résumées plus haut). L’interface temporaire a ensuite été retirée.
- `assembleDebug` n’a pas été validé sur cet état : l’intégration casse avant la phase APK. Aucun nouvel APK n’est garanti dans `app/build/outputs/apk/debug`.
- Aucun test, essai réseau de provider, validation des pages Saiki ou lecture sur appareil exécuté.
- Aucun test, essai réseau de provider, validation des pages Saiki ou lecture sur appareil exécuté.
