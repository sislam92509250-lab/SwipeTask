package dev.swipetask

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

const val INBOX = 1L
const val PENDING = "pending"
const val SNOOZED = "snoozed"
const val DONE = "done"

@Entity(tableName = "categories", indices = [Index("name", unique = true)])
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    @ColumnInfo(name = "color_hex") val color: String
)

// Zero is a UI-only key. SQLite uses NULL for an unassigned task.
val uncategorized = Category(0, "Uncategorized", "#9095A1")

val defaults = listOf(
    Category(INBOX, "Inbox", "#9095A1"),
    Category(2, "Home", "#EE895D"),
    Category(3, "University", "#8273E8"),
    Category(4, "Personal", "#21AE8C")
)

@Entity(
    tableName = "tasks",
    foreignKeys = [ForeignKey(
        entity = Category::class, parentColumns = ["id"], childColumns = ["category_id"],
        onDelete = ForeignKey.SET_NULL
    )],
    indices = [Index("category_id"), Index("due_at")]
)
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "category_id") val category: Long? = INBOX,
    val title: String,
    val note: String = "",
    @ColumnInfo(name = "due_at") val due: Long? = null,
    @ColumnInfo(name = "snooze_min") val snooze: Int? = null,
    val status: String = PENDING,
    @ColumnInfo(name = "created_at") val created: Long = System.currentTimeMillis(),
    val alerted: Boolean = false,
    @ColumnInfo(name = "loop_json") val loop: WeeklyLoop? = null
) {
    fun snoozed(until: Long) = copy(status = SNOOZED, due = until, alerted = false)
    fun completed() = copy(status = DONE, alerted = false)
    fun reopened(now: Long) = copy(status = PENDING, alerted = due != null && due <= now)
}

@Entity(tableName = "settings")
data class Setting(@PrimaryKey val key: String, val value: String)

enum class Theme { System, Light, Dark }

data class Prefs(val minutes: Int = 10, val theme: Theme = Theme.System) {
    fun rows() = listOf(
        Setting("default_snooze_min", minutes.toString()),
        Setting("theme_mode", theme.name)
    )
}

data class Snapshot(
    val categories: List<Category>,
    val tasks: List<Task>,
    val prefs: Prefs
) {
    val choices: List<Category> = if (categories.none { it.id == INBOX } || tasks.any { it.category == null })
        listOf(uncategorized) + categories else categories
}

@Dao
interface Queries {
    @Query("SELECT * FROM categories ORDER BY id") fun categories(): List<Category>
    @Query("SELECT * FROM tasks ORDER BY created_at DESC, id DESC") fun tasks(): List<Task>
    @Query("SELECT * FROM tasks WHERE status != 'done' AND (due_at IS NOT NULL OR loop_json IS NOT NULL)")
    fun timedTasks(): List<Task>
    @Query("SELECT EXISTS(SELECT 1 FROM settings WHERE `key` = 'categories_seeded')") fun seeded(): Boolean
    @Query("SELECT * FROM settings") fun settings(): List<Setting>
    @Query("SELECT * FROM tasks WHERE id = :id") fun task(id: Long): Task?
    @Insert fun addCategory(category: Category): Long
    @Update fun editCategory(category: Category)
    @Insert fun insert(task: Task): Long
    @Update fun update(task: Task)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun save(prefs: List<Setting>)
    @Query("DELETE FROM tasks WHERE id = :id") fun delete(id: Long)
    @Query("UPDATE tasks SET category_id = 1 WHERE category_id = :id") fun moveToInbox(id: Long)
    @Query("DELETE FROM categories WHERE id = :id") fun removeCategory(id: Long)
    @Query("DELETE FROM tasks WHERE status = 'done' AND id IN (:ids)")
    fun deleteCompleted(ids: List<Long>): Int
    @Query("DELETE FROM tasks") fun clearTasks()
    @Query("DELETE FROM categories") fun clearCategories()
}

fun Queries.preferences(): Prefs {
    val map = settings().associate { it.key to it.value }
    return Prefs(map["default_snooze_min"]?.toInt() ?: 10, Theme.valueOf(map["theme_mode"] ?: "System"))
}

fun Queries.snapshot() = Snapshot(categories(), tasks(), preferences())

@Database(entities = [Task::class, Category::class, Setting::class], version = 2)
@TypeConverters(LoopJson::class)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun queries(): Queries
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Room runs the copy and schema validation in the upgrade transaction.
        db.execSQL("""CREATE TABLE tasks_v2 (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            category_id INTEGER, title TEXT NOT NULL, note TEXT NOT NULL,
            due_at INTEGER, snooze_min INTEGER, status TEXT NOT NULL,
            created_at INTEGER NOT NULL, alerted INTEGER NOT NULL, loop_json TEXT,
            FOREIGN KEY(category_id) REFERENCES categories(id) ON UPDATE NO ACTION ON DELETE SET NULL
        )""")
        db.execSQL("""INSERT INTO tasks_v2
            SELECT id, category_id, title, note, due_at, snooze_min, status, created_at, alerted, NULL
            FROM tasks""")
        db.execSQL("DROP TABLE tasks")
        db.execSQL("ALTER TABLE tasks_v2 RENAME TO tasks")
        db.execSQL("CREATE INDEX index_tasks_category_id ON tasks(category_id)")
        db.execSQL("CREATE INDEX index_tasks_due_at ON tasks(due_at)")
        db.execSQL("INSERT OR REPLACE INTO settings VALUES ('categories_seeded', '1')")
    }
}
