package io.github.xperia888.vrplayer.smb

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * A file or folder on an SMB share, convertible to and from `smb://host[:port]/share/path` URIs.
 *
 * [path] is relative to the share root, uses backslashes (what smbj expects) and has no leading or
 * trailing separator. The empty string is the share root.
 */
data class SmbLocation(
    val host: String,
    val share: String,
    val path: String = "",
    val port: Int = NasServer.DEFAULT_PORT,
) {
  val name: String
    get() = path.substringAfterLast('\\').ifEmpty { share }

  val isRoot: Boolean
    get() = path.isEmpty()

  fun parent(): SmbLocation? =
      if (isRoot) null else copy(path = path.substringBeforeLast('\\', missingDelimiterValue = ""))

  fun child(name: String): SmbLocation =
      copy(path = if (isRoot) normalizePath(name) else "$path\\${normalizePath(name)}")

  /** Path segments below the share root. */
  fun segments(): List<String> = if (isRoot) emptyList() else path.split('\\')

  fun toUri(): String {
    val portPart = if (port == NasServer.DEFAULT_PORT) "" else ":$port"
    val encoded = (listOf(share) + segments()).joinToString("/") { encodeSegment(it) }
    return "$SCHEME://$host$portPart/$encoded"
  }

  override fun toString(): String = toUri()

  companion object {
    const val SCHEME = "smb"

    fun normalizePath(raw: String): String =
        raw.replace('/', '\\').split('\\').filter { it.isNotEmpty() && it != "." }.joinToString("\\")

    fun parse(uri: String): SmbLocation {
      val parsed = URI(uri)
      require(parsed.scheme.equals(SCHEME, ignoreCase = true)) { "Not an smb:// URI: $uri" }
      val host = requireNotNull(parsed.host) { "Missing host in $uri" }
      val segments =
          (parsed.rawPath ?: "").split('/').filter { it.isNotEmpty() }.map { decodeSegment(it) }
      require(segments.isNotEmpty()) { "Missing share in $uri" }
      return SmbLocation(
          host = host,
          port = if (parsed.port == -1) NasServer.DEFAULT_PORT else parsed.port,
          share = segments.first(),
          path = segments.drop(1).joinToString("\\"),
      )
    }

    private fun encodeSegment(s: String): String =
        URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20")

    private fun decodeSegment(s: String): String =
        URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8)
  }
}
