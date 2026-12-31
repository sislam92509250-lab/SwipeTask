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

    private fun shot(name: String, sheet: Boolean = false) {
        val path = System.getProperty("shots") ?: return
        screen.waitForIdle()
        screen.runOnUiThread {
            val root = if (sheet) android.view.inspector.WindowInspector.getGlobalWindowViews().last()
                else screen.activity.window.decorView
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
            Task(3,4,"Go for a walk", loop = WeeklyLoop(listOf(Slot(6, 10, 0), Slot(6, 18, 0),
                Slot(7, 9, 0), Slot(7, 14, 0), Slot(7, 20, 0)))),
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
        screen.onNodeWithText("Organize photos").assertDoesNotExist()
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

    private fun pickTime(node: SemanticsNodeInteraction, hour: Int, minute: Int = 0) {
        node.performScrollTo().performClick()
        screen.runOnIdle {
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.TimePickerDialog
            dialog.updateTime(hour, minute)
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        }
        screen.waitForIdle()
    }

    @Test fun customLoopEditorAndSwipeActions() {
        awaitText("New task")
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        screen.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        screen.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        screen.onNodeWithText("New task").performClick()
        screen.onNodeWithText("Task title").performTextInput("Study session")
        screen.onAllNodesWithText("University").onLast().performScrollTo().performClick()
        screen.onNodeWithText("Custom Loop").performScrollTo().performClick()
        screen.onNodeWithText("Add task").assertIsNotEnabled()
        screen.onNodeWithText("Sat").performScrollTo().performClick()
        screen.onNodeWithText("Sun").performScrollTo().performClick()
        screen.onNodeWithText("Add task").assertIsNotEnabled()
        pickTime(screen.onNodeWithText("Add time to all selected days"), 10)
        screen.onNodeWithContentDescription("Remove Sun 10:00 AM").performScrollTo().performClick()
        screen.onNodeWithText("Add task").assertIsNotEnabled()
        pickTime(screen.onNodeWithContentDescription("Add time for Sat"), 18)
        pickTime(screen.onNodeWithContentDescription("Add time for Sat"), 18)
        pickTime(screen.onNodeWithContentDescription("Add time for Sun"), 9)
        pickTime(screen.onNodeWithContentDescription("Add time for Sun"), 14)
        pickTime(screen.onNodeWithContentDescription("Add time for Sun"), 20)
        screen.onNodeWithText("Add task").performScrollTo().assertIsEnabled()
        shot("editor", sheet = true)
        screen.onNodeWithText("Add task").performClick()
        awaitText("Study session")
        fun current() = store.state.value!!.tasks.single()
        assertEquals(listOf(Slot(6,10,0), Slot(6,18,0), Slot(7,9,0), Slot(7,14,0), Slot(7,20,0)),
            current().loop!!.slots)
        val first = current().due!!
        screen.onNodeWithText("Loop · Next", substring = true).assertIsDisplayed()
        screen.onNodeWithText("Study session").performTouchInput { swipeRight() }
        screen.onNodeWithText("Done").performClick()
        screen.waitUntil(8000) { current().loop!!.lastDone == first }
        val second = current().due!!
        assertTrue(second > first)
        screen.onNodeWithText("Study session").performTouchInput { swipeRight() }
        screen.onNodeWithText("Snooze").performClick()
        screen.onNodeWithText("+10m").performClick()
        screen.waitUntil(8000) { current().loop!!.pending.any { it.snoozed && it.original == second } }
        assertEquals(5, current().loop!!.slots.size)
        screen.onNodeWithText("Study session").performClick()
        screen.onNodeWithText("Custom Loop").assertIsSelected()
        screen.onNodeWithContentDescription("Remove Sun 2:00 PM").performScrollTo().performClick()
        screen.onNodeWithText("Save changes").performScrollTo().performClick()
        screen.waitUntil(8000) { current().loop!!.slots.size == 4 }
        assertFalse(current().loop!!.slots.contains(Slot(7,14,0)))
    }

    private fun rendered(label: String): androidx.compose.ui.text.TextLayoutInput {
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        screen.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
        ) { it(results) }
        return results.first().layoutInput
    }

    @Test fun typeControlsPersistAcrossActivityRecreation() {
        awaitText("New task")
        val before = rendered("New task")
        val baseScale = before.density.fontScale
        assertEquals(Thickness.SemiBold.weight, before.style.fontWeight)
        screen.onNodeWithContentDescription("Settings").performClick()
        awaitText("SemiBold")
        shot("settings", sheet = true)
        screen.onNodeWithText("Large").performClick()
        screen.onNodeWithText("Bold").performScrollTo().performClick()
        screen.onNodeWithText("Large").assertIsSelected()
        screen.onNodeWithText("Bold").assertIsSelected()
        val saved = TextSettings(app)
        assertEquals(TextSize.Large, saved.size)
        assertEquals(Thickness.Bold, saved.thickness)
        screen.onNodeWithContentDescription("Close").performClick()
        screen.activityRule.scenario.recreate()
        awaitText("New task")
        val after = rendered("New task")
        assertEquals(Thickness.Bold.weight, after.style.fontWeight)
        assertTrue("Expected a scale above $baseScale, got ${after.density.fontScale}", after.density.fontScale > baseScale)
        screen.onNodeWithText("New task").performClick()
        screen.onNodeWithText("Task title").performTextInput("Read")
        assertEquals(Thickness.Bold.weight, rendered("Read").style.fontWeight)
        assertTrue(rendered("Read").density.fontScale > baseScale)
        screen.onNodeWithText("Note and snooze options").performScrollTo().performClick()
        screen.onNodeWithText("Note (optional)").performTextInput("Chapter one")
        screen.onNodeWithText("Add task").performScrollTo().performClick()
        awaitText("Chapter one")
        assertEquals(Thickness.Bold.weight, rendered("Read").style.fontWeight)
        assertEquals(Thickness.Bold.weight, rendered("Chapter one").style.fontWeight)
        screen.onNodeWithContentDescription("Settings").performClick()
        screen.onNodeWithText("Compact").performClick()
        screen.onNodeWithText("Normal").performClick()
        screen.onNodeWithContentDescription("Close").performClick()
        assertTrue(rendered("Read").density.fontScale < baseScale)
        assertEquals(Thickness.Normal.weight, rendered("Chapter one").style.fontWeight)
    }

    @Test fun settingsRenameAndDeleteBuiltInCategory() {
        awaitText("New task")
        screen.onNodeWithContentDescription("Settings").performClick()
        screen.onNodeWithText("Manage categories").performScrollTo().performClick()
        screen.onAllNodesWithText("Home").onLast().performClick()
        screen.onNodeWithText("Category name").performTextReplacement("House")
        screen.onNodeWithText("Save category").performClick()
        awaitText("House")
        screen.onAllNodesWithText("House").onLast().performClick()
        screen.onNodeWithText("Delete category").performClick()
        screen.onNodeWithText("Delete").performClick()
        screen.waitUntil(8000) { store.state.value!!.categories.none { it.id == 2L } }
        screen.onNodeWithContentDescription("Close").performClick()
        screen.onNodeWithText("House").assertDoesNotExist()
    }

    @Test fun completedSelectionCancellationAndClearAll() {
        awaitText("New task")
        val tasks = listOf(
            Task(1, 3, "Read chapter four", status = DONE),
            Task(2, 2, "Water plants", status = DONE),
            Task(3, 4, "Return library books", status = DONE),
            Task(4, 1, "Finish assignment"),
            Task(5, 3, "Weekly review", loop = WeeklyLoop(listOf(Slot(6, 10, 0))))
        )
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            store.restore(Snapshot(defaults, tasks, Prefs()))
        }
        screen.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        screen.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        screen.onNodeWithText("Completed").performScrollTo().performClick()
        awaitText("Clear All Completed")
        screen.onNodeWithText("Clear All Completed").performClick()
        screen.onNodeWithText("Cancel").performClick()
        assertEquals(5, store.state.value!!.tasks.size)
        screen.onNodeWithText("Select").performClick()
        screen.onNodeWithText("Delete (0)").assertIsNotEnabled()
        screen.onNodeWithText("Select All").performClick()
        screen.onNodeWithText("Delete (3)").assertIsEnabled()
        screen.onNodeWithText("Deselect All").performClick()
        screen.onNodeWithText("Water plants").performClick()
        screen.onNodeWithContentDescription("Select Read chapter four").performClick()
        screen.onNodeWithContentDescription("Select Water plants").assertIsSelected()
        screen.onNodeWithContentDescription("Select Return library books").assertIsNotSelected()
        shot("completed")
        screen.onNodeWithText("Delete (2)").performClick()
        screen.onNodeWithText("Delete").performClick()
        screen.waitUntil(8000) { store.state.value!!.tasks.size == 3 }
        assertEquals(setOf(3L,4L,5L), store.state.value!!.tasks.map { it.id }.toSet())
        screen.onNodeWithText("Clear All Completed").performClick()
        screen.onNodeWithText("Delete").performClick()
        awaitText("Nothing completed yet")
        screen.onNodeWithText("All").performClick()
        awaitText("Weekly review")
        assertEquals(setOf(4L,5L), store.state.value!!.tasks.map { it.id }.toSet())
    }
}
