package androidx.media3.exoplayer.offline

import android.net.Uri

class DownloadRequest(@JvmField val id: String, @JvmField val uri: Uri, @JvmField val mimeType: String?) {
    class Builder(private val id: String, private val uri: Uri) {
        private var mimeType: String? = null
        fun setMimeType(mimeType: String?) = apply { this.mimeType = mimeType }
        fun setCustomCacheKey(key: String?) = this
        fun setData(data: ByteArray?) = this
        fun build() = DownloadRequest(id, uri, mimeType)
    }
}

class Download(
    @JvmField val request: DownloadRequest,
    @JvmField val state: Int,
    @JvmField val startTimeMs: Long,
    @JvmField val updateTimeMs: Long,
    @JvmField val contentLength: Long,
    @JvmField val failureReason: Int,
    private val downloaded: Long,
    private val percent: Float,
) {
    val bytesDownloaded: Long get() = downloaded
    val percentDownloaded: Float get() = percent
    val isTerminalState: Boolean get() = state == STATE_COMPLETED || state == STATE_FAILED

    companion object {
        const val STATE_QUEUED = 0
        const val STATE_STOPPED = 1
        const val STATE_DOWNLOADING = 2
        const val STATE_COMPLETED = 3
        const val STATE_FAILED = 4
        const val STATE_REMOVING = 5
        const val STATE_RESTARTING = 7
        const val FAILURE_REASON_NONE = 0
        const val FAILURE_REASON_UNKNOWN = 1
    }
}

interface DownloadCursor : java.io.Closeable {
    val count: Int
    val download: Download
    fun moveToNext(): Boolean
}

interface DownloadIndex {
    fun getDownload(id: String): Download?
    fun getDownloads(vararg states: Int): DownloadCursor
}
