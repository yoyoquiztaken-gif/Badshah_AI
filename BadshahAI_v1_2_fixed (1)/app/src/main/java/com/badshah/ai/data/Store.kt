package com.badshah.ai.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Item(val id: Long, val kind: String, val title: String, val body: String, val ts: Long)

/** One local table: kind = chat | notif | call | note | memory. Nothing leaves the device. */
class Store private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "badshah.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE items(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT, title TEXT, body TEXT, ts INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun add(kind: String, title: String, body: String): Long {
        val cv = ContentValues().apply {
            put("kind", kind); put("title", title); put("body", body); put("ts", System.currentTimeMillis())
        }
        return writableDatabase.insert("items", null, cv)
    }

    fun list(kind: String, limit: Int = 100, q: String? = null): List<Item> {
        val out = ArrayList<Item>()
        val hasQ = !q.isNullOrBlank()
        val sel = if (hasQ) "kind=? AND (title LIKE ? OR body LIKE ?)" else "kind=?"
        val args = if (hasQ) arrayOf(kind, "%$q%", "%$q%") else arrayOf(kind)
        readableDatabase.query("items", null, sel, args, null, null, "id DESC", limit.toString()).use { c ->
            while (c.moveToNext()) {
                out.add(Item(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4)))
            }
        }
        return out
    }

    fun delete(id: Long) { writableDatabase.delete("items", "id=?", arrayOf(id.toString())) }
    fun clear(kind: String) { writableDatabase.delete("items", "kind=?", arrayOf(kind)) }

    companion object {
        @Volatile private var inst: Store? = null
        fun get(c: Context): Store = inst ?: synchronized(this) {
            inst ?: Store(c.applicationContext).also { inst = it }
        }
    }
}
