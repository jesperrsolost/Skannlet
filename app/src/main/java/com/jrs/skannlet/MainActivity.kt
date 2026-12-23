package com.jrs.skannlet

import android.os.Bundle
import android.content.SharedPreferences
import com.jrs.skannlet.data.sync.ProductSync
import com.jrs.skannlet.data.sync.ProjectSync
import android.view.MotionEvent
import android.view.KeyEvent
import androidx.activity.viewModels
import com.jrs.skannlet.app.AppViewModel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jrs.skannlet.app.OmfScannerApp
import com.jrs.skannlet.ui.theme.AppTheme

class MainActivity : ComponentActivity() {
    private val appViewModel: AppViewModel by viewModels { AppViewModel.Factory(applicationContext) }
    private var lastTouchActivityTime = 0L
    private val syncListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "last_success") appViewModel.refreshProducts()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ProductSync.preferences(this).registerOnSharedPreferenceChangeListener(syncListener)
        enableEdgeToEdge()
        setContent {
            AppTheme(dynamicColor = false) {
                OmfScannerApp(appViewModel)
            }
        }
    }
    override fun onResume() {
        super.onResume()
        appViewModel.checkInactivity()
        ProductSync.enqueue(this)
        ProjectSync.enqueue(this)
    }

    override fun onDestroy() {
        ProductSync.preferences(this).unregisterOnSharedPreferenceChangeListener(syncListener)
        super.onDestroy()
    }

    override fun onStop() {
        appViewModel.flushUserActivity()
        super.onStop()
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) appViewModel.onUserActivity()
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_UP ||
            (event.actionMasked == MotionEvent.ACTION_MOVE && event.eventTime - lastTouchActivityTime >= 1_000L)
        ) {
            lastTouchActivityTime = event.eventTime
            appViewModel.onUserActivity()
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) appViewModel.onUserActivity()
        return super.dispatchKeyEvent(event)
    }
}
