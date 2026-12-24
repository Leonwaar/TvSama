package com.streamflixreborn.streamflix.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.streamflixreborn.streamflix.database.dao.TvShowDao
import com.streamflixreborn.streamflix.models.TvShow
import kotlinx.coroutines.Dispatchers

/** Bureau : même base Room qu'Android, ouverte avec le SQLite embarqué d'androidx. */
@Database(entities = [TvShow::class], version = 5, exportSchema = false)
@TypeConverters(Converters::class)
abstract class SerienStreamDatabase: RoomDatabase() {

    abstract fun tvShowDao(): TvShowDao

    companion object {
        @Volatile private var instance: SerienStreamDatabase? = null

        fun getInstance(context: Context): SerienStreamDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder<SerienStreamDatabase>(
                    name = context.getDatabasePath("serien_stream.db").absolutePath,
                )
                    .setDriver(BundledSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
