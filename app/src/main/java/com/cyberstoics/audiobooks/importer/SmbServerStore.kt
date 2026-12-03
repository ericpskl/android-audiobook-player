package com.cyberstoics.audiobooks.importer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A saved SMB share. The password is never held here in plain text. */
data class SmbServer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val share: String,
    val domain: String = "",
    val username: String = "",
    /** Base64 AES-GCM ciphertext from [KeystoreCipher], or empty for guest access. */
    val encryptedPassword: String = "",
    /** Require SMB 3 encryption on the wire. Turn off only for older SMB 2 servers. */
    val requireEncryption: Boolean = true,
    /** Folder inside the share to open first. */
    val basePath: String = "",
) {
    val isGuest get() = username.isBlank()
}

class SmbServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("smb_servers", Context.MODE_PRIVATE)
    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<SmbServer>> = _servers.asStateFlow()

    fun get(id: String): SmbServer? = _servers.value.firstOrNull { it.id == id }

    /** Saves a server. Pass a non-null [password] to replace the stored one. */
    fun save(server: SmbServer, password: String?) {
        val withSecret = when {
            password == null -> server
            password.isEmpty() -> server.copy(encryptedPassword = "")
            else -> server.copy(encryptedPassword = KeystoreCipher.encrypt(password))
        }
        val list = _servers.value.filterNot { it.id == server.id } + withSecret
        persist(list)
    }

    fun delete(id: String) = persist(_servers.value.filterNot { it.id == id })

    fun password(server: SmbServer): String =
        if (server.encryptedPassword.isEmpty()) "" else KeystoreCipher.decrypt(server.encryptedPassword)

    private fun persist(list: List<SmbServer>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("host", s.host).put("share", s.share)
                    .put("domain", s.domain).put("username", s.username)
                    .put("password", s.encryptedPassword).put("encrypt", s.requireEncryption)
                    .put("basePath", s.basePath)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
        _servers.value = list
    }

    private fun load(): List<SmbServer> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SmbServer(
                    id = o.getString("id"),
                    name = o.optString("name"),
                    host = o.getString("host"),
                    share = o.getString("share"),
                    domain = o.optString("domain"),
                    username = o.optString("username"),
                    encryptedPassword = o.optString("password"),
                    requireEncryption = o.optBoolean("encrypt", true),
                    basePath = o.optString("basePath"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val KEY = "servers"
    }
}
