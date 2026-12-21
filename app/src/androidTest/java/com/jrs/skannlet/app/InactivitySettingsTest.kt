package com.jrs.skannlet.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InactivitySettingsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    @Before fun clear() { context.getSharedPreferences("user_inactivity", Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() = clear()

    @Test fun defaultsAndActivitySurviveNewStoreInstance() {
        val store = InactivitySettings(context)
        assertEquals(5, store.timeoutMinutes())
        val time = ActivityTime(12345, 500)
        assertEquals(time, store.lastActivity(time))
        store.saveTimeout(12)
        val reopened = InactivitySettings(context)
        assertEquals(12, reopened.timeoutMinutes())
        assertEquals(time, reopened.lastActivity(ActivityTime(99999, 999)))
    }
}
