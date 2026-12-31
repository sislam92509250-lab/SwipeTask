package dev.swipetask

import android.app.Application
import android.content.Intent
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

class SwipeApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store by lazy {
        val db = Room.databaseBuilder(this, LocalDatabase::class.java, "swipetask.db")
            .addMigrations(MIGRATION_1_2).build()
        Store(db, Reminders(this))
    }
}

data class Message(val text: String, val undo: Task? = null)

class Store(
    private val db: LocalDatabase, val reminders: Reminders,
    private val clock: () -> Long = System::currentTimeMillis
) {
    val state = MutableStateFlow<Snapshot?>(null)
    val messages = Channel<Message>(Channel.BUFFERED)
    private val q = db.queries()

    // Serialize the UI, notification actions and OS broadcasts on an IO thread.
    @Synchronized
    private fun change(reset: Boolean = false, resetClock: Boolean = false,
                       block: Queries.(Long) -> Unit = {}) {
        val now = clock()
        val oldTasks = if (reset) q.timedTasks() else emptyList()
        db.runInTransaction {
            if (!q.seeded()) {
                if (q.categories().isEmpty()) defaults.forEach { q.addCategory(it) }
                q.save(listOf(Setting("categories_seeded", "1")))
            }
            q.block(now)
        }
        if (reset) {
            oldTasks.forEach(reminders::clearTask)
            reminders.clearAll()
        }
        reminders.reconcile(q, now, resetClock)
        state.value = q.snapshot()
    }

    fun refresh() = change()

    fun saveTask(draft: Task) = change { now ->
        require(draft.title.isNotBlank())
        val old = if (draft.id == 0L) null else task(draft.id) ?: return@change
        val loop = draft.loop
        val saved = when {
            loop != null && old?.loop?.slots?.toSet() == loop.slots.toSet() ->
                draft.copy(due = old.due, loop = old.loop, status = PENDING, alerted = false)
            loop != null -> {
                val fresh = WeeklyLoop(loop.slots.sortedBy { it.code })
                draft.copy(loop = fresh, due = fresh.next(now), status = PENDING, alerted = false)
            }
            old?.loop != null -> draft.copy(status = PENDING, alerted = false)
            old != null -> {
                val changed = old.due != draft.due
                draft.copy(status = if (changed && old.status != DONE) PENDING else old.status,
                    alerted = old.alerted && !changed)
            }
            else -> draft
        }
        if (old == null) insert(saved) else {
            update(saved)
            if (old.due != saved.due || old.loop != saved.loop) reminders.clearTask(old)
        }
    }

    private fun Queries.act(task: Task, now: Long, until: Long?, target: Occurrence?) {
        if (task.status == DONE) return
        if (task.loop == null) {
            if (target != null) return
            update(if (until == null) task.completed() else task.snoozed(until))
            if (until == null) reminders.clearTask(task) else reminders.clear(task.id)
        } else {
            val event = target ?: task.focus(now) ?: return
            val updated = task.actOnLoop(event, now, until)
            if (updated != task) {
                update(updated)
                reminders.clear(task.id, event)
            }
        }
    }

    fun complete(id: Long, target: Occurrence? = null) = change { now ->
        task(id)?.let { act(it, now, null, target) }
    }

    fun reopen(id: Long) = change { now ->
        task(id)?.takeIf { it.status == DONE }?.let { update(it.reopened(now)) }
    }

    fun snooze(id: Long, until: Long, target: Occurrence? = null) = change { now ->
        task(id)?.let { act(it, now, until, target) }
    }

    fun deleteTask(id: Long) {
        var removed: Task? = null
        change {
            removed = task(id)
            delete(id)
            removed?.let(reminders::clearTask)
        }
        removed?.let { messages.trySend(Message("Task deleted", it)) }
    }

    fun removeCompleted(ids: Set<Long>) {
        if (ids.isEmpty()) return
        var count = 0
        change {
            // Limit SQL parameters and recheck the status in the same transaction.
            for (batch in ids.chunked(500)) count += deleteCompleted(batch)
        }
        messages.trySend(Message(if (count == 1) "1 completed task deleted" else "$count completed tasks deleted"))
    }

    fun undo(t: Task) = change {
        val ids = categories().map { it.id }
        val category = if (t.category == null || t.category in ids) t.category else INBOX.takeIf { it in ids }
        if (task(t.id) == null) insert(t.copy(category = category))
    }

    fun saveCategory(c: Category) = change {
        require(c.name.isNotBlank())
        if (c.id == 0L) addCategory(c) else editCategory(c)
    }

    fun deleteCategory(id: Long) = change {
        if (id != INBOX && categories().any { it.id == INBOX }) moveToInbox(id)
        // If Inbox is absent or being removed the foreign key assigns NULL.
        removeCategory(id)
    }

    fun preferences(prefs: Prefs) = change { save(prefs.rows()) }

    fun restore(data: Snapshot) = change(reset = true) {
        clearTasks()
        clearCategories()
        data.categories.forEach { addCategory(it) }
        data.tasks.forEach { insert(it) }
        save(data.prefs.rows())
    }

    @Synchronized
    fun receive(action: String?, args: List<String>) {
        if (action != COMPLETE && action != SNOOZE) {
            if (action != "dev.swipetask.DUE") reminders.invalidate()
            change(resetClock = action == Intent.ACTION_TIME_CHANGED)
            return
        }
        val id = args.getOrNull(0)?.toLongOrNull() ?: return
        val at = args.getOrNull(1)?.toLongOrNull() ?: return
        change { now ->
            val t = task(id) ?: return@change
            if (t.status == DONE || args.getOrNull(2) != t.created.toString()) return@change
            val event = if (t.loop == null) {
                if (args.size != 3 || !t.alerted || t.due != at) return@change
                null
            } else {
                val original = args.getOrNull(3)?.toLongOrNull() ?: return@change
                t.loop.pending.singleOrNull { it.alerted && it.original == original && it.at == at }
                    ?: return@change
            }
            val minutes = t.snooze ?: preferences().minutes
            act(t, now, if (action == COMPLETE) null else now + minutes * 60_000L, event)
        }
    }
}
