package androidx.fragment.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity

open class FragmentActivity : ComponentActivity() {
    val supportFragmentManager: FragmentManager = FragmentManager()
}

class FragmentManager {
    val fragments: List<Fragment> get() = emptyList()
    fun findFragmentByTag(tag: String?): Fragment? = null
    fun findFragmentById(id: Int): Fragment? = null
}

open class Fragment {
    var arguments: Bundle? = null
    open val context: Context? get() = android.desktop.DesktopRuntime.currentActivity()
    fun requireContext(): Context = context ?: throw IllegalStateException("Fragment not attached")
    fun requireActivity(): FragmentActivity = android.desktop.DesktopRuntime.currentActivity() as? FragmentActivity ?: throw IllegalStateException("Fragment not attached")
    val activity: FragmentActivity? get() = android.desktop.DesktopRuntime.currentActivity() as? FragmentActivity
    val isAdded: Boolean get() = false
    val childFragmentManager: FragmentManager = FragmentManager()
    val parentFragmentManager: FragmentManager = FragmentManager()
}

open class DialogFragment : Fragment() {
    open fun dismiss() {}
    open fun show(manager: FragmentManager, tag: String?) {}
}
