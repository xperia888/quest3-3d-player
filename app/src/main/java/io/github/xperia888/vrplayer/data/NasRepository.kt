package io.github.xperia888.vrplayer.data

import android.content.Context
import io.github.xperia888.vrplayer.smb.NasServer
import io.github.xperia888.vrplayer.smb.SmbLocation
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Saved NAS shares, kept in SharedPreferences with passwords encrypted by [SecretBox]. */
class NasRepository(context: Context) {
  private val prefs = context.getSharedPreferences("nas_servers", Context.MODE_PRIVATE)

  @Volatile private var cache: List<NasServer> = load()

  val servers: List<NasServer>
    get() = cache

  fun save(server: NasServer): NasServer {
    val withId = if (server.id.isBlank()) server.copy(id = UUID.randomUUID().toString()) else server
    val list = cache.filterNot { it.id == withId.id } + withId
    persist(list)
    return withId
  }

  fun delete(id: String) = persist(cache.filterNot { it.id == id })

  /** Finds the saved server whose host/port/share matches an smb:// location. */
  fun serverFor(location: SmbLocation): NasServer? =
      cache.firstOrNull {
        it.host.equals(location.host, ignoreCase = true) &&
            it.port == location.port &&
            it.share.equals(location.share, ignoreCase = true)
      }

  private fun persist(list: List<NasServer>) {
    val json = JSONArray()
    list.forEach { s ->
      json.put(
          JSONObject()
              .put("id", s.id)
              .put("name", s.name)
              .put("host", s.host)
              .put("port", s.port)
              .put("share", s.share)
              .put("username", s.username)
              .put("password", SecretBox.encrypt(s.password))
              .put("domain", s.domain)
      )
    }
    prefs.edit().putString(KEY, json.toString()).apply()
    cache = list
  }

  private fun load(): List<NasServer> {
    val raw = prefs.getString(KEY, null) ?: return emptyList()
    val json = JSONArray(raw)
    return (0 until json.length()).map { i ->
      val o = json.getJSONObject(i)
      NasServer(
          id = o.getString("id"),
          name = o.optString("name"),
          host = o.getString("host"),
          port = o.optInt("port", NasServer.DEFAULT_PORT),
          share = o.getString("share"),
          username = o.optString("username"),
          password = SecretBox.decrypt(o.optString("password")),
          domain = o.optString("domain"),
      )
    }
  }

  private companion object {
    const val KEY = "servers"
  }
}
