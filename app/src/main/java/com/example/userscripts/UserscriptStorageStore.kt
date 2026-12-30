package com.example.userscripts

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Atomic JSON file persistence for installed userscripts and isolated per-script GM storage.
 * Keeps data local in app-private storage without requiring Room schema migrations.
 */
class UserscriptStorageStore(private val baseDir: File) {

    private val scriptsFile = File(baseDir, "scripts.json")
    private val storageDir = File(baseDir, "storage")
    private val lock = Any()
    private val gmStorageCache = ConcurrentHashMap<String, MutableMap<String, String>>()

    init {
        baseDir.mkdirs()
        storageDir.mkdirs()
    }

    fun loadScripts(): List<UserscriptRecord> = synchronized(lock) {
        if (!scriptsFile.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(scriptsFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    decodeRecord(array.getJSONObject(i))?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveScripts(scripts: List<UserscriptRecord>) = synchronized(lock) {
        baseDir.mkdirs()
        val array = JSONArray()
        scripts.forEach { array.put(encodeRecord(it)) }
        writeAtomic(scriptsFile, array.toString(2))
    }

    fun getValue(scriptId: String, key: String, defaultJson: String): String {
        val map = loadScriptStorageMap(scriptId)
        return map[key] ?: defaultJson
    }

    fun setValue(scriptId: String, key: String, valueJson: String) {
        val map = loadScriptStorageMap(scriptId)
        map[key] = valueJson
        persistScriptStorageMap(scriptId, map)
    }

    fun deleteValue(scriptId: String, key: String) {
        val map = loadScriptStorageMap(scriptId)
        if (map.remove(key) != null) {
            persistScriptStorageMap(scriptId, map)
        }
    }

    fun listValues(scriptId: String): List<String> =
        loadScriptStorageMap(scriptId).keys.toList().sorted()

    fun getAllValues(scriptId: String): Map<String, String> =
        loadScriptStorageMap(scriptId).toMap()

    fun clearScriptStorage(scriptId: String) = synchronized(lock) {
        gmStorageCache.remove(scriptId)
        storageFileFor(scriptId).delete()
    }

    fun exportScript(record: UserscriptRecord): String = record.code

    private fun storageFileFor(scriptId: String): File {
        val safeName = scriptId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(storageDir, "$safeName.json")
    }

    private fun loadScriptStorageMap(scriptId: String): MutableMap<String, String> {
        gmStorageCache[scriptId]?.let { return it }
        return synchronized(lock) {
            gmStorageCache[scriptId]?.let { return@synchronized it }
            val loaded = ConcurrentHashMap<String, String>()
            val file = storageFileFor(scriptId)
            if (file.exists()) {
                runCatching {
                    val obj = JSONObject(file.readText(Charsets.UTF_8))
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        loaded[k] = obj.optString(k, "null")
                    }
                }
            }
            gmStorageCache[scriptId] = loaded
            loaded
        }
    }

    private fun persistScriptStorageMap(scriptId: String, map: Map<String, String>) = synchronized(lock) {
        storageDir.mkdirs()
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        writeAtomic(storageFileFor(scriptId), obj.toString())
    }

    private fun writeAtomic(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun encodeRecord(r: UserscriptRecord): JSONObject {
        val m = r.metadata
        return JSONObject().apply {
            put("id", r.id)
            put("code", r.code)
            put("enabled", r.enabled)
            put("sourceType", r.sourceType.id)
            put("sourceUrl", r.sourceUrl ?: "")
            put("installedAtMs", r.installedAtMs)
            put("updatedAtMs", r.updatedAtMs)
            put("lastUpdateCheckMs", r.lastUpdateCheckMs)
            put("availableVersion", r.availableVersion ?: "")
            put("lastError", r.lastError ?: "")
            put("executionCount", r.executionCount)
            put("grantedPermissions", JSONArray(r.grantedPermissions.map { it.id }))
            put("disabledHosts", JSONArray(r.disabledHosts.toList()))
            put("metadata", JSONObject().apply {
                put("name", m.name)
                put("namespace", m.namespace)
                put("version", m.version)
                put("description", m.description)
                put("author", m.author)
                put("matches", JSONArray(m.matches))
                put("includes", JSONArray(m.includes))
                put("excludes", JSONArray(m.excludes))
                put("runAt", m.runAt.id)
                put("grants", JSONArray(m.grants))
                put("requires", JSONArray(m.requires))
                put("resources", JSONObject(m.resources as Map<*, *>))
                put("updateUrl", m.updateUrl ?: "")
                put("downloadUrl", m.downloadUrl ?: "")
                put("noFrames", m.noFrames)
            })
        }
    }

    private fun decodeRecord(obj: JSONObject): UserscriptRecord? = runCatching {
        val mObj = obj.optJSONObject("metadata") ?: JSONObject()
        val resourcesObj = mObj.optJSONObject("resources") ?: JSONObject()
        val resources = linkedMapOf<String, String>()
        resourcesObj.keys().forEach { k -> resources[k] = resourcesObj.optString(k) }
        val meta = UserscriptMetadata(
            name = mObj.optString("name", "Untitled Script"),
            namespace = mObj.optString("namespace", "growzer.local"),
            version = mObj.optString("version", "1.0.0"),
            description = mObj.optString("description", ""),
            author = mObj.optString("author", ""),
            matches = jsonArrayToList(mObj.optJSONArray("matches")),
            includes = jsonArrayToList(mObj.optJSONArray("includes")),
            excludes = jsonArrayToList(mObj.optJSONArray("excludes")),
            runAt = UserscriptRunAt.fromId(mObj.optString("runAt")),
            grants = jsonArrayToList(mObj.optJSONArray("grants")),
            requires = jsonArrayToList(mObj.optJSONArray("requires")),
            resources = resources,
            updateUrl = mObj.optString("updateUrl").takeIf { it.isNotBlank() },
            downloadUrl = mObj.optString("downloadUrl").takeIf { it.isNotBlank() },
            noFrames = mObj.optBoolean("noFrames", false)
        )
        UserscriptRecord(
            id = obj.getString("id"),
            metadata = meta,
            code = obj.getString("code"),
            enabled = obj.optBoolean("enabled", true),
            sourceType = UserscriptSourceType.fromId(obj.optString("sourceType")),
            sourceUrl = obj.optString("sourceUrl").takeIf { it.isNotBlank() },
            grantedPermissions = jsonArrayToList(obj.optJSONArray("grantedPermissions"))
                .mapNotNull { UserscriptPermission.fromId(it) }.toSet(),
            disabledHosts = jsonArrayToList(obj.optJSONArray("disabledHosts")).toSet(),
            installedAtMs = obj.optLong("installedAtMs", System.currentTimeMillis()),
            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
            lastUpdateCheckMs = obj.optLong("lastUpdateCheckMs", 0L),
            availableVersion = obj.optString("availableVersion").takeIf { it.isNotBlank() },
            lastError = obj.optString("lastError").takeIf { it.isNotBlank() },
            executionCount = obj.optInt("executionCount", 0)
        )
    }.getOrNull()

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotEmpty()) add(s)
            }
        }
    }
}
