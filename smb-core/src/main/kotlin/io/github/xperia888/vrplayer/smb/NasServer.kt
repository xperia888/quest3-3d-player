package io.github.xperia888.vrplayer.smb

/**
 * A saved NAS share. smbj cannot enumerate shares without DCE/RPC, so the share name is entered by
 * the user (e.g. "video" for \\nas\video).
 */
data class NasServer(
    val id: String,
    val name: String,
    val host: String,
    val share: String,
    val port: Int = DEFAULT_PORT,
    val username: String = "",
    val password: String = "",
    val domain: String = "",
) {
  val isGuest: Boolean
    get() = username.isBlank()

  /** Root location of this server's share. */
  fun root(): SmbLocation = SmbLocation(host = host, port = port, share = share, path = "")

  fun location(path: String): SmbLocation = root().copy(path = SmbLocation.normalizePath(path))

  companion object {
    const val DEFAULT_PORT = 445
  }
}
