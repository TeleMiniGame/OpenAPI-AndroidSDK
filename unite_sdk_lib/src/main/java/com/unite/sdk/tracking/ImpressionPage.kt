package com.unite.sdk.tracking

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.View
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import com.unite.sdk.R
import java.util.WeakHashMap

/**
 * Standard views use the nearest bound page, then the AndroidX view tree owner, then the
 * containing Activity. Bind explicitly for multiple logical pages sharing one owner.
 * Retain the instance across tab changes, view rebinds and configuration changes.
 * Discard it when the page is permanently removed.
 */
class ImpressionPage {
    private val seen = mutableSetOf<Pair<String, String>>()

    /** Bind before attaching slot views. The closest bound ancestor wins. */
    fun bindTo(root: View) {
        if (root.getTag(R.id.unite_impression_page) === this) return
        root.setTag(R.id.unite_impression_page, this)
        root.requestLayout()
    }

    internal fun first(slot: String, game: String): Boolean = seen.add(slot to game)

    private fun snapshot(): ArrayList<String> = ArrayList<String>(seen.size * 2).also { out ->
        seen.forEach { (slot, id) -> out.add(slot); out.add(id) }
    }

    internal class Holder : ViewModel() {
        val page = ImpressionPage()
    }

    companion object {
        /** A retained Activity, Fragment, or navigation back-stack entry owns exactly one cycle. */
        @JvmStatic
        fun forOwner(owner: ViewModelStoreOwner): ImpressionPage =
            ViewModelProvider(owner)[Holder::class.java].page

        private val activityPages = WeakHashMap<Activity, ImpressionPage>()
        private var installed = false
        private const val STATE = "com.unite.sdk.tracking.seen"

        internal fun install(context: Context) {
            val app = context.applicationContext as? Application ?: return
            synchronized(activityPages) {
                if (installed) return
                installed = true
            }
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, state: Bundle?) {
                    val records = state?.getStringArrayList(STATE) ?: return
                    val page = activityPages.getOrPut(activity) { ImpressionPage() }
                    for (i in 0 until records.size - 1 step 2) page.first(records[i], records[i + 1])
                }
                override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) {
                    activityPages[activity]?.let { out.putStringArrayList(STATE, it.snapshot()) }
                }
                override fun onActivityDestroyed(activity: Activity) { activityPages.remove(activity) }
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
            })
        }

        internal fun of(view: View): ImpressionPage {
            var ancestor: View? = view
            while (ancestor != null) {
                (ancestor.getTag(R.id.unite_impression_page) as? ImpressionPage)?.let { return it }
                ancestor = ancestor.parent as? View
            }
            view.findViewTreeViewModelStoreOwner()?.let { return forOwner(it) }
            var context = view.context
            while (context is ContextWrapper) {
                if (context is Activity) return activityPages.getOrPut(context) { ImpressionPage() }
                val base = context.baseContext
                if (base === context) break
                context = base
            }
            return ImpressionPage().also { it.bindTo(view.rootView) }
        }
    }
}
