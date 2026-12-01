package io.github.xperia888.vrplayer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xperia888.vrplayer.data.Environment
import io.github.xperia888.vrplayer.data.NasDiscovery
import io.github.xperia888.vrplayer.data.NasRepository
import io.github.xperia888.vrplayer.player.PlayerController
import io.github.xperia888.vrplayer.smb.DiscoveredHost
import io.github.xperia888.vrplayer.smb.NasServer
import io.github.xperia888.vrplayer.smb.SmbBrowser
import io.github.xperia888.vrplayer.smb.SmbEntry
import io.github.xperia888.vrplayer.smb.SmbLocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
  data object Servers : Screen

  data class EditServer(val existing: NasServer?) : Screen

  data class Browse(val server: NasServer, val folder: SmbLocation) : Screen

  data object Player : Screen
}

/** UI state and navigation for the single control panel. Main thread only. */
class AppState(
    private val repo: NasRepository,
    private val browser: SmbBrowser,
    val player: PlayerController,
    private val scope: CoroutineScope,
    private val discovery: NasDiscovery,
    private val onEnvironmentChanged: (Environment) -> Unit,
    private val onScreenChanged: (Screen) -> Unit,
    initialEnvironment: Environment,
) {
  var screen by mutableStateOf<Screen>(Screen.Servers)
    private set
  var servers by mutableStateOf(repo.servers)
    private set
  var entries by mutableStateOf<List<SmbEntry>>(emptyList())
    private set
  var loading by mutableStateOf(false)
    private set
  var error by mutableStateOf<String?>(null)
    private set
  var testResult by mutableStateOf<String?>(null)
    private set
  var showAllFiles by mutableStateOf(false)
    private set
  var environment by mutableStateOf(initialEnvironment)
    private set
  var discovered by mutableStateOf<List<DiscoveredHost>>(emptyList())
    private set
  var scanning by mutableStateOf(false)
    private set
  var scanMessage by mutableStateOf<String?>(null)
    private set
  /** Shares found on the server being edited, from "Find shares". */
  var shares by mutableStateOf<List<String>>(emptyList())
    private set
  var shareMessage by mutableStateOf<String?>(null)
    private set
  /** Collapses the control panel to a small bar while watching. */
  var controlsCollapsed by mutableStateOf(false)

  private var loadJob: Job? = null
  private var lastBrowse: Screen.Browse? = null

  // ---- Servers ----
  fun addServer() = go(Screen.EditServer(null))

  /** Opens the Add NAS form pre-filled with a host found on the network. */
  fun addDiscovered(host: DiscoveredHost) =
      go(Screen.EditServer(NasServer(id = "", name = host.name.orEmpty(), host = host.address, share = "", port = host.port)))

  fun scanNetwork() {
    if (scanning) return
    scanning = true
    scanMessage = null
    scope.launch {
      val result = runCatching { discovery.scan() }
      scanning = false
      result.fold(
          { found ->
            discovered = found
            if (found.isEmpty()) scanMessage = "No file servers found. Check that SMB is on and the headset is on the same Wi-Fi."
          },
          { scanMessage = "Scan failed: ${describe(it)}" },
      )
    }
  }

  /** Lists the shares on [server] so the user can pick one instead of typing it. */
  fun findShares(server: NasServer) {
    shareMessage = "Looking for shares…"
    shares = emptyList()
    scope.launch {
      val result = withContext(Dispatchers.IO) { runCatching { browser.listShares(server) } }
      result.fold(
          {
            shares = it
            shareMessage = if (it.isEmpty()) "No shares visible to this login." else null
          },
          { shareMessage = "Couldn't list shares: ${describe(it)}" },
      )
    }
  }

  fun editServer(server: NasServer) = go(Screen.EditServer(server))

  fun saveServer(server: NasServer) {
    repo.save(server)
    servers = repo.servers
    go(Screen.Servers)
  }

  fun deleteServer(server: NasServer) {
    repo.delete(server.id)
    servers = repo.servers
  }

  fun testServer(server: NasServer) {
    testResult = "Connecting…"
    scope.launch {
      testResult =
          withContext(Dispatchers.IO) {
            runCatching { browser.testConnection(server) }
                .fold({ "Connected to \\\\${server.host}\\${server.share}" }, { "Failed: ${describe(it)}" })
          }
    }
  }

  fun clearTestResult() {
    testResult = null
  }

  // ---- Browsing ----
  fun open(server: NasServer) = browse(server, server.root())

  fun browse(server: NasServer, folder: SmbLocation) {
    val target = Screen.Browse(server, folder)
    lastBrowse = target
    go(target)
    refresh()
  }

  fun refresh() {
    val target = screen as? Screen.Browse ?: return
    loadJob?.cancel()
    loading = true
    error = null
    loadJob =
        scope.launch {
          val result =
              withContext(Dispatchers.IO) {
                runCatching { browser.list(target.server, target.folder, videosOnly = !showAllFiles) }
              }
          if (screen != target) return@launch
          loading = false
          result.fold({ entries = it }, { entries = emptyList(); error = describe(it) })
        }
  }

  fun toggleShowAllFiles() {
    showAllFiles = !showAllFiles
    refresh()
  }

  fun up() {
    val b = screen as? Screen.Browse ?: return
    val parent = b.folder.parent()
    if (parent == null) go(Screen.Servers) else browse(b.server, parent)
  }

  fun openEntry(entry: SmbEntry) {
    val b = screen as? Screen.Browse ?: return
    when {
      entry.isDirectory -> browse(b.server, entry.location)
      entry.isVideo -> {
        controlsCollapsed = false
        player.play(entry.location)
        go(Screen.Player)
      }
    }
  }

  // ---- Player ----
  fun closePlayer() {
    player.stop()
    val back = lastBrowse
    if (back != null) {
      go(back)
      refresh()
    } else go(Screen.Servers)
  }

  fun changeEnvironment(env: Environment) {
    environment = env
    onEnvironmentChanged(env)
  }

  fun backToServers() = go(Screen.Servers)

  private fun go(s: Screen) {
    val enteringForm = s is Screen.EditServer && screen !is Screen.EditServer
    screen = s
    if (s !is Screen.EditServer || enteringForm) {
      testResult = null
      shares = emptyList()
      shareMessage = null
    }
    onScreenChanged(s)
  }

  private fun describe(t: Throwable): String {
    val root = generateSequence(t) { it.cause }.last()
    val msg = root.message ?: t.message ?: root.javaClass.simpleName
    return when {
      "STATUS_LOGON_FAILURE" in msg -> "Wrong username or password."
      "STATUS_BAD_NETWORK_NAME" in msg -> "Share not found on the NAS. Check the share name."
      "STATUS_ACCESS_DENIED" in msg -> "Access denied."
      "STATUS_OBJECT_NAME_NOT_FOUND" in msg || "STATUS_OBJECT_PATH_NOT_FOUND" in msg -> "Folder not found."
      root is java.net.UnknownHostException -> "Can't find host. Try the NAS's IP address."
      root is java.net.ConnectException || root is java.net.SocketTimeoutException ->
          "Can't reach the NAS. Is SMB enabled and the headset on the same network?"
      else -> msg
    }
  }
}
