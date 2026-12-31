package dev.swipetask

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkflowTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>()
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication() as SwipeApp
    private val store get() = app.store

    private fun shot(name: String) {
        val path = System.getProperty("shots") ?: return
        screen.waitForIdle()
        screen.runOnUiThread {
            val root = screen.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(path, "$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
    }

    private fun awaitText(text: String) {
        screen.waitUntil(8000) { screen.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        screen.waitForIdle()
    }

    @Test fun createSwipeSnoozeCompleteAndReopen() {
        awaitText("New task")
        shot("empty")
        screen.onNodeWithText("New task").performClick()
        awaitText("Task title")
        screen.onNodeWithText("Task title").performTextInput("Review class notes")
        screen.onAllNodesWithText("University").onLast().performScrollTo().performClick()
        screen.onNodeWithText("Add task").performScrollTo().performClick()
        awaitText("Review class notes")
        screen.onNodeWithText("Review class notes").performTouchInput { swipeRight() }
        awaitText("Snooze")
        screen.onNodeWithText("Done").assertIsDisplayed()
        shot("reveal")
        screen.onNodeWithText("Snooze").performClick()
        awaitText("+30m")
        screen.onNodeWithText("+30m").performClick()
        screen.waitUntil(8000) { store.state.value?.tasks?.firstOrNull()?.status == SNOOZED }
        screen.onNodeWithText("Review class notes").performTouchInput { swipeRight() }
        awaitText("Done")
        screen.onNodeWithText("Done").performClick()
        screen.waitUntil(8000) { store.state.value?.tasks?.firstOrNull()?.status == DONE }
        screen.onNodeWithText("Completed").performScrollTo().performClick()
        awaitText("Review class notes")
        screen.onNodeWithContentDescription("Reopen Review class notes").performClick()
        screen.waitUntil(8000) { store.state.value?.tasks?.firstOrNull()?.status == PENDING }
        assertEquals(3L, store.state.value!!.tasks.first().category)
    }

    @Test fun differentListsAndThemes() {
        awaitText("New task")
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val tomorrow = LocalDate.now().plusDays(1).atNine()
        val items = listOf(
            Task(1,3,"Review class notes","Software design patterns", tomorrow),
            Task(2,2,"Pick up groceries", due = tomorrow + 3600000L),
            Task(3,4,"Go for a walk"),
            Task(4,1,"Organize photos")
        )
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            store.restore(Snapshot(defaults, items, Prefs()))
        }
        screen.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        screen.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        awaitText("Pick up groceries")
        screen.mainClock.advanceTimeBy(400)
        shot("list")
        screen.onNodeWithText("Review class notes").performTouchInput { swipeRight() }
        awaitText("Snooze")
        shot("swipe")
        screen.onNodeWithText("Upcoming").performClick()
        screen.onNodeWithText("Go for a walk").assertDoesNotExist()
        screen.onNodeWithText("All").performClick()
        screen.onNodeWithContentDescription("Settings").performClick()
        awaitText("AMOLED dark")
        screen.onNodeWithText("AMOLED dark").performClick()
        screen.waitUntil(8000) { store.state.value?.prefs?.theme == Theme.Dark }
        screen.onNodeWithContentDescription("Close").performClick()
        screen.mainClock.advanceTimeBy(500)
        shot("dark")
    }

    @Test fun customCategoryEditDeleteAndUndo() {
        awaitText("New task")
        screen.onNodeWithContentDescription("Manage categories").performClick()
        awaitText("Add category")
        screen.onNodeWithText("Add category").performClick()
        screen.onNodeWithText("Category name").performTextInput("Reading")
        screen.onNodeWithText("Save category").performClick()
        screen.waitUntil(8000) { store.state.value!!.categories.any { it.name == "Reading" } }
        screen.onNodeWithContentDescription("Close").performClick()
        screen.onNodeWithText("Reading").performScrollTo().performClick()
        screen.onNodeWithText("New task").performClick()
        screen.onNodeWithText("Task title").performTextInput("Read chapter 1")
        screen.onNodeWithText("Note and snooze options").performScrollTo().performClick()
        screen.onNodeWithText("Note (optional)").performTextInput("Pages 1–15")
        screen.onNodeWithText("Add task").performScrollTo().performClick()
        awaitText("Pages 1–15")
        assertEquals("Reading", store.state.value!!.categories.single { it.id == store.state.value!!.tasks.single().category }.name)
        screen.onNodeWithText("Read chapter 1").performClick()
        awaitText("Edit task")
        screen.onNodeWithText("Task title").performTextReplacement("Read chapter 2")
        screen.onNodeWithText("Save changes").performScrollTo().performClick()
        awaitText("Read chapter 2")
        screen.onNodeWithText("Read chapter 2").performClick()
        screen.onNodeWithText("Delete task").performScrollTo().performClick()
        awaitText("Undo")
        assertTrue(store.state.value!!.tasks.isEmpty())
        screen.onNodeWithText("Undo").assertIsDisplayed().performClick()
        screen.waitUntil(8000) { store.state.value!!.tasks.isNotEmpty() }
        assertEquals("Read chapter 2", store.state.value!!.tasks.single().title)
        awaitText("Read chapter 2")
        assertEquals("Pages 1–15", store.state.value!!.tasks.single().note)
    }
}
