package com.streamflixreborn.streamflix.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.streamflixreborn.streamflix.database.dao.DownloadJobDao
import com.streamflixreborn.streamflix.database.dao.EpisodeDao
import com.streamflixreborn.streamflix.database.dao.MovieDao
import com.streamflixreborn.streamflix.database.dao.SeasonDao
import com.streamflixreborn.streamflix.database.dao.TvShowDao
import com.streamflixreborn.streamflix.database.entities.DownloadJob
import com.streamflixreborn.streamflix.utils.UserPreferences

class AppDatabase private constructor(context: Context, private val providerName: String) :
    SQLiteOpenHelper(context.applicationContext, "streamflix_downloads.db", null, 3) {

    private val appContext = context.applicationContext
    private val mediaDatabase get() = MediaDatabase.getInstance(appContext, providerName)

    fun movieDao(): MovieDao = mediaDatabase.movieDao()
    fun tvShowDao(): TvShowDao = mediaDatabase.tvShowDao()
    fun seasonDao(): SeasonDao = mediaDatabase.seasonDao()
    fun episodeDao(): EpisodeDao = mediaDatabase.episodeDao()
    fun runInTransaction(block: () -> Unit) = mediaDatabase.runInTransaction(block)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS download_jobs (
                id TEXT PRIMARY KEY,
                contentId TEXT NOT NULL,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                quality TEXT NOT NULL,
                language TEXT NOT NULL,
                subtitles TEXT NOT NULL,
                source TEXT NOT NULL,
                status TEXT NOT NULL,
                progress INTEGER NOT NULL,
                speed TEXT NOT NULL,
                error TEXT,
                attempts INTEGER NOT NULL,
                localPath TEXT,
                priority INTEGER NOT NULL,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                magnetUri TEXT,
                fileIndex INTEGER NOT NULL DEFAULT -1,
                showTitle TEXT NOT NULL DEFAULT '',
                poster TEXT NOT NULL DEFAULT '',
                season INTEGER NOT NULL DEFAULT 0,
                episode INTEGER NOT NULL DEFAULT 0,
                sizeBytes INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN magnetUri TEXT")
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN fileIndex INTEGER NOT NULL DEFAULT -1")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN showTitle TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN poster TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN season INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN episode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN sizeBytes INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val dao = object : DownloadJobDao {
        override fun getAllJobs(): List<DownloadJob> {
            val list = mutableListOf<DownloadJob>()
            readableDatabase.rawQuery("SELECT * FROM download_jobs ORDER BY createdAt DESC", null).use { c ->
                while (c.moveToNext()) list += c.toDownloadJob()
            }
            return list
        }

        override fun getJobById(id: String): DownloadJob? {
            readableDatabase.rawQuery("SELECT * FROM download_jobs WHERE id = ? LIMIT 1", arrayOf(id)).use { c ->
                return if (c.moveToFirst()) c.toDownloadJob() else null
            }
        }

        override fun insertJob(job: DownloadJob) {
            writableDatabase.insertWithOnConflict("download_jobs", null, job.toValues(), SQLiteDatabase.CONFLICT_REPLACE)
        }

        override fun updateJob(job: DownloadJob) {
            writableDatabase.update("download_jobs", job.toValues(), "id = ?", arrayOf(job.id))
        }

        override fun deleteJob(id: String) {
            writableDatabase.delete("download_jobs", "id = ?", arrayOf(id))
        }

        override fun countByContentId(contentId: String): Int {
            readableDatabase.rawQuery("SELECT COUNT(*) FROM download_jobs WHERE contentId = ?", arrayOf(contentId)).use { c ->
                return if (c.moveToFirst()) c.getInt(0) else 0
            }
        }
    }

    fun downloadJobDao(): DownloadJobDao = dao

    private fun DownloadJob.toValues() = ContentValues().apply {
        put("id", id)
        put("contentId", contentId)
        put("type", type)
        put("title", title)
        put("quality", quality)
        put("language", language)
        put("subtitles", subtitles)
        put("source", source)
        put("status", status)
        put("progress", progress)
        put("speed", speed)
        put("error", error)
        put("attempts", attempts)
        put("localPath", localPath)
        put("priority", priority)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("magnetUri", magnetUri)
        put("fileIndex", fileIndex)
        put("showTitle", showTitle)
        put("poster", poster)
        put("season", season)
        put("episode", episode)
        put("sizeBytes", sizeBytes)
    }

    private fun Cursor.toDownloadJob() = DownloadJob(
        id = getString(getColumnIndexOrThrow("id")),
        contentId = getString(getColumnIndexOrThrow("contentId")),
        type = getString(getColumnIndexOrThrow("type")),
        title = getString(getColumnIndexOrThrow("title")),
        quality = getString(getColumnIndexOrThrow("quality")),
        language = getString(getColumnIndexOrThrow("language")),
        subtitles = getString(getColumnIndexOrThrow("subtitles")),
        source = getString(getColumnIndexOrThrow("source")),
        status = getString(getColumnIndexOrThrow("status")),
        progress = getInt(getColumnIndexOrThrow("progress")),
        speed = getString(getColumnIndexOrThrow("speed")),
        error = getString(getColumnIndexOrThrow("error")),
        attempts = getInt(getColumnIndexOrThrow("attempts")),
        localPath = getString(getColumnIndexOrThrow("localPath")),
        priority = getInt(getColumnIndexOrThrow("priority")),
        createdAt = getLong(getColumnIndexOrThrow("createdAt")),
        updatedAt = getLong(getColumnIndexOrThrow("updatedAt")),
        magnetUri = getString(getColumnIndexOrThrow("magnetUri")),
        fileIndex = getInt(getColumnIndexOrThrow("fileIndex")),
        showTitle = getString(getColumnIndexOrThrow("showTitle")),
        poster = getString(getColumnIndexOrThrow("poster")),
        season = getInt(getColumnIndexOrThrow("season")),
        episode = getInt(getColumnIndexOrThrow("episode")),
        sizeBytes = getLong(getColumnIndexOrThrow("sizeBytes")),
    )

    companion object {
        private val instances = mutableMapOf<String, AppDatabase>()

        fun getInstance(context: Context): AppDatabase =
            getInstanceForProvider(UserPreferences.currentProvider?.name ?: "default", context)

        fun getInstanceForProvider(providerName: String, context: Context): AppDatabase = synchronized(this) {
            instances.getOrPut(providerName) { AppDatabase(context, providerName) }
        }

        fun resetInstance() = synchronized(this) {
            instances.values.forEach { it.close() }
            instances.clear()
            MediaDatabase.resetInstances()
        }

        fun databaseNameFor(providerName: String) = "${providerName.lowercase()}.db"
    }
}
