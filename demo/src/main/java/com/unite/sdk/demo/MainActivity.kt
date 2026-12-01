package com.unite.sdk.demo

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle

class MainActivity : AppCompatActivity() {
    private lateinit var navigation: RadioGroup
    private var selected = NATIVE

    private val hallBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val hall = supportFragmentManager.findFragmentByTag(HALL) as? HallFragment
            if (hall?.handleBack() != true) navigation.check(R.id.native_tab)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContentView(R.layout.activity_main_tabs)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById<View>(R.id.main_tabs_root)) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                or WindowInsetsCompat.Type.ime())
            root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        navigation = findViewById(R.id.main_navigation)
        selected = savedInstanceState?.getString(SELECTED) ?: NATIVE
        val currentButton = if (selected == HALL) R.id.hall_tab else R.id.native_tab
        navigation.check(currentButton)
        showPage(selected)
        navigation.setOnCheckedChangeListener { _, id ->
            val tag = if (id == R.id.hall_tab) HALL else NATIVE
            if (tag != selected) showPage(tag)
        }
        onBackPressedDispatcher.addCallback(this, hallBack)
        if (savedInstanceState == null) GameShortcuts.openFrom(this, intent)
    }

    private fun showPage(tag: String) {
        val manager = supportFragmentManager
        val previous = manager.findFragmentByTag(if (tag == HALL) NATIVE else HALL)
        val existing = manager.findFragmentByTag(tag)
        val page: Fragment = existing ?: if (tag == HALL) {
            HallFragment.newInstance(BuildConfig.UNITE_HALL_SLOT_ID)
        } else NativeComponentsFragment()
        val transaction = manager.beginTransaction().setReorderingAllowed(true)
        if (previous != null) transaction.hide(previous).setMaxLifecycle(previous, Lifecycle.State.STARTED)
        if (existing == null) transaction.add(R.id.main_page, page, tag) else transaction.show(page)
        transaction.setMaxLifecycle(page, Lifecycle.State.RESUMED).setPrimaryNavigationFragment(page).commitNow()
        selected = tag
        hallBack.isEnabled = tag == HALL
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SELECTED, selected)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        GameShortcuts.openFrom(this, intent)
    }

    private companion object {
        const val NATIVE = "native"
        const val HALL = "hall"
        const val SELECTED = "selected_page"
    }
}
