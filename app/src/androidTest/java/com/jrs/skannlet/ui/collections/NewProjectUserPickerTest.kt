package com.jrs.skannlet.ui.collections

import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.jrs.skannlet.MainActivity
import com.jrs.skannlet.app.CollectionListItemUiState
import com.jrs.skannlet.app.CollectionsUiState
import com.jrs.skannlet.app.UserUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class NewProjectUserPickerTest {
    @Test fun bothEntryPointsRequireUserSelectionAndHandleFailureAndCancellation() {
        for (hasProjects in listOf(false, true)) {
            val selected = AtomicReference<String>()
            val failBob = AtomicBoolean(true)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CollectionsRoute(
                            uiState = CollectionsUiState(items = if (hasProjects) listOf(
                                CollectionListItemUiState("id", 1, "Existing", scanCount = 0,
                                    updatedAt = 0, isActive = true, isLocked = false),
                            ) else emptyList()),
                            activeUserName = "Alice",
                            users = listOf(UserUiState("a", "Alice", true), UserUiState("b", "Bob", false)),
                            onCreateCollection = { _, _ -> },
                            onOpenCollection = {}, onSetActiveCollection = {},
                            onSetCollectionReturnStatus = { _, _ -> }, onLockCollection = {},
                            onUnlockCollection = {}, onDeleteCollection = {}, onSetActiveUser = {},
                            onSelectUserForNewCollection = { id ->
                                selected.set(id)
                                if (id == "b" && failBob.getAndSet(false)) "Brukeren kunne ikke aktiveres." else null
                            },
                        )
                    }
                }
                val button = if (hasProjects) "Nytt prosjekt" else "Opprett prosjekt"
                click(button)
                awaitText("Velg aktiv bruker")
                click("Avbryt")
                awaitText(button)
                assertEquals(null, selected.get())
                click(button)
                click("Bob")
                awaitText("Brukeren kunne ikke aktiveres.")
                click(if (hasProjects) "Alice (aktiv)" else "Bob")
                awaitText("Navn på prosjekt")
                assertEquals(if (hasProjects) "a" else "b", selected.get())
            }
        }
    }

    @Test fun projectTypeSelectionAndCancellation() {
        val created = AtomicReference<Pair<String, Boolean>?>(null)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CollectionsRoute(
                        uiState = CollectionsUiState(items = emptyList()),
                        activeUserName = "Alice",
                        users = listOf(UserUiState("a", "Alice", true)),
                        onCreateCollection = { name, isReturn -> created.set(name to isReturn) },
                        onOpenCollection = {}, onSetActiveCollection = {},
                        onSetCollectionReturnStatus = { _, _ -> }, onLockCollection = {},
                        onUnlockCollection = {}, onDeleteCollection = {}, onSetActiveUser = {},
                        onSelectUserForNewCollection = { null },
                    )
                }
            }

            fun openNameDialog() {
                click("Opprett prosjekt")
                click("Alice (aktiv)")
                awaitText("Navn på prosjekt")
            }

            openNameDialog()
            awaitText("Neste")
            val next = generateSequence(find("Neste")) { it.parent }
            assertTrue("Blank name should not advance", next.any { !it.isEnabled })
            click("Avbryt")
            assertEquals(null, created.get())

            openNameDialog()
            setName("  Testprosjekt  ")
            click("Neste")
            awaitText("Velg prosjekttype")
            click("Avbryt")
            assertEquals(null, created.get())

            openNameDialog()
            setName("15262")
            val suggestedTitle = "15262 – Jessheim Is og Flerbrukshall"
            click(suggestedTitle)
            click("Neste")
            click("Utlevering")
            assertEquals(suggestedTitle to false, created.get())
            created.set(null)

            for ((label, isReturn) in listOf("Utlevering" to false, "Retur" to true)) {
                openNameDialog()
                setName("  Testprosjekt  ")
                click("Neste")
                click(label)
                assertEquals("Testprosjekt" to isReturn, created.get())
                created.set(null)
            }
        }
    }

    private fun setName(name: String) {
        awaitText("Navn på prosjekt")
        val deadline = SystemClock.elapsedRealtime() + 5_000
        var field = findNode { it.isEditable }
        while (field == null && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(30)
            field = findNode { it.isEditable }
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name)
        }
        assertTrue("Could not enter project name", field?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) == true)
    }

    private fun find(text: String): AccessibilityNodeInfo? = findNode { it.text?.toString() == text }

    private fun findNode(matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return null
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (matches(node)) return node
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { child -> search(child)?.let { return it } }
            }
            return null
        }
        return search(root)
    }

    private fun awaitText(text: String) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (find(text) == null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(30)
        assertTrue("Missing $text", find(text) != null)
    }

    private fun click(text: String) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        do {
            val button = generateSequence(find(text)) { it.parent }.firstOrNull { it.isClickable }
            if (button?.isEnabled == true &&
                button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) return
            SystemClock.sleep(30)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Could not click $text")
    }
}
