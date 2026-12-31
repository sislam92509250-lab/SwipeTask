package dev.swipetask

import android.app.Application
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

class SwipeApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store by lazy {
        val db = Room.databaseBuilder(this, LocalDatabase::class.java, "swipetask.db").build()
        Store(db, Reminders(this))
    }
}

data class Message(val text: String, val undo: Task? = null)

class Store(private val db: LocalDatabase, val reminders: Reminders) {
    val state = MutableStateFlow<Snapshot?>(null)
    val messages = Channel<Message>(Channel.BUFFERED)
    private val q = db.queries()

    // UI and notification actions share this writer. Call it only on an IO thread.
    @Synchronized
    private fun change(
        clear: Long? = null,
        reset: Boolean = false,
        block: Queries.() -> Unit = {}
    ) {
        db.runInTransaction {
            if (q.categories().isEmpty()) defaults.forEach { q.addCategory(it) }
            q.block()
        }
        if (reset) reminders.clearAll() else clear?.let(reminders::clear)
        reminders.reconcile(q)
        state.value = q.snapshot()
    }

    fun refresh() = change()

    fun saveTask(draft: Task) = change(clear = draft.id) {
        require(draft.title.isNotBlank())
        if (draft.id == 0L) {
            insert(draft)
        } else {
            val current = task(draft.id) ?: return@change
            val changed = current.due != draft.due
            update(draft.copy(
                status = if (changed && current.status != DONE) PENDING else current.status,
                alerted = current.alerted && !changed
            ))
        }
    }

    fun complete(id: Long) = change(clear = id) {
        task(id)?.let { update(it.completed()) }
    }

    fun reopen(id: Long) = change {
        task(id)?.let { update(it.reopened(System.currentTimeMillis())) }
    }

    fun snooze(id: Long, until: Long) = change(clear = id) {
        task(id)?.takeIf { it.status != DONE }?.let { update(it.snoozed(until)) }
    }

    fun deleteTask(id: Long) {
        var removed: Task? = null
        change(clear = id) {
            removed = task(id)
            delete(id)
        }
        removed?.let { messages.trySend(Message("Task deleted", it)) }
    }

    fun undo(t: Task) = change {
        val category = categories().firstOrNull { it.id == t.category }?.id ?: INBOX
        if (task(t.id) == null) insert(t.copy(category = category))
    }

    fun saveCategory(c: Category) = change {
        require(c.name.isNotBlank())
        if (c.id == 0L) addCategory(c) else editCategory(c)
    }

    fun deleteCategory(id: Long) = change {
        require(id > 4)
        moveToInbox(id)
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

    fun receive(action: String?, args: List<String>) {
        if (action != COMPLETE && action != SNOOZE) {
            refresh()
            return
        }
        val id = args.getOrNull(0)?.toLongOrNull() ?: return
        change {
            val t = task(id) ?: return@change
            if (t.status == DONE || t.due == null || args.getOrNull(1) != t.due.toString() ||
                args.getOrNull(2) != t.created.toString() || !t.alerted) return@change
            val minutes = t.snooze ?: preferences().minutes
            update(if (action == COMPLETE) t.completed()
                else t.snoozed(System.currentTimeMillis() + minutes * 60_000L))
            reminders.clear(id)
        }
    }
}
