package io.github.xperia888.vrplayer.smb

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A machine on the LAN that accepts SMB connections. */
data class DiscoveredHost(
    val address: String,
    val name: String? = null,
    val port: Int = NasServer.DEFAULT_PORT,
) {
  val label: String
    get() = name?.takeIf { it.isNotBlank() && it != address }?.let { "$it ($address)" } ?: address
}

/**
 * Finds SMB servers by trying to open TCP port 445 on every address of the local subnet. Works for
 * any NAS or PC with file sharing on, even ones that don't announce themselves over mDNS. A /24
 * sweep takes a second or two.
 */
object NetworkScanner {
  /**
   * Scans the subnet around [localAddress] (a dotted IPv4 address) with [prefixLength]. Subnets
   * larger than /24 are narrowed to the /24 that contains the device, to keep the scan quick.
   */
  fun scan(
      localAddress: String,
      prefixLength: Int,
      port: Int = NasServer.DEFAULT_PORT,
      timeoutMs: Int = 400,
      parallelism: Int = 64,
  ): List<DiscoveredHost> {
    val candidates = subnetHosts(localAddress, prefixLength).filter { it != localAddress }
    return probe(candidates, port, timeoutMs, parallelism)
  }

  /** Tries [port] on each address in parallel and returns the ones that accept, with names. */
  fun probe(
      addresses: List<String>,
      port: Int = NasServer.DEFAULT_PORT,
      timeoutMs: Int = 400,
      parallelism: Int = 64,
  ): List<DiscoveredHost> {
    if (addresses.isEmpty()) return emptyList()
    val pool = Executors.newFixedThreadPool(parallelism.coerceIn(1, addresses.size)) { r ->
      Thread(r, "smb-scan").apply { isDaemon = true }
    }
    try {
      val open =
          pool
              .invokeAll(addresses.map { a -> Callable { a.takeIf { isOpen(it, port, timeoutMs) } } })
              .mapNotNull { runCatching { it.get() }.getOrNull() }
      // Reverse DNS can be slow; look the names up in parallel with a cap.
      val names =
          pool.invokeAll(
              open.map { a -> Callable { reverseName(a) } },
              2,
              TimeUnit.SECONDS,
          )
      return open
          .mapIndexed { i, a ->
            val name = names[i].takeIf { it.isDone && !it.isCancelled }?.let { runCatching { it.get() }.getOrNull() }
            DiscoveredHost(a, name, port)
          }
          .sortedBy { ipSortKey(it.address) }
    } finally {
      pool.shutdownNow()
    }
  }

  fun subnetHosts(localAddress: String, prefixLength: Int): List<String> {
    val ip = ipToInt(localAddress)
    val prefix = prefixLength.coerceIn(24, 30)
    val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
    val network = ip and mask
    val size = 1 shl (32 - prefix)
    // Skip the network and broadcast addresses.
    return (1 until size - 1).map { intToIp(network + it) }
  }

  private fun isOpen(address: String, port: Int, timeoutMs: Int): Boolean =
      try {
        Socket().use { it.connect(InetSocketAddress(address, port), timeoutMs) }
        true
      } catch (_: Exception) {
        false
      }

  private fun reverseName(address: String): String? {
    val name = InetAddress.getByName(address).canonicalHostName
    return name.takeIf { it != address }?.removeSuffix(".")?.removeSuffix(".local")?.removeSuffix(".lan")
  }

  internal fun ipToInt(address: String): Int {
    val bytes = (InetAddress.getByName(address) as? Inet4Address)?.address
        ?: throw IllegalArgumentException("Not an IPv4 address: $address")
    return bytes.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
  }

  internal fun intToIp(v: Int): String =
      "${(v ushr 24) and 0xff}.${(v ushr 16) and 0xff}.${(v ushr 8) and 0xff}.${v and 0xff}"

  private fun ipSortKey(address: String): Long =
      runCatching { ipToInt(address).toLong() and 0xffffffffL }.getOrDefault(Long.MAX_VALUE)
}
