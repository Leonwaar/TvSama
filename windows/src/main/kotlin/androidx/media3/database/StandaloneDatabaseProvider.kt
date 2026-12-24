package androidx.media3.database

interface DatabaseProvider

/** Sur le bureau l'index des téléchargements est un fichier JSON : rien à ouvrir ici. */
class StandaloneDatabaseProvider(context: android.content.Context) : DatabaseProvider
