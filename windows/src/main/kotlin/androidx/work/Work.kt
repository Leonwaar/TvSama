package androidx.work

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * WorkManager du bureau : les tâches s'exécutent dans le processus, en arrière-plan, avec la même
 * politique d'unicité ; une tâche en « retry » est relancée plus tard (backoff exponentiel).
 */
enum class NetworkType { NOT_REQUIRED, CONNECTED, UNMETERED, NOT_ROAMING, METERED, TEMPORARILY_UNMETERED }
enum class ExistingWorkPolicy { REPLACE, KEEP, APPEND, APPEND_OR_REPLACE }
enum class ExistingPeriodicWorkPolicy { REPLACE, KEEP, UPDATE, CANCEL_AND_REENQUEUE }

class Constraints private constructor(val requiredNetworkType: NetworkType) {
    class Builder {
        private var network = NetworkType.NOT_REQUIRED
        fun setRequiredNetworkType(type: NetworkType) = apply { network = type }
        fun build() = Constraints(network)
    }
    companion object { @JvmField val NONE = Constraints(NetworkType.NOT_REQUIRED) }
}

class WorkerParameters internal constructor(val id: java.util.UUID, val inputData: Data)

class Data(private val values: Map<String, Any?> = emptyMap()) {
    fun getString(key: String): String? = values[key] as? String
    fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
    fun getInt(key: String, default: Int) = values[key] as? Int ?: default
    fun getLong(key: String, default: Long) = values[key] as? Long ?: default
    companion object { @JvmField val EMPTY = Data() }
}

abstract class ListenableWorker(val applicationContext: Context, private val params: WorkerParameters) {
    val inputData: Data get() = params.inputData
    val id: java.util.UUID get() = params.id
    sealed class Result {
        class Success(val outputData: Data = Data.EMPTY) : Result()
        class Failure(val outputData: Data = Data.EMPTY) : Result()
        object Retry : Result()
        companion object {
            @JvmStatic fun success(): Result = Success()
            @JvmStatic fun success(data: Data): Result = Success(data)
            @JvmStatic fun failure(): Result = Failure()
            @JvmStatic fun retry(): Result = Retry
        }
    }
}

abstract class CoroutineWorker(appContext: Context, params: WorkerParameters) : ListenableWorker(appContext, params) {
    abstract suspend fun doWork(): Result
}

abstract class WorkRequest internal constructor(
    val id: java.util.UUID,
    internal val workerClass: Class<out ListenableWorker>,
    internal val constraints: Constraints,
    internal val inputData: Data,
    internal val initialDelayMillis: Long,
)

class OneTimeWorkRequest internal constructor(id: java.util.UUID, workerClass: Class<out ListenableWorker>, constraints: Constraints, inputData: Data, delay: Long) :
    WorkRequest(id, workerClass, constraints, inputData, delay) {
    class Builder(private val workerClass: Class<out ListenableWorker>) {
        private var constraints = Constraints.NONE
        private var data = Data.EMPTY
        private var delayMillis = 0L
        fun setConstraints(constraints: Constraints) = apply { this.constraints = constraints }
        fun setInputData(data: Data) = apply { this.data = data }
        fun setInitialDelay(duration: Long, unit: java.util.concurrent.TimeUnit) = apply { delayMillis = unit.toMillis(duration) }
        fun addTag(tag: String) = this
        fun build() = OneTimeWorkRequest(java.util.UUID.randomUUID(), workerClass, constraints, data, delayMillis)
    }
}

inline fun <reified W : ListenableWorker> OneTimeWorkRequestBuilder(): OneTimeWorkRequest.Builder = OneTimeWorkRequest.Builder(W::class.java)

class WorkManager private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val unique = ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    fun enqueue(request: WorkRequest) { start(request) }

    fun enqueueUniqueWork(name: String, policy: ExistingWorkPolicy, request: OneTimeWorkRequest) {
        synchronized(unique) {
            val running = unique[name]
            if (running != null && running.isActive) {
                if (policy == ExistingWorkPolicy.KEEP) return
                running.cancel()
            }
            unique[name] = start(request)
        }
    }

    fun cancelUniqueWork(name: String) { unique.remove(name)?.cancel() }

    private fun start(request: WorkRequest) = scope.launch {
        delay(request.initialDelayMillis)
        var attempt = 0
        while (true) {
            val worker = request.workerClass.getDeclaredConstructor(Context::class.java, WorkerParameters::class.java)
                .newInstance(context, WorkerParameters(request.id, request.inputData)) as? CoroutineWorker ?: return@launch
            val result = runCatching { worker.doWork() }.getOrElse { ListenableWorker.Result.failure() }
            if (result !is ListenableWorker.Result.Retry || attempt >= 5) return@launch
            delay(30_000L shl attempt++)
        }
    }

    companion object {
        @Volatile private var instance: WorkManager? = null
        @JvmStatic fun getInstance(context: Context): WorkManager =
            instance ?: synchronized(this) { instance ?: WorkManager(context.applicationContext ?: context).also { instance = it } }
    }
}
