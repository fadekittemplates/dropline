package com.haider.dropline.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Everything lives in the app's private storage on the phone:
 * accounts.json, jobs.json, settings prefs and the media folder.
 */
object Store {
    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    private val _jobs = MutableStateFlow<List<PostJob>>(emptyList())
    val accounts: StateFlow<List<Account>> = _accounts
    val jobs: StateFlow<List<PostJob>> = _jobs

    @Synchronized
    fun init(context: Context) {
        if (::dir.isInitialized) return
        dir = context.applicationContext.filesDir
        prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _accounts.value = readList("accounts.json") { Account.fromJson(it) }
        _jobs.value = readList("jobs.json") { PostJob.fromJson(it) }
    }

    val mediaDir: File get() = File(dir, "media").apply { mkdirs() }

    fun account(id: String): Account? = _accounts.value.firstOrNull { it.id == id }
    fun job(id: String): PostJob? = _jobs.value.firstOrNull { it.id == id }

    @Synchronized
    fun saveAccount(a: Account) {
        _accounts.value = _accounts.value.filter { it.id != a.id } + a
        writeList("accounts.json", _accounts.value.map { it.toJson() })
    }

    @Synchronized
    fun deleteAccount(id: String) {
        _accounts.value = _accounts.value.filter { it.id != id }
        writeList("accounts.json", _accounts.value.map { it.toJson() })
    }

    @Synchronized
    fun upsertJob(j: PostJob) {
        val list = _jobs.value.toMutableList()
        val i = list.indexOfFirst { it.id == j.id }
        if (i >= 0) list[i] = j else list.add(j)
        _jobs.value = list
        writeList("jobs.json", list.map { it.toJson() })
    }

    @Synchronized
    fun deleteJob(id: String) {
        _jobs.value = _jobs.value.filter { it.id != id }
        writeList("jobs.json", _jobs.value.map { it.toJson() })
    }

    var geminiKey: String
        get() = prefs.getString("gemini_key", "") ?: ""
        set(v) = prefs.edit().putString("gemini_key", v.trim()).apply()

    var geminiModel: String
        get() = prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL) ?: DEFAULT_GEMINI_MODEL
        set(v) = prefs.edit().putString("gemini_model", v.trim().ifBlank { DEFAULT_GEMINI_MODEL }).apply()

    var pollinationsKey: String
        get() = prefs.getString("pollinations_key", "") ?: ""
        set(v) = prefs.edit().putString("pollinations_key", v.trim()).apply()

    const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"

    private fun <T> readList(name: String, parse: (JSONObject) -> T): List<T> {
        val f = File(dir, name)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i -> runCatching { parse(arr.getJSONObject(i)) }.getOrNull() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeList(name: String, items: List<JSONObject>) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(JSONArray(items).toString(2))
        tmp.renameTo(File(dir, name))
    }
}
