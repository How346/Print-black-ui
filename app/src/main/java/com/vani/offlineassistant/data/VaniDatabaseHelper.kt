package com.vani.offlineassistant.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

class VaniDatabaseHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TBL_REMINDERS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                trigger_at INTEGER NOT NULL,
                is_done INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TBL_MEMORIES (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT NOT NULL,
                keywords TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TBL_GROUPS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                alias TEXT NOT NULL DEFAULT '',
                channel TEXT NOT NULL,
                members_json TEXT NOT NULL DEFAULT '[]',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Safe additive migrations go here
    }

    // --- Reminders ---

    fun insertReminder(title: String, triggerAtMillis: Long): ReminderItem {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("title", title)
            put("trigger_at", triggerAtMillis)
            put("is_done", 0)
            put("created_at", now)
        }
        val id = writableDatabase.insert(TBL_REMINDERS, null, cv)
        return ReminderItem(id = id, title = title, triggerAtMillis = triggerAtMillis, isDone = false, createdAt = now)
    }

    fun getAllReminders(): List<ReminderItem> {
        val out = mutableListOf<ReminderItem>()
        readableDatabase.query(
            TBL_REMINDERS,
            null,
            null,
            null,
            null,
            null,
            "is_done ASC, trigger_at ASC"
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ReminderItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        triggerAtMillis = c.getLong(c.getColumnIndexOrThrow("trigger_at")),
                        isDone = c.getInt(c.getColumnIndexOrThrow("is_done")) == 1,
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    fun getPendingFutureReminders(nowMillis: Long = System.currentTimeMillis()): List<ReminderItem> {
        return getAllReminders().filter { !it.isDone && it.triggerAtMillis > nowMillis }
    }

    fun markReminderDone(id: Long, done: Boolean = true) {
        val cv = ContentValues().apply { put("is_done", if (done) 1 else 0) }
        writableDatabase.update(TBL_REMINDERS, cv, "id = ?", arrayOf(id.toString()))
    }

    fun deleteReminder(id: Long) {
        writableDatabase.delete(TBL_REMINDERS, "id = ?", arrayOf(id.toString()))
    }

    // --- Memories ---

    fun insertMemory(content: String, keywords: String): MemoryNote {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("content", content)
            put("keywords", keywords)
            put("created_at", now)
        }
        val id = writableDatabase.insert(TBL_MEMORIES, null, cv)
        return MemoryNote(id = id, content = content, keywords = keywords, createdAt = now)
    }

    fun getAllMemories(): List<MemoryNote> {
        val out = mutableListOf<MemoryNote>()
        readableDatabase.query(
            TBL_MEMORIES,
            null,
            null,
            null,
            null,
            null,
            "created_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    MemoryNote(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        content = c.getString(c.getColumnIndexOrThrow("content")),
                        keywords = c.getString(c.getColumnIndexOrThrow("keywords")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    fun deleteMemory(id: Long) {
        writableDatabase.delete(TBL_MEMORIES, "id = ?", arrayOf(id.toString()))
    }

    // --- Groups (WhatsApp & Offline SMS) ---

    fun insertGroup(
        name: String,
        alias: String,
        channel: GroupChannel,
        members: List<GroupMember>
    ): SavedGroup {
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        members.forEach { m ->
            arr.put(JSONObject().apply {
                put("name", m.name)
                put("phone", m.phone)
            })
        }
        val cv = ContentValues().apply {
            put("name", name)
            put("alias", alias)
            put("channel", channel.name)
            put("members_json", arr.toString())
            put("created_at", now)
        }
        val id = writableDatabase.insert(TBL_GROUPS, null, cv)
        return SavedGroup(id, name, alias, channel, members, now)
    }

    fun getAllGroups(): List<SavedGroup> {
        val out = mutableListOf<SavedGroup>()
        readableDatabase.query(
            TBL_GROUPS,
            null,
            null,
            null,
            null,
            null,
            "created_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val membersRaw = c.getString(c.getColumnIndexOrThrow("members_json"))
                val members = mutableListOf<GroupMember>()
                try {
                    val arr = JSONArray(membersRaw)
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        members.add(GroupMember(obj.optString("name"), obj.optString("phone")))
                    }
                } catch (_: Exception) {
                }
                val ch = try {
                    GroupChannel.valueOf(c.getString(c.getColumnIndexOrThrow("channel")))
                } catch (_: Exception) {
                    GroupChannel.WHATSAPP
                }
                out.add(
                    SavedGroup(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        alias = c.getString(c.getColumnIndexOrThrow("alias")),
                        channel = ch,
                        members = members,
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    fun deleteGroup(id: Long) {
        writableDatabase.delete(TBL_GROUPS, "id = ?", arrayOf(id.toString()))
    }

    companion object {
        private const val DB_NAME = "vani_offline.db"
        private const val DB_VERSION = 1
        private const val TBL_REMINDERS = "reminders"
        private const val TBL_MEMORIES = "memories"
        private const val TBL_GROUPS = "groups"
    }
}
