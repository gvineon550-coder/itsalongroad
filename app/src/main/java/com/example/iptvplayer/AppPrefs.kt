package com.example.iptvplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedPlaylist(
    val id: String,
    val title: String,
    val url: String,
    val epgEnabled: Boolean = true
)

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("iptv_tv_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_PLAYLISTS_JSON = "saved_playlists_json"
        private const val KEY_ACTIVE_PLAYLIST_ID = "active_playlist_id"
        private const val KEY_ACTIVE_PLAYLIST_URL = "active_playlist_url"
        private const val KEY_LAST_CHANNEL_URL = "last_channel_url"
        private const val KEY_CUSTOM_EPG_URL = "custom_epg_url"
        private const val KEY_AUTO_EPG_URLS = "auto_epg_urls"
    }

    fun getPlaylists(): List<SavedPlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val result = ArrayList<SavedPlaylist>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                val url = obj.optString("url").trim()
                if (url.isNotEmpty()) {
                    val title = obj.optString("title").trim().ifBlank { deriveTitle(url) }
                    val epgEnabled = obj.optBoolean("epgEnabled", true)
                    result.add(
                        SavedPlaylist(
                            id = id,
                            title = title,
                            url = url,
                            epgEnabled = epgEnabled
                        )
                    )
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    fun savePlaylists(items: List<SavedPlaylist>) {
        val arr = JSONArray()
        for (item in items) {
            val cleanUrl = item.url.trim()
            if (cleanUrl.isEmpty()) continue
            val obj = JSONObject()
                .put("id", item.id.ifBlank { UUID.randomUUID().toString() })
                .put("title", item.title.trim().ifBlank { deriveTitle(cleanUrl) })
                .put("url", cleanUrl)
                .put("epgEnabled", item.epgEnabled)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_PLAYLISTS_JSON, arr.toString()).apply()
    }

    fun addOrSelectPlaylist(
        url: String,
        title: String = "",
        epgEnabled: Boolean = true
    ): List<SavedPlaylist> {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return getPlaylists()
        val current = getPlaylists().toMutableList()
        val existingIndex = current.indexOfFirst { it.url.equals(cleanUrl, ignoreCase = true) }
        val chosen: SavedPlaylist = if (existingIndex >= 0) {
            val existing = current[existingIndex]
            val updated = existing.copy(
                title = if (title.isNotBlank()) title.trim() else existing.title,
                epgEnabled = epgEnabled
            )
            current[existingIndex] = updated
            updated
        } else {
            val created = SavedPlaylist(
                id = UUID.randomUUID().toString(),
                title = title.trim().ifBlank { deriveTitle(cleanUrl) },
                url = cleanUrl,
                epgEnabled = epgEnabled
            )
            current.add(0, created)
            created
        }
        savePlaylists(current)
        setActivePlaylistId(chosen.id)
        setActivePlaylistUrl(chosen.url)
        return current
    }

    fun setPlaylistEpgEnabled(id: String, enabled: Boolean): List<SavedPlaylist> {
        val current = getPlaylists().toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx >= 0) {
            current[idx] = current[idx].copy(epgEnabled = enabled)
            savePlaylists(current)
        }
        return current
    }

    fun isActivePlaylistEpgEnabled(): Boolean {
        val activeId = getActivePlaylistId()
        val activeUrl = getActivePlaylistUrl().trim()
        val list = getPlaylists()
        val match = list.firstOrNull { it.id == activeId }
            ?: list.firstOrNull { it.url.equals(activeUrl, ignoreCase = true) }
        return match?.epgEnabled ?: true
    }

    fun removePlaylist(id: String): List<SavedPlaylist> {
        val current = getPlaylists()
        val updated = current.filterNot { it.id == id }
        savePlaylists(updated)
        if (getActivePlaylistId() == id) {
            val next = updated.firstOrNull()
            if (next != null) {
                setActivePlaylistId(next.id)
                setActivePlaylistUrl(next.url)
            } else {
                prefs.edit().remove(KEY_ACTIVE_PLAYLIST_ID).apply()
            }
        }
        return updated
    }

    fun getActivePlaylistId(): String? = prefs.getString(KEY_ACTIVE_PLAYLIST_ID, null)

    fun setActivePlaylistId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_PLAYLIST_ID, id).apply()
    }

    fun getActivePlaylistUrl(): String = prefs.getString(KEY_ACTIVE_PLAYLIST_URL, "").orEmpty()

    fun setActivePlaylistUrl(url: String) {
        prefs.edit().putString(KEY_ACTIVE_PLAYLIST_URL, url.trim()).apply()
    }

    fun getLastChannelUrl(): String = prefs.getString(KEY_LAST_CHANNEL_URL, "").orEmpty()

    fun setLastChannelUrl(url: String) {
        prefs.edit().putString(KEY_LAST_CHANNEL_URL, url.trim()).apply()
    }

    fun getCustomEpgUrl(): String = prefs.getString(KEY_CUSTOM_EPG_URL, "").orEmpty()

    fun setCustomEpgUrl(url: String) {
        prefs.edit().putString(KEY_CUSTOM_EPG_URL, url.trim()).apply()
    }

    fun getAutoEpgUrls(): List<String> {
        val raw = prefs.getString(KEY_AUTO_EPG_URLS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val unique = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val u = arr.optString(i).trim()
                if (u.isNotEmpty() && unique.none { it.equals(u, ignoreCase = true) }) {
                    unique.add(u)
                }
            }
            unique.toList()
        }.getOrDefault(emptyList())
    }

    fun mergeAutoEpgUrls(discovered: List<String>): List<String> {
        val merged = LinkedHashSet<String>()
        for (existing in getAutoEpgUrls()) {
            if (merged.none { it.equals(existing, ignoreCase = true) }) {
                merged.add(existing)
            }
        }
        for (raw in discovered) {
            val clean = raw.trim()
            if (clean.isNotEmpty() && merged.none { it.equals(clean, ignoreCase = true) }) {
                merged.add(clean)
            }
        }
        val result = merged.toList()
        val arr = JSONArray()
        for (item in result) {
            arr.put(item)
        }
        prefs.edit().putString(KEY_AUTO_EPG_URLS, arr.toString()).apply()
        return result
    }

    fun getEffectiveEpgUrls(allowAutoForPlaylist: Boolean = isActivePlaylistEpgEnabled()): List<String> {
        val custom = getCustomEpgUrl().trim()
        if (custom.isNotEmpty()) return listOf(custom)
        if (!allowAutoForPlaylist) return emptyList()
        return getAutoEpgUrls()
    }

    private fun deriveTitle(url: String): String {
        val noQuery = url.substringBefore('?').trimEnd('/')
        val lastSegment = noQuery.substringAfterLast('/', "")
        return if (lastSegment.isNotBlank() && !lastSegment.equals("get.php", ignoreCase = true)) {
            lastSegment
        } else {
            noQuery.substringAfter("://", noQuery).substringBefore('/')
        }.ifBlank { "Плейлист" }
    }
}
