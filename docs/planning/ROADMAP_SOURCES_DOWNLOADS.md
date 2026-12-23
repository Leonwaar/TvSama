# Feuille de route — Téléchargements & Gestion des sources

Statut : **en cours d'application** (Phase 0 → 3).
Chaque phase est indépendante, réversible, et associée à un agent propriétaire des fichiers.

## Règles de non-régression (à garder vertes)

| Test | Ce qu'il protège |
|------|------------------|
| `ColdSourceResolutionTest` | `resolveSources` interroge **tous** les providers en parallèle (9 providers, 5 s) |
| `VidriftTest` | `vidriftSources` = descripteurs d'embed non vérifiés ; `rankSources` garde les natifs devant |
| `SourceLanguageGuardTest` | VF = audio français ; VOSTFR = audio original + sous-titres FR |
| `RequestedSourcesNetworkTest` | chaque source activée est bien interrogée |
| `PlaybackStartupTest` / `PlaybackTransitionTest` | démarrage et enchaînement du lecteur |

## Phase 0 — Corrections immédiates (téléchargements + bouton par épisode)

Propriétaire fichiers : `downloads/DownloadsScreen.kt`, `OfflineDownloads.kt`, `MainActivity.kt`.

- [ ] `DownloadsScreen` : bouton **▶ Regarder** quand `status == COMPLETED`, progression de repli sur `job.progress`, libellé d'erreur.
- [ ] `OfflineDownloads.download` : `DownloadRequest` correct (mime + priorité) pour éviter le blocage à 0 %.
- [ ] `MainActivity` détail : bouton **⬇ Télécharger** déplacé **à côté de chaque épisode** pour les séries (`tag == "Série"`), conservé en haut pour les films (`tag == "Film"`).

## Phase 1 — Résolution des sources robuste

Propriétaire fichier : `StreamFlixProviderManager.kt`.

- [ ] Découverte de références **par édition** (titre + année) au lieu du titre seul.
- [ ] `editionMatches` assoupli : on garde un provider si l'édition correspond **ou** si l'épisode/saison demandé existe chez lui.
- [ ] Recherche de repli généralisée à tous les providers activés (comme le bloc Animes-Sama existant), avec budget 6 s.
- [ ] Déduplication finale inchangée + `rankSources` inchangé.

## Phase 2 — Validation vidéo & langue

Propriétaires fichiers : `MediaValidation.kt`, `Playback.kt`.

- [ ] `validateProgramDuration` : rejette un flux dont la durée HLS est incohérente (< 90 s = pub/extrait).
- [ ] Le portail `programDurationIssue` (SHORT/UNKNOWN_PROGRAM_ERROR) tourne dès que la durée du manifeste est connue.
- [ ] `preferredAudioLanguages` + `audioMatchesRequested` restent l'unique porte linguistique (VF/VOSTFR).

## Phase 3 — Lecteur & intégration Vidrift native

Propriétaires fichiers : `Vidrift.kt`, `Playback.kt`.

- [ ] `resolveVidriftStream` : chemin `/api/boot` + `/api/source` prioritaire, `vidriftAcceptsAudio` obligatoire, jamais de devinette.
- [ ] `resolveVidriftWebStream` (iframe) = **repli de capture** uniquement ; le résultat est toujours lu par l'ExoPlayer de TvSama.
- [ ] `resolveFirstVidrift` / `prewarmPlaybackSource` / `invalidateResolvedStream` inchangés.

## Journal d'exécution

| Date | Phase | Agent | Fichiers | Vérification |
|------|-------|-------|----------|--------------|
| — | 0 | `ses_dd8572408ffe48w2Q6MCb976rL` | DownloadsScreen / OfflineDownloads / MainActivity | build + tests ciblés |
| — | 1 | `ses_dd856da55ffeBFL8GOANOMpX71` | StreamFlixProviderManager | ColdSourceResolution / Vidrift |
| — | 2-3 | `ses_dd856bb6cffe3dc9aGq0p8x41W` | MediaValidation / Vidrift / Playback | Vidrift / SourceLanguageGuard |

## Commandes de vérification

```bash
cd TvSama_fixed
./gradlew :app:testDebugUnitTest --offline \
  --tests 'fr.nekotv.ColdSourceResolutionTest' \
  --tests 'fr.nekotv.VidriftTest' \
  --tests 'fr.nekotv.SourceLanguageGuardTest'
./gradlew :app:assembleDebug --offline
```