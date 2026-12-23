# Rapports d'audit réseau

Les audits réseau (`-PnetworkAudit=true`) écrivent ici leurs rapports : disponibilité
des sources, lecteurs d'animés, chaînes en direct, génériques. Ils dépendent de l'état
des sites au moment du test : ils ne sont pas versionnés.

```bash
./gradlew :app:testDebugUnitTest --offline -PnetworkAudit=true --tests 'fr.nekotv.AnimeSiteNetworkTest'
```
