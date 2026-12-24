package com.streamflixreborn.streamflix.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.streamflixreborn.streamflix.database.dao.EpisodeDao
import com.streamflixreborn.streamflix.database.dao.MovieDao
import com.streamflixreborn.streamflix.database.dao.SeasonDao
import com.streamflixreborn.streamflix.database.dao.TvShowDao
import com.streamflixreborn.streamflix.models.Episode
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Season
import com.streamflixreborn.streamflix.models.TvShow
import kotlinx.coroutines.Dispatchers

/**
 * Bureau : même base Room qu'Android (mêmes entités, version 5, mêmes migrations), ouverte avec le
 * SQLite embarqué d'androidx. Les migrations reçoivent une connexion SQLite au lieu d'un
 * SupportSQLiteDatabase ; les instructions SQL sont identiques.
 */
@Database(
    entities = [
        Episode::class,
        Movie::class,
        Season::class,
        TvShow::class,
    ],
    version = 5,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class MediaDatabase : RoomDatabase() {

    abstract fun movieDao(): MovieDao
    abstract fun tvShowDao(): TvShowDao
    abstract fun seasonDao(): SeasonDao
    abstract fun episodeDao(): EpisodeDao

    companion object {

        private val instances = mutableMapOf<String, MediaDatabase>()

        fun getInstance(context: Context, providerName: String): MediaDatabase = synchronized(this) {
            instances.getOrPut(providerName) { buildDatabase(context, providerName) }
        }

        fun resetInstances() = synchronized(this) {
            instances.values.forEach { it.close() }
            instances.clear()
        }

        private fun buildDatabase(context: Context, providerName: String) =
            Room.databaseBuilder<MediaDatabase>(
                name = context.getDatabasePath("${providerName.lowercase()}.db").absolutePath,
            )
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addMigrations(MIGRATION_1_2)
                .addMigrations(MIGRATION_2_3)
                .addMigrations(MIGRATION_3_4)
                .addMigrations(MIGRATION_4_5)
                .build()

        private val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE episodes ADD COLUMN watchedDate TEXT")
                connection.execSQL("ALTER TABLE episodes ADD COLUMN lastEngagementTimeUtcMillis INTEGER")
                connection.execSQL("ALTER TABLE episodes ADD COLUMN lastPlaybackPositionMillis INTEGER")
                connection.execSQL("ALTER TABLE episodes ADD COLUMN durationMillis INTEGER")
                connection.execSQL("ALTER TABLE movies ADD COLUMN watchedDate TEXT")
                connection.execSQL("ALTER TABLE movies ADD COLUMN lastEngagementTimeUtcMillis INTEGER")
                connection.execSQL("ALTER TABLE movies ADD COLUMN lastPlaybackPositionMillis INTEGER")
                connection.execSQL("ALTER TABLE movies ADD COLUMN durationMillis INTEGER")
            }
        }

        private val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("CREATE TABLE `episodes_temp` (`id` TEXT NOT NULL, `number` INTEGER NOT NULL, `title` TEXT, `poster` TEXT, `tvShow` TEXT, `season` TEXT, `released` TEXT, `isWatched` INTEGER NOT NULL, `watchedDate` TEXT, `lastEngagementTimeUtcMillis` INTEGER, `lastPlaybackPositionMillis` INTEGER, `durationMillis` INTEGER, PRIMARY KEY(`id`))")
                connection.execSQL("INSERT INTO episodes_temp SELECT * FROM episodes")
                connection.execSQL("DROP TABLE episodes")
                connection.execSQL("ALTER TABLE episodes_temp RENAME TO episodes")
                connection.execSQL("CREATE TABLE `movies_temp` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `overview` TEXT, `runtime` INTEGER, `trailer` TEXT, `quality` TEXT, `rating` REAL, `poster` TEXT, `banner` TEXT, `released` TEXT, `isFavorite` INTEGER NOT NULL, `isWatched` INTEGER NOT NULL, `watchedDate` TEXT, `lastEngagementTimeUtcMillis` INTEGER, `lastPlaybackPositionMillis` INTEGER, `durationMillis` INTEGER, PRIMARY KEY(`id`))")
                connection.execSQL("INSERT INTO movies_temp SELECT * FROM movies")
                connection.execSQL("DROP TABLE movies")
                connection.execSQL("ALTER TABLE movies_temp RENAME TO movies")
                connection.execSQL("CREATE TABLE `seasons_temp` (`id` TEXT NOT NULL, `number` INTEGER NOT NULL, `title` TEXT, `poster` TEXT, `tvShow` TEXT, PRIMARY KEY(`id`))")
                connection.execSQL("INSERT INTO seasons_temp SELECT * FROM seasons")
                connection.execSQL("DROP TABLE seasons")
                connection.execSQL("ALTER TABLE seasons_temp RENAME TO seasons")
                connection.execSQL("CREATE TABLE `tv_shows_temp` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `overview` TEXT, `runtime` INTEGER, `trailer` TEXT, `quality` TEXT, `rating` REAL, `poster` TEXT, `banner` TEXT, `released` TEXT, `isFavorite` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                connection.execSQL("INSERT INTO tv_shows_temp SELECT * FROM tv_shows")
                connection.execSQL("DROP TABLE tv_shows")
                connection.execSQL("ALTER TABLE tv_shows_temp RENAME TO tv_shows")
            }
        }

        private val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE tv_shows ADD COLUMN isWatching INTEGER DEFAULT 1 NOT NULL")
            }
        }

        private val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(connection: SQLiteConnection) {
                addColumnIfMissing(connection, "movies", "favoritedAtMillis", "INTEGER")
                addColumnIfMissing(connection, "movies", "lastPlayedAtMillis", "INTEGER")
                addColumnIfMissing(connection, "tv_shows", "favoritedAtMillis", "INTEGER")
                addColumnIfMissing(connection, "tv_shows", "lastPlayedAtMillis", "INTEGER")
                addColumnIfMissing(connection, "tv_shows", "lastPlayedEpisodeId", "TEXT")
            }
        }

        private fun addColumnIfMissing(connection: SQLiteConnection, table: String, column: String, type: String) {
            val exists = connection.prepare("PRAGMA table_info(`$table`)").use { statement ->
                val nameColumn = (0 until statement.getColumnCount()).firstOrNull { statement.getColumnName(it) == "name" } ?: -1
                var found = false
                while (nameColumn >= 0 && statement.step()) if (statement.getText(nameColumn) == column) { found = true; break }
                found
            }
            if (!exists) connection.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $type")
        }
    }
}

/** Android : RoomDatabase.runInTransaction. Les opérations Room du bureau sont chacune atomiques. */
fun RoomDatabase.runInTransaction(block: () -> Unit) = block()
