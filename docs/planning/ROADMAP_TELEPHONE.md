# Feuille de route : application utile, flexible et simple (téléphone + TV)

Mise à jour le 18 décembre 2026 (v1.16.95).
✅ vérifié à l'écran ou sur l'émulateur · 🔧 corrigé, pas encore observé en conditions réelles · ☐ à faire

## 1. Téléchargements : vraiment hors ligne
- ✅ Un fichier téléchargé est lu tel quel, sans contrôle de langue ni de durée (`OfflineDeviceTest`).
- ✅ « Passer l'intro », épisode suivant/précédent et reprise de position, réseau bloqué.
- ✅ Les sous-titres externes sont enregistrés et relus avec la vidéo.
- ✅ Un fichier illisible affiche un message et « Retour aux téléchargements » ; aucune recherche en ligne.
- ✅ Un vrai torrent (Saiki S1E2) téléchargé en entier puis lu hors ligne sur la release (Waydroid).
- ✅ Les téléchargements interrompus reprennent environ 20 s après l'ouverture de l'app (avant : bloqués pour toujours).
- ✅ Plantage natif pendant les torrents : 3 lancements sur 8 avant, 0 sur 12 après. L'OpenSSL de libtorrent4j 2.1.0-39 ne compte pas ses références de façon atomique ; le disque et le hachage passent donc sur un seul fil.
- ✅ Les téléchargements torrent se mettent en pause pendant la lecture d'un torrent en ligne, puis reprennent.
- ☐ « Supprimer » efface un épisode sans confirmation : en demander une.
- 🔧 Timecodes et sous-titres récupérés au lancement du téléchargement (3 essais pour les timecodes, puis à la lecture).
- ☐ Les téléchargements faits avant la v1.16.93 n'ont ni timecodes ni sous-titres externes : à retélécharger si besoin.
- ☐ Sur un vrai appareil : torrent téléchargé en entier puis lu en mode avion.

## 2. Lecture en ligne sur téléphone
- ✅ Les erreurs s'affichent aussi en plein écran (avant : écran noir).
- ✅ Un torrent mort bascule seul sur un autre lecteur.
- 🔧 Une coupure réseau brève relance la même source à la même position (2, 4 puis 6 s) avant d'en changer.
- 🔧 Wi-Fi maintenu actif pendant la lecture.
- ☐ Relever les messages d'erreur exacts sur le téléphone concerné : les causes restantes dépendent du modèle et du réseau.
- ☐ Vérifier HEVC 10 bits et la reprise après une longue pause (liens expirés).

- ✅ Saiki en VF : la saison 4 « Le retour » (seule doublée) est dans la fiche principale, 3 torrents VF, piste française vérifiée à la lecture (`SeparateSeasonsTest`).
- ✅ Après une bascule automatique en VOSTFR, la version demandée est réessayée sur une autre saison ou avec « Actualiser ».
- ✅ VOSTFR d'un anime multi-audio : piste japonaise, plus le doublage anglais.

## 3. Interface téléphone
- ✅ Chiffres de retour/avance rapide centrés dans leur cercle, téléphone et TV.
- ✅ Lecteur : paysage plein écran, boutons tactiles, sous-titres visibles, un seul Retour pour quitter.
- ✅ Fiche : affiche réduite et synopsis repliable, « Regarder » visible sans défiler.
- ✅ Accueil et Recherche en paysage ; Réglages, Téléchargements, Sources, TV et Direct en portrait.
- ☐ Barre de navigation en bas à la place du menu défilant.

## 4. TV et projecteur
- ✅ Télécommande : OK met en pause et relance même quand les commandes sont masquées (avant : touche perdue jusqu'à une flèche), et le focus de départ est sur lecture/pause (`PlayerFocusTest`).
- ✅ Icônes du lecteur correctes dans la release (avant : noires, réglages absents ; `PlayerIconsTest`).
- ✅ Accueil et Réglages inchangés. Les tailles du lecteur restent celles de la TV (`isPairingScreen`).

## 5. Avant chaque version
1. `./gradlew :app:testDebugUnitTest :streamflix:testDebugUnitTest :app:assembleRelease --offline` : 0 échec.
2. `OfflineDeviceTest` sur un émulateur ou un appareil.
3. Toujours sur l'APK release (les ressources diffèrent du debug) : captures TV et téléphone (720×1600 et 1600×720, densité 320) : Accueil, Recherche, fiche, lecteur, Téléchargements, Réglages.
4. Augmenter `versionCode`/`versionName`, publier l'APK avec « universal » dans son nom.
