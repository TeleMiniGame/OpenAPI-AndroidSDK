package com.unite.sdk.demo

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.unite.sdk.slot.GameCenterEntry

/** Keeps a pending signed slot request alive across Activity/configuration recreation. */
internal class HallEntryModel : ViewModel() {
    val result = MutableLiveData<Result<GameCenterEntry>>()
    private var loading = false

    fun request(slot: String) {
        if (loading) return
        loading = true
        GameCenterEntry.load(slot) { response ->
            loading = false
            result.value = response
        }
    }
}

/** A retained tab using the same default WebView storage profile as the SDK's game pages. */
class HallFragment : Fragment() {
    private val slot get() = requireArguments().getString(SLOT).orEmpty()
    private lateinit var model: HallEntryModel
    private var browser: WebView? = null
    private var progress: ProgressBar? = null
    private var errorPanel: View? = null
    private var savedBrowser: Bundle? = null
    private var navigationStarted = false
    private var documentVisible = false
    private var failedUrl: String? = null

    private val reportVisible = Runnable {
        if (active() && documentVisible && browser?.isShown == true) entry()?.reportImpression()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = ViewModelProvider(this)[HallEntryModel::class.java]
        val restored = GameCenterEntry.restore(slot, savedInstanceState?.getBundle(ENTRY))
        if (restored != null) {
            if (model.result.value == null) model.result.value = Result.success(restored)
            savedBrowser = savedInstanceState?.getBundle(PAGE)
            failedUrl = savedInstanceState?.getString(FAILED_URL)?.takeIf(GameCenterEntry::isWebUrl)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        return FrameLayout(context).apply {
            val web = WebView(context).apply {
                visibility = View.INVISIBLE
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                webViewClient = client()
            }
            browser = web
            addView(web, FrameLayout.LayoutParams(-1,-1))
            progress = ProgressBar(context).also { addView(it, FrameLayout.LayoutParams(-2,-2, Gravity.CENTER)) }
            errorPanel = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(TextView(context).apply { setText(R.string.hall_tab_load_failed) })
                addView(Button(context).apply { setText(R.string.hall_tab_retry); setOnClickListener { retry() } })
                visibility = View.GONE
            }.also { addView(it, FrameLayout.LayoutParams(-1,-1)) }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        model.result.observe(viewLifecycleOwner) { response ->
            if (response.isFailure) displayFailure() else enterIfSelected()
        }
    }

    private fun active() = isResumed && !isHidden && view != null
    private fun entry() = model.result.value?.getOrNull()?.takeIf { it.isCurrent() }

    private fun enterIfSelected() {
        val web = browser ?: return
        if (!active()) return
        val endpoint = entry()
        if (endpoint == null) {
            if (model.result.value?.isFailure == true) displayFailure()
            else {
                showLoading()
                model.request(slot)
            }
            return
        }
        if (navigationStarted) {
            scheduleExposure()
            return
        }
        navigationStarted = true
        endpoint.reportOpen()
        val snapshot = savedBrowser
        savedBrowser = null
        if (snapshot != null && web.restoreState(snapshot) != null) {
            if (failedUrl != null) displayFailure() else showLoading()
        } else if (failedUrl != null) {
            displayFailure()
        } else {
            showLoading()
            web.loadUrl(endpoint.url)
        }
    }

    private fun retry() {
        val endpoint = entry()
        showLoading()
        if (endpoint == null) model.request(slot)
        else {
            val target = failedUrl?.takeIf(GameCenterEntry::isWebUrl) ?: endpoint.url
            failedUrl = null
            val web = browser ?: return
            if (web.url == target) web.reload() else web.loadUrl(target)
        }
    }

    private fun client() = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            !GameCenterEntry.isWebUrl(request.url.toString())

        @Deprecated("Compatibility with older WebView implementations")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
            !GameCenterEntry.isWebUrl(url)

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            if (view !== browser) return
            // Chromium can notify an HTTP main-frame failure before onPageStarted.
            // Only an explicit retry or Back starts a new attempt after that failure.
            if (failedUrl == null) showLoading() else displayFailure()
        }

        override fun onPageCommitVisible(view: WebView, url: String) = ready(view, url)
        override fun onPageFinished(view: WebView, url: String) = ready(view, url)

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (view === browser && request.isForMainFrame) failNavigation(request.url.toString())
        }
        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (view === browser && request.isForMainFrame && errorResponse.statusCode >= 400)
                failNavigation(request.url.toString())
        }
    }

    private fun ready(web: WebView, url: String) {
        if (web !== browser || !GameCenterEntry.isWebUrl(url) || failedUrl != null) return
        documentVisible = true
        progress?.visibility = View.GONE
        errorPanel?.visibility = View.GONE
        web.visibility = View.VISIBLE
        scheduleExposure()
    }

    private fun failNavigation(url: String) {
        failedUrl = url.takeIf(GameCenterEntry::isWebUrl) ?: entry()?.url
        displayFailure()
    }

    private fun showLoading() {
        documentVisible = false
        browser?.removeCallbacks(reportVisible)
        errorPanel?.visibility = View.GONE
        progress?.visibility = View.VISIBLE
    }

    private fun displayFailure() {
        documentVisible = false
        browser?.removeCallbacks(reportVisible)
        browser?.visibility = View.INVISIBLE
        progress?.visibility = View.GONE
        errorPanel?.visibility = View.VISIBLE
    }

    private fun scheduleExposure() {
        browser?.removeCallbacks(reportVisible)
        if (documentVisible && active()) browser?.postDelayed(reportVisible, 800)
    }

    /** True when the hall consumed Back by navigating in its own WebView. */
    fun handleBack(): Boolean {
        val web = browser ?: return false
        if (!active() || !web.canGoBack()) return false
        failedUrl = null
        web.goBack()
        return true
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) { browser?.onResume(); enterIfSelected() }
    }

    override fun onPause() {
        browser?.removeCallbacks(reportVisible)
        browser?.onPause()
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) { browser?.removeCallbacks(reportVisible); browser?.onPause() }
        else if (isResumed) { browser?.onResume(); enterIfSelected() }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        entry()?.let { out.putBundle(ENTRY, it.saveState()) }
        val snapshot = browser?.let { web -> Bundle().takeIf { web.saveState(it) != null } } ?: savedBrowser
        out.putBundle(PAGE, snapshot)
        out.putString(FAILED_URL, failedUrl)
    }

    override fun onDestroyView() {
        browser?.let { web ->
            if (navigationStarted) savedBrowser = Bundle().takeIf { web.saveState(it) != null }
            web.removeCallbacks(reportVisible)
            web.stopLoading()
            (web.parent as? ViewGroup)?.removeView(web)
            web.webViewClient = WebViewClient()
            web.destroy()
        }
        browser = null
        progress = null
        errorPanel = null
        navigationStarted = false
        documentVisible = false
        super.onDestroyView()
    }

    companion object {
        private const val SLOT = "hall.slot"
        private const val ENTRY = "hall.entry"
        private const val PAGE = "hall.browser"
        private const val FAILED_URL = "hall.failed"
        @JvmStatic fun newInstance(slotId: String) = HallFragment().apply {
            arguments = Bundle().apply { putString(SLOT, slotId) }
        }
    }
}
