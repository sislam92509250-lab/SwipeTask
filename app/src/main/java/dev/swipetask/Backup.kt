package dev.swipetask

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

// Validate the entire document before starting the replacement transaction.
object Backup {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_ID = 9_007_199_254_740_991L
    private const val LAST_DATE = 253402300799999L

    fun encode(data: Snapshot): ByteArray {
        val root = JSONObject().put("format", "SwipeTask").put("version", 2)
        val groups = JSONArray()
        for (c in data.categories) {
            groups.put(JSONObject().put("id", c.id).put("name", c.name).put("color_hex", c.color))
        }
        val tasks = JSONArray()
        for (t in data.tasks) {
            tasks.put(JSONObject().put("id", t.id).put("category_id", t.category ?: JSONObject.NULL)
                .put("title", t.title).put("note", t.note)
                .put("due_at", t.due ?: JSONObject.NULL).put("snooze_min", t.snooze ?: JSONObject.NULL)
                .put("status", t.status).put("created_at", t.created).put("alerted", t.alerted)
                .put("loop", t.loop?.let { LoopJson.json(it) } ?: JSONObject.NULL))
        }
        root.put("categories", groups).put("tasks", tasks)
            .put("settings", JSONObject().put("theme_mode", data.prefs.theme.name)
                .put("default_snooze_min", data.prefs.minutes))
        return root.toString(2).toByteArray().also { require(it.size <= MAX_BYTES) }
    }

    private fun JSONObject.number(key: String, range: LongRange): Long {
        val n = get(key)
        require(n is Int || n is Long)
        return (n as Number).toLong().also { require(it in range) }
    }

    private fun JSONObject.nullable(key: String, range: LongRange) =
        if (get(key) === JSONObject.NULL) null else number(key, range)

    fun decode(source: InputStream): Snapshot {
        val buffer = java.io.ByteArrayOutputStream()
        val bytes = ByteArray(8192)
        while (true) {
            val count = source.read(bytes)
            if (count < 0) break
            require(buffer.size() + count <= MAX_BYTES)
            buffer.write(bytes, 0, count)
        }
        val root = JSONObject(buffer.toString("UTF-8"))
        val version = root.get("version") as Int
        require(root.get("format") == "SwipeTask" && version in 1..2)
        val settings = root.getJSONObject("settings")
        val prefs = Prefs(
            settings.number("default_snooze_min", 1L..1440L).toInt(),
            Theme.valueOf(settings.get("theme_mode") as String)
        )
        val groups = root.getJSONArray("categories")
        val categories = List(groups.length()) { i ->
            val c = groups.getJSONObject(i)
            val name = c.get("name") as String
            val color = c.get("color_hex") as String
            require(name.isNotBlank() && name == name.trim() && name.length <= 32)
            require(color.matches(Regex("#[a-fA-F0-9]{6}")))
            Category(c.number("id", 1L..MAX_ID), name, color)
        }
        val ids = categories.map { it.id }.toSet()
        require(ids.size == categories.size && (version == 2 || defaults.all { it.id in ids }))
        require(categories.map { it.name.lowercase() }.toSet().size == categories.size)
        val rows = root.getJSONArray("tasks")
        val tasks = List(rows.length()) { i ->
            val t = rows.getJSONObject(i)
            val category = if (version == 1) t.number("category_id", 1L..MAX_ID)
                           else t.nullable("category_id", 1L..MAX_ID)
            val title = t.get("title") as String
            val note = t.get("note") as String
            val status = t.get("status") as String
            val due = t.nullable("due_at", 0L..LAST_DATE)
            val alerted = t.get("alerted") as Boolean
            require((category == null || category in ids) && title.isNotBlank() && title.length <= 160 && note.length <= 2000)
            require(status in setOf(PENDING, SNOOZED, DONE))
            require(due != null || (!alerted && status != SNOOZED))
            val loop = if (version == 1 || t.get("loop") === JSONObject.NULL) null
                       else LoopJson.parse(t.getJSONObject("loop"))
            if (loop != null) {
                require(status == PENDING && !alerted && due != null)
                require(loop.pending.none { it.original == due })
                val zone = runCatching { java.time.ZoneId.of(loop.zone) }.getOrNull()
                if (zone != null) require(loop.next(due - 1, zone) == due)
            }
            Task(t.number("id", 1L..MAX_ID), category, title, note, due,
                t.nullable("snooze_min", 1L..525600L)?.toInt(), status,
                t.number("created_at", 0L..LAST_DATE), alerted, loop)
        }
        require(tasks.map { it.id }.toSet().size == tasks.size)
        return Snapshot(categories.sortedBy { it.id }, tasks, prefs)
    }
}
