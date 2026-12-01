package io.github.xperia888.vrplayer.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import io.github.xperia888.vrplayer.smb.DiscoveredHost
import io.github.xperia888.vrplayer.smb.NetworkScanner
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Finds NAS boxes and PCs sharing files on the local network, two ways at once:
 * - mDNS/Bonjour (`_smb._tcp`), which Synology, QNAP, TrueNAS, Unraid, macOS and most Samba
 *   setups announce, and which gives a friendly name;
 * - a port-445 sweep of the headset's /24 subnet, which also finds Windows PCs and quiet NASes.
 */
class NasDiscovery(context: Context) {
  private val appContext = context.applicationContext
  private val nsd = appContext.getSystemService(NsdManager::class.java)
  private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)

  suspend fun scan(): List<DiscoveredHost> = coroutineScope {
    val announced = async { browseMdns(MDNS_WINDOW_MS) }
    val swept =
        async(Dispatchers.IO) {
          val (ip, prefix) = localIpv4() ?: return@async emptyList()
          NetworkScanner.scan(ip, prefix)
        }
    val names = announced.await()
    val hosts = swept.await().associateBy { it.address }.toMutableMap()
    // Prefer the announced name; add announced hosts the sweep missed (e.g. slow to answer).
    names.forEach { (address, name) ->
      hosts[address] = hosts[address]?.copy(name = name) ?: DiscoveredHost(address, name)
    }
    hosts.values.sortedWith(compareBy({ it.name == null }, { it.name?.lowercase() }, { it.address }))
  }

  /** The headset's IPv4 address and prefix length on the active (Wi-Fi) network. */
  private fun localIpv4(): Pair<String, Int>? {
    val props = connectivity.getLinkProperties(connectivity.activeNetwork) ?: return null
    val link = props.linkAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
    return link?.let { it.address.hostAddress!! to it.prefixLength }
  }

  /** Browses `_smb._tcp` for [windowMs] and returns address -> service name. */
  private suspend fun browseMdns(windowMs: Long): Map<String, String> {
    val found = ConcurrentHashMap<String, String>()
    val executor = Executors.newSingleThreadExecutor()
    val callbacks = mutableListOf<NsdManager.ServiceInfoCallback>()

    val listener =
        object : NsdManager.DiscoveryListener {
          override fun onDiscoveryStarted(serviceType: String) = Unit

          override fun onDiscoveryStopped(serviceType: String) = Unit

          override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            Log.w(TAG, "mDNS discovery failed to start: $errorCode")
          }

          override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

          override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit

          override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            val name = serviceInfo.serviceName
            val callback =
                object : NsdManager.ServiceInfoCallback {
                  override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit

                  override fun onServiceUpdated(info: NsdServiceInfo) {
                    info.hostAddresses.filterIsInstance<Inet4Address>().forEach { addr ->
                      addr.hostAddress?.let { found[it] = name }
                    }
                  }

                  override fun onServiceLost() = Unit

                  override fun onServiceInfoCallbackUnregistered() = Unit
                }
            synchronized(callbacks) { callbacks += callback }
            runCatching { nsd.registerServiceInfoCallback(serviceInfo, executor, callback) }
                .onFailure { Log.w(TAG, "Could not resolve $name", it) }
          }
        }

    return try {
      withContext(Dispatchers.Main) {
        nsd.discoverServices(SMB_SERVICE, NsdManager.PROTOCOL_DNS_SD, listener)
      }
      delay(windowMs)
      HashMap(found)
    } catch (e: Exception) {
      Log.w(TAG, "mDNS browse failed", e)
      HashMap(found)
    } finally {
      runCatching { nsd.stopServiceDiscovery(listener) }
      synchronized(callbacks) { callbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } } }
      executor.shutdown()
    }
  }

  private companion object {
    const val TAG = "NasDiscovery"
    const val SMB_SERVICE = "_smb._tcp"
    const val MDNS_WINDOW_MS = 3_000L
  }
}
