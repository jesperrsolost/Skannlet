package com.jrs.skannlet.app

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.jrs.skannlet.MainActivity
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class InactivityInputTest {
    @Test fun semanticTabAndWheelReachContentAndRefreshActivity() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val settings = InactivitySettings(instrumentation.targetContext)
        val selected = AtomicBoolean()
        val offset = AtomicInteger()
        fun timestamp() = settings.lastActivity(currentActivityTime()).elapsed

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[AppViewModel::class.java]
                activity.setContent {
                    CompositionLocalProvider(LocalUserActivity provides model::onUserActivity) {
                        Column {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = false,
                                    onClick = withUserActivity { selected.set(true) },
                                    icon = { Text("Review tab") },
                                )
                            }
                            val scroll = rememberUserScrollState()
                            offset.set(scroll.value)
                            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                                repeat(100) { Text("Row $it") }
                            }
                        }
                    }
                }
            }
            fun tab(): AccessibilityNodeInfo? {
                val root = automation.rootInActiveWindow ?: return null
                fun findLabel(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                    if (node.text?.toString() == "Review tab") return node
                    for (index in 0 until node.childCount) {
                        node.getChild(index)?.let { child -> findLabel(child)?.let { return it } }
                    }
                    return null
                }
                var node = findLabel(root)
                while (node != null && !node.isClickable) node = node.parent
                return node
            }
            await { tab() != null }
            val beforeTab = timestamp()
            assertTrue(tab()!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await { selected.get() && timestamp() > beforeTab }
            val beforeWheel = timestamp()
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val point = MotionEvent.PointerCoords().apply {
                    x = decor.width / 2f
                    y = decor.height / 2f
                    setAxisValue(MotionEvent.AXIS_VSCROLL, -3f)
                }
                val pointer = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
                val now = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
                    arrayOf(pointer), arrayOf(point), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
                try {
                    activity.dispatchGenericMotionEvent(event)
                } finally {
                    event.recycle()
                }
            }
            await { offset.get() > 0 && timestamp() > beforeWheel }
            // Start a new write window after the wheel animation finishes.
            instrumentation.waitForIdleSync()
            SystemClock.sleep(1_100)
            val beforeScroll = timestamp()
            val previousOffset = offset.get()
            fun scrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.isScrollable) return node
                for (index in 0 until node.childCount) {
                    node.getChild(index)?.let { child -> scrollable(child)?.let { return it } }
                }
                return null
            }
            val list = requireNotNull(scrollable(automation.rootInActiveWindow))
            assertTrue(list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
            await { offset.get() > previousOffset && timestamp() > beforeScroll }
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(30)
        assertTrue(condition())
    }
}
