package androidx.activity.result

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract

class ActivityResult(val resultCode: Int, val data: Intent?) {
    override fun toString() = "ActivityResult{resultCode=$resultCode, data=$data}"
}

abstract class ActivityResultLauncher<I> {
    abstract val contract: ActivityResultContract<I, *>
    abstract fun launch(input: I, options: Any?)
    fun launch(input: I) = launch(input, null)
    abstract fun unregister()
}

fun ActivityResultLauncher<Unit>.launch() = launch(Unit)
