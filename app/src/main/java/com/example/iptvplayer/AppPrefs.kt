package com.example.iptvplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedPlaylist(
    val id: String,
    val title: String,
    val url: String
)

class AppPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("iptv_player_prefs", Context.MODE_PRIVATE)

    fun getPlaylists(): List<SavedPlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS, null)
        if (raw.isNullOrBlank()) {
            return listOf(
                SavedPlaylist(
                    id = "default_rus",
                    title = "Русский плейлист",
                    url = DEFAULT_PLAYLIST_URL
                )
            )
        }
        return runCatching {
            val arr = JSONArray(raw)
            val result = ArrayList<SavedPlaylist>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").trim()
                if (url.isEmpty()) continue
                val id = obj.optString("id").ifBlank { "pl_$i" }
                val title = obj.optString("title").ifBlank { guessTitleFromUrl(url, i + 1) }
                result.add(SavedPlaylist(id = id, title = title, url = url))
            }
            if (result.isEmpty()) {
                listOf(SavedPlaylist("default_rus", "Русский плейлист", DEFAULT_PLAYLIST_URL))
            } else {
                result
            }
        }.getOrElse {
            listOf(SavedPlaylist("default_rus", "Русский плейлист", DEFAULT_PLAYLIST_URL))
        }
    }

    fun savePlaylists(list: List<SavedPlaylist>) {
        val arr = JSONArray()
        for (item in list) {
            val cleanUrl = item.url.trim()
            if (cleanUrl.isEmpty()) continue
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title.trim().ifBlank { "Плейлист" })
                    put("url", cleanUrl)
                }
            )
        }
        prefs.edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
    }

    fun addOrSelectPlaylist(url: String, customTitle: String = ""): List<SavedPlaylist> {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return getPlaylists()

        val current = getPlaylists().toMutableList()
        val existingIndex = current.indexOfFirst { it.url.equals(cleanUrl, ignoreCase = true) }
        val targetId = if (existingIndex >= 0) {
            val existing = current[existingIndex]
            val updatedTitle = customTitle.trim().ifBlank { existing.title }
            current[existingIndex] = existing.copy(title = updatedTitle)
            existing.id
        } else {
            val newId = "pl_${System.currentTimeMillis()}"
            val title = customTitle.trim().ifBlank { guessTitleFromUrl(cleanUrl, current.size + 1) }
            current.add(SavedPlaylist(id = newId, title = title, url = cleanUrl))
            newId
        }
        savePlaylists(current)
        setActivePlaylistId(targetId)
        setActivePlaylistUrl(cleanUrl)
        return current
    }

    fun removePlaylist(id: String): List<SavedPlaylist> {
        val current = getPlaylists().filterNot { it.id == id }
        val finalList = if (current.isEmpty()) {
            listOf(SavedPlaylist("default_rus", "Русский плейлист", DEFAULT_PLAYLIST_URL))
        } else {
            current
        }
        savePlaylists(finalList)
        if (getActivePlaylistId() == id) {
            val first = finalList.first()
            setActivePlaylistId(first.id)
            setActivePlaylistUrl(first.url)
        }
        return finalList
    }

    fun getActivePlaylistId(): String {
        val list = getPlaylists()
        val savedId = prefs.getString(KEY_ACTIVE_PLAYLIST_ID, null)
        return list.firstOrNull { it.id == savedId }?.id ?: list.first().id
    }

    fun setActivePlaylistId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_PLAYLIST_ID, id).apply()
    }

    fun getActivePlaylistUrl(): String {
        val saved = prefs.getString(KEY_ACTIVE_PLAYLIST_URL, null)?.trim()
        if (!saved.isNullOrEmpty()) return saved
        return getPlaylists().firstOrNull { it.id == getActivePlaylistId() }?.url ?: DEFAULT_PLAYLIST_URL
    }

    fun setActivePlaylistUrl(url: String) {
        prefs.edit().putString(KEY_ACTIVE_PLAYLIST_URL, url.trim()).apply()
    }

    fun getLastChannelUrl(): String {
        return prefs.getString(KEY_LAST_CHANNEL_URL, "").orEmpty()
    }

    fun setLastChannelUrl(url: String) {
        prefs.edit().putString(KEY_LAST_CHANNEL_URL, url.trim()).apply()
    }

    fun getCustomEpgUrl(): String {
        return prefs.getString(KEY_CUSTOM_EPG_URL, "").orEmpty()
    }

    fun setCustomEpgUrl(url: String) {
        prefs.edit().putString(KEY_CUSTOM_EPG_URL, url.trim()).apply()
    }

    fun getAutoEpgUrls(): List<String> {
        val raw = prefs.getString(KEY_AUTO_EPG_URLS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val result = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val u = arr.optString(i).trim()
                if (u.isNotEmpty() && !result.contains(u)) {
                    result.add(u)
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    fun mergeAutoEpgUrls(newUrls: List<String>): List<String> {
        if (newUrls.isEmpty()) return getAutoEpgUrls()
        val merged = LinkedHashSet<String>(getAutoEpgUrls())
        for (u in newUrls) {
            val clean = u.trim()
            if (clean.isNotEmpty()) merged.add(clean)
        }
        val list = merged.toList()
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(KEY_AUTO_EPG_URLS, arr.toString()).apply()
        return list
    }

    fun getEffectiveEpgUrls(): List<String> {
        val custom = getCustomEpgUrl().trim()
        if (custom.isNotEmpty()) {
            return listOf(custom)
        }
        return getAutoEpgUrls()
    }

    private fun guessTitleFromUrl(url: String, index: Int): String {
        val clean = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val last = clean.substringAfterLast('/', "").substringBeforeLast('.', "")
        return if (last.isNotBlank() && last.length <= 28) last else "Плейлист $index"
    }

    companion object {
        const val DEFAULT_PLAYLIST_URL = "https://iptv-org.github.io/iptv/languages/rus.m3u"

        private const val KEY_PLAYLISTS = "saved_playlists_json"
        private const val KEY_ACTIVE_PLAYLIST_ID = "active_playlist_id"
        private const val KEY_ACTIVE_PLAYLIST_URL = "active_playlist_url"
        private const val KEY_LAST_CHANNEL_URL = "last_channel_url"
        private const val KEY_CUSTOM_EPG_URL = "custom_epg_url"
        private const val KEY_AUTO_EPG_URLS = "auto_epg_urls_json"
    }
}
