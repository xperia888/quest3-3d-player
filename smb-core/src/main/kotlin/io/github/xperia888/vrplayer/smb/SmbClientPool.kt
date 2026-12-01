package io.github.xperia888.vrplayer.smb

import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.io.Closeable
import java.util.concurrent.TimeUnit

/**
 * Keeps one authenticated SMB session + share per NAS and reconnects transparently when the NAS
 * drops the connection (sleep, Wi-Fi blip, idle timeout).
 */
class SmbClientPool(
    config: SmbConfig = defaultConfig(),
) : Closeable {

  private val client = SMBClient(config)
  private val shares = HashMap<String, Entry>()

  private class Entry(val connection: Connection, val session: Session, val share: DiskShare)

  /** Returns a connected [DiskShare] for [server], reconnecting if needed. Thread-safe. */
  @Synchronized
  fun share(server: NasServer): DiskShare {
    val key = keyOf(server)
    shares[key]?.let { entry ->
      if (entry.share.isConnected && entry.connection.isConnected) return entry.share
      closeQuietly(entry)
      shares.remove(key)
    }
    val connection = client.connect(server.host, server.port)
    try {
      val session = connection.authenticate(authOf(server))
      val share =
          session.connectShare(server.share) as? DiskShare
              ?: throw IllegalArgumentException("\\\\${server.host}\\${server.share} is not a disk share")
      shares[key] = Entry(connection, session, share)
      return share
    } catch (t: Throwable) {
      runCatching { connection.close(true) }
      throw t
    }
  }

  /**
   * Lists the disk shares [server] offers to its user (host, port and login are used; the share is
   * ignored). Hidden admin shares like `C$` and `IPC$` are left out. Blocks.
   */
  fun listShares(server: NasServer): List<String> {
    val connection = client.connect(server.host, server.port)
    try {
      val session = connection.authenticate(authOf(server))
      val transport = SMBTransportFactories.SRVSVC.getTransport(session)
      return ServerService(transport)
          .shares1
          .filter { it.type and 0xff == STYPE_DISKTREE && !it.netName.endsWith("$") }
          .map { it.netName }
          .sortedWith(NaturalOrder)
    } finally {
      runCatching { connection.close(true) }
    }
  }

  /** Drops the cached session for [server], e.g. after its credentials were edited. */
  @Synchronized
  fun invalidate(server: NasServer) {
    shares.remove(keyOf(server))?.let(::closeQuietly)
  }

  /**
   * Runs [block] against the share, retrying once on a fresh connection if the cached one turned
   * out to be dead.
   */
  fun <T> withShare(server: NasServer, block: (DiskShare) -> T): T =
      try {
        block(share(server))
      } catch (e: Exception) {
        if (!isConnectionProblem(e)) throw e
        invalidate(server)
        block(share(server))
      }

  @Synchronized
  override fun close() {
    shares.values.forEach(::closeQuietly)
    shares.clear()
    client.close()
  }

  private fun authOf(server: NasServer): AuthenticationContext =
      if (server.isGuest) AuthenticationContext.guest()
      else AuthenticationContext(server.username, server.password.toCharArray(), server.domain.ifBlank { null })

  private fun keyOf(s: NasServer) = "${s.username}@${s.host}:${s.port}/${s.share}".lowercase()

  private fun closeQuietly(entry: Entry) {
    runCatching { entry.share.close() }
    runCatching { entry.session.close() }
    runCatching { entry.connection.close(true) }
  }

  companion object {
    /** MS-SRVS share type for an ordinary disk share. */
    private const val STYPE_DISKTREE = 0

    fun defaultConfig(): SmbConfig =
        SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withMultiProtocolNegotiate(true)
            .withTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(45, TimeUnit.SECONDS)
            // Large reads matter for 8K/100+ Mbps files; the server may negotiate it down.
            .withReadBufferSize(4 * 1024 * 1024)
            .build()

    internal fun isConnectionProblem(e: Throwable): Boolean {
      var cur: Throwable? = e
      while (cur != null) {
        val name = cur.javaClass.name
        if (cur is java.io.IOException ||
            name.endsWith("TransportException") ||
            name.endsWith("SMBRuntimeException")) {
          return true
        }
        cur = cur.cause
      }
      return false
    }
  }
}
