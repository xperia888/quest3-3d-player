package io.github.xperia888.vrplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xperia888.vrplayer.data.Environment
import io.github.xperia888.vrplayer.player.PlayerController
import io.github.xperia888.vrplayer.smb.NasServer
import io.github.xperia888.vrplayer.smb.Projection
import io.github.xperia888.vrplayer.smb.SmbEntry
import io.github.xperia888.vrplayer.smb.VideoLayout
import java.util.Locale

private val Colors =
    darkColorScheme(
        primary = Color(0xFF7AB8FF),
        secondary = Color(0xFF9AD1C2),
        background = Color(0xFF14171C),
        surface = Color(0xFF1B1F26),
        surfaceVariant = Color(0xFF262B34),
    )

@Composable
fun MainPanel(state: AppState) {
  MaterialTheme(colorScheme = Colors) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
        shape = RoundedCornerShape(24.dp),
    ) {
      Box(Modifier.padding(24.dp)) {
        when (val s = state.screen) {
          Screen.Servers -> ServersScreen(state)
          is Screen.EditServer -> EditServerScreen(state, s.existing)
          is Screen.Browse -> BrowseScreen(state, s)
          Screen.Player -> PlayerScreen(state, state.player)
        }
      }
    }
  }
}

// ---------------------------------------------------------------- Servers

@Composable
private fun ServersScreen(state: AppState) {
  Column {
    Header("NAS 3D Player") {
      OutlinedButton(onClick = state::scanNetwork, enabled = !state.scanning) {
        Icon(Icons.Filled.Search, null)
        Spacer(Modifier.width(8.dp))
        Text(if (state.scanning) "Scanning…" else "Scan network")
      }
      Spacer(Modifier.width(8.dp))
      Button(onClick = state::addServer) {
        Icon(Icons.Filled.Add, null)
        Spacer(Modifier.width(8.dp))
        Text("Add manually")
      }
    }
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      if (state.servers.isEmpty()) {
        item { Hint("Tap Scan network to find your NAS, or add it by IP address.") }
      }
      items(state.servers, key = { it.id }) { server ->
        Row(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
                .clickable { state.open(server) }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Filled.Storage, null, Modifier.size(32.dp))
          Spacer(Modifier.width(14.dp))
          Column(Modifier.weight(1f)) {
            Text(server.name.ifBlank { server.host }, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "\\\\${server.host}\\${server.share}" + if (server.isGuest) " · guest" else " · ${server.username}",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
          }
          IconButton(onClick = { state.editServer(server) }) { Icon(Icons.Filled.Edit, "Edit") }
          IconButton(onClick = { state.deleteServer(server) }) { Icon(Icons.Filled.Delete, "Delete") }
        }
      }
      if (state.scanning || state.discovered.isNotEmpty() || state.scanMessage != null) {
        item {
          Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Found on your network", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            if (state.scanning) {
              Spacer(Modifier.width(12.dp))
              CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
          }
        }
        state.scanMessage?.let { msg -> item { Hint(msg) } }
        val saved = state.servers.map { it.host.lowercase() }.toSet()
        items(state.discovered, key = { "found-" + it.address }) { host ->
          val already = host.address in saved || host.name?.lowercase()?.let { it in saved } == true
          Row(
              Modifier.fillMaxWidth()
                  .clickable { state.addDiscovered(host) }
                  .padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(Icons.Filled.Dns, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Text(host.label, Modifier.weight(1f), fontSize = 18.sp)
            Text(if (already) "Saved · add again" else "Add", color = MaterialTheme.colorScheme.primary)
          }
        }
      }
    }
    EnvironmentPicker(state)
  }
}

@Composable
private fun EnvironmentPicker(state: AppState) {
  Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("Background", Modifier.padding(end = 12.dp), color = Color.White.copy(alpha = 0.7f))
    Environment.entries.forEach { env ->
      FilterChip(
          selected = state.environment == env,
          onClick = { state.changeEnvironment(env) },
          label = { Text(env.label) },
          modifier = Modifier.padding(end = 8.dp),
      )
    }
  }
}

@Composable
private fun EditServerScreen(state: AppState, existing: NasServer?) {
  var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
  var host by rememberSaveable { mutableStateOf(existing?.host.orEmpty()) }
  var port by rememberSaveable { mutableStateOf((existing?.port ?: NasServer.DEFAULT_PORT).toString()) }
  var share by rememberSaveable { mutableStateOf(existing?.share.orEmpty()) }
  var user by rememberSaveable { mutableStateOf(existing?.username.orEmpty()) }
  var pass by rememberSaveable { mutableStateOf(existing?.password.orEmpty()) }
  var domain by rememberSaveable { mutableStateOf(existing?.domain.orEmpty()) }
  // Which field the on-panel keyboard types into.
  var active by rememberSaveable { mutableStateOf(FormField.HOST) }

  fun valueOf(f: FormField) =
      when (f) {
        FormField.NAME -> name
        FormField.HOST -> host
        FormField.PORT -> port
        FormField.SHARE -> share
        FormField.DOMAIN -> domain
        FormField.USER -> user
        FormField.PASSWORD -> pass
      }

  fun update(f: FormField, v: String) {
    when (f) {
      FormField.NAME -> name = v
      FormField.HOST -> host = v
      FormField.PORT -> port = v.filter(Char::isDigit).take(5)
      FormField.SHARE -> share = v
      FormField.DOMAIN -> domain = v
      FormField.USER -> user = v
      FormField.PASSWORD -> pass = v
    }
  }

  fun build() =
      NasServer(
          id = existing?.id.orEmpty(),
          name = name.trim(),
          host = host.trim().removePrefix("smb://").removePrefix("\\\\").trimEnd('/', '\\'),
          port = port.toIntOrNull() ?: NasServer.DEFAULT_PORT,
          share = share.trim().trim('/', '\\'),
          username = user.trim(),
          password = pass,
          domain = domain.trim(),
      )
  val valid = host.isNotBlank() && share.isNotBlank()

  @Composable
  fun F(f: FormField, modifier: Modifier) =
      Field(f.label, valueOf(f), active == f, { active = f }, modifier, password = f == FormField.PASSWORD)

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Header(if (existing == null || existing.id.isEmpty()) "Add NAS" else "Edit NAS", onBack = state::backToServers) {
      state.testResult?.let {
        Text(it, Modifier.width(300.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
        Spacer(Modifier.width(12.dp))
      }
      OutlinedButton(onClick = { state.findShares(build()) }, enabled = host.isNotBlank()) { Text("Find shares") }
      Spacer(Modifier.width(8.dp))
      OutlinedButton(onClick = { state.testServer(build()) }, enabled = valid) { Text("Test") }
      Spacer(Modifier.width(8.dp))
      Button(onClick = { state.saveServer(build()) }, enabled = valid) { Text("Save") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      F(FormField.HOST, Modifier.weight(1.4f))
      F(FormField.PORT, Modifier.width(100.dp))
      F(FormField.SHARE, Modifier.weight(1f))
      F(FormField.NAME, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      F(FormField.USER, Modifier.weight(1f))
      F(FormField.PASSWORD, Modifier.weight(1f))
      F(FormField.DOMAIN, Modifier.weight(0.7f))
    }
    if (state.shares.isNotEmpty() || state.shareMessage != null) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Shares:", color = Color.White.copy(alpha = 0.7f))
        state.shareMessage?.let { Text(it, color = Color.White.copy(alpha = 0.7f)) }
        state.shares.take(8).forEach { name ->
          FilterChip(selected = share == name, onClick = { share = name }, label = { Text(name) })
        }
      }
    }
    OnPanelKeyboard(
        numbersOnly = active == FormField.PORT,
        onKey = { update(active, valueOf(active) + it) },
        onBackspace = { update(active, valueOf(active).dropLast(1)) },
        onClear = { update(active, "") },
        onNext = { active = FormField.entries[(active.ordinal + 1) % FormField.entries.size] },
    )
  }
}

private enum class FormField(val label: String) {
  HOST("Host or IP"),
  PORT("Port"),
  SHARE("Share (e.g. video)"),
  NAME("Name (optional)"),
  USER("Username (blank = guest)"),
  PASSWORD("Password"),
  DOMAIN("Domain (optional)"),
}

/**
 * A read-only text field driven by [OnPanelKeyboard]. The Quest system keyboard doesn't reliably
 * appear for text fields inside Spatial SDK panels, so typing happens on the panel itself.
 */
@Composable
private fun Field(
    label: String,
    value: String,
    active: Boolean,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
) {
  val highlight = MaterialTheme.colorScheme.primary
  Box(modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        colors =
            OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = if (active) highlight else Color.White.copy(alpha = 0.35f),
                focusedBorderColor = if (active) highlight else Color.White.copy(alpha = 0.35f),
                unfocusedLabelColor = if (active) highlight else Color.White.copy(alpha = 0.6f),
                focusedLabelColor = if (active) highlight else Color.White.copy(alpha = 0.6f),
            ),
    )
    // Transparent overlay so a tap selects the field without focusing it (no system IME).
    Box(Modifier.matchParentSize().padding(top = 8.dp).clickable(onClick = onActivate))
  }
}

private val LetterRows = listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
private val SymbolRows = listOf("1234567890", "!@#$%^&*()", "-_=+[]{};:", "'\"\\/|<>?,~`")

@Composable
private fun OnPanelKeyboard(
    numbersOnly: Boolean,
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onNext: () -> Unit,
) {
  var shift by remember { mutableStateOf(false) }
  var symbols by remember { mutableStateOf(false) }
  val rows = if (numbersOnly) LetterRows.take(1) else if (symbols) SymbolRows else LetterRows
  Column(
      Modifier.fillMaxWidth()
          .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
          .padding(8.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    rows.forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        row.forEach { c ->
          val text = if (shift && !symbols) c.uppercase() else c.toString()
          Key(text, Modifier.width(64.dp)) {
            onKey(text)
            if (shift) shift = false
          }
        }
        if (row == rows.last() && !numbersOnly && !symbols) {
          Key(".", Modifier.width(64.dp)) { onKey(".") }
        }
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      if (!numbersOnly) {
        Key(if (shift) "⇧ ON" else "⇧", Modifier.width(90.dp), enabled = !symbols) { shift = !shift }
        Key(if (symbols) "abc" else "#+=", Modifier.width(90.dp)) { symbols = !symbols }
        Key("space", Modifier.width(220.dp)) { onKey(" ") }
      }
      Key("⌫", Modifier.width(90.dp)) { onBackspace() }
      Key("Clear", Modifier.width(90.dp)) { onClear() }
      Key("Next ›", Modifier.width(110.dp)) { onNext() }
    }
  }
}

@Composable
private fun Key(label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
  Box(
      modifier.height(48.dp)
          .background(
              Color.White.copy(alpha = if (enabled) 0.12f else 0.04f),
              RoundedCornerShape(10.dp),
          )
          .clickable(enabled = enabled, onClick = onClick),
      contentAlignment = Alignment.Center,
  ) {
    Text(label, fontSize = 20.sp, color = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
  }
}

// ---------------------------------------------------------------- Browser

@Composable
private fun BrowseScreen(state: AppState, s: Screen.Browse) {
  Column {
    Header(
        title = (listOf(s.server.name.ifBlank { s.server.host }) + s.folder.segments()).joinToString(" › "),
        onBack = state::up,
    ) {
      TextButton(onClick = state::toggleShowAllFiles) {
        Text(if (state.showAllFiles) "Videos only" else "Show all files")
      }
      IconButton(onClick = state::refresh) { Icon(Icons.Filled.Refresh, "Refresh") }
    }
    when {
      state.loading ->
          Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
          }
      state.error != null -> {
        Hint(state.error!!)
        Button(onClick = state::refresh) { Text("Retry") }
      }
      state.entries.isEmpty() -> Hint("No folders or videos here.")
      else ->
          LazyColumn {
            items(state.entries, key = { it.location.path }) { entry ->
              EntryRow(entry) { state.openEntry(entry) }
              HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
            }
          }
    }
  }
}

@Composable
private fun EntryRow(entry: SmbEntry, onClick: () -> Unit) {
  Row(
      Modifier.fillMaxWidth().clickable(enabled = entry.isDirectory || entry.isVideo, onClick = onClick)
          .padding(horizontal = 8.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    val icon =
        when {
          entry.isDirectory -> Icons.Filled.Folder
          entry.isVideo -> Icons.Filled.Movie
          else -> Icons.Filled.InsertDriveFile
        }
    Icon(icon, null, Modifier.size(30.dp), tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else Color.White)
    Spacer(Modifier.width(14.dp))
    Text(entry.name, Modifier.weight(1f), fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (entry.isVideo) {
      Badge(VideoLayout.fromFileName(entry.name).label)
      Spacer(Modifier.width(12.dp))
    }
    if (!entry.isDirectory) {
      Text(formatSize(entry.size), color = Color.White.copy(alpha = 0.55f))
    }
  }
}

// ---------------------------------------------------------------- Player

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerScreen(state: AppState, player: PlayerController) {
  val collapsed = state.controlsCollapsed
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = state::closePlayer) { Icon(Icons.Filled.Close, "Close video") }
      Column(Modifier.weight(1f)) {
        Text(player.current?.name.orEmpty(), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (player.videoInfo.isNotEmpty()) {
          Text(player.videoInfo, color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp)
        }
      }
      IconButton(onClick = { state.controlsCollapsed = !collapsed }) {
        Icon(if (collapsed) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (collapsed) "Show controls" else "Hide controls")
      }
    }

    player.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

    SeekBar(player)

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = { player.seekBy(-10_000) }, Modifier.size(56.dp)) {
        Icon(Icons.Filled.Replay10, "Back 10 seconds", Modifier.size(36.dp))
      }
      Spacer(Modifier.width(16.dp))
      FilledIconButton(onClick = player::togglePlay, modifier = Modifier.size(72.dp)) {
        if (player.isBuffering) CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
        else Icon(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", Modifier.size(44.dp))
      }
      Spacer(Modifier.width(16.dp))
      IconButton(onClick = { player.seekBy(10_000) }, Modifier.size(56.dp)) {
        Icon(Icons.Filled.Forward10, "Forward 10 seconds", Modifier.size(36.dp))
      }
    }

    if (!collapsed) {
      Text("Video type", fontWeight = FontWeight.SemiBold)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VideoLayout.PRESETS.forEach { preset ->
          FilterChip(
              selected = player.layout == preset,
              onClick = { player.changeLayout(preset) },
              label = { Text(preset.label) },
          )
        }
      }
      if (player.layout.projection == Projection.FLAT) {
        LabeledSlider("Screen size", player.screenHeight, 0.6f..6f, "%.1f m tall", player::changeScreenHeight)
        LabeledSlider("Distance", player.screenDistance, 1f..12f, "%.1f m", player::changeScreenDistance)
      }
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = player::recenter) {
          Icon(Icons.Filled.CenterFocusStrong, null)
          Spacer(Modifier.width(8.dp))
          Text("Recenter screen")
        }
        Spacer(Modifier.weight(1f))
        Text(
            "The menu hides while you watch. Press any button to bring it back.",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 14.sp,
        )
      }
      if (player.layout.projection == Projection.FLAT) EnvironmentPicker(state)
    }
  }
}

@Composable
private fun SeekBar(player: PlayerController) {
  // While dragging, show the drag position instead of the live one.
  var dragging by remember { mutableStateOf(false) }
  var dragValue by remember { mutableFloatStateOf(0f) }
  val duration = player.durationMs.coerceAtLeast(1L).toFloat()
  val shown = if (dragging) dragValue else player.positionMs.toFloat()
  Column {
    Slider(
        value = shown.coerceIn(0f, duration),
        valueRange = 0f..duration,
        onValueChange = {
          dragging = true
          dragValue = it
        },
        onValueChangeFinished = {
          player.seekTo(dragValue.toLong())
          dragging = false
        },
    )
    Row {
      Text(formatTime(shown.toLong()), color = Color.White.copy(alpha = 0.7f))
      Spacer(Modifier.weight(1f))
      Text(formatTime(player.durationMs), color = Color.White.copy(alpha = 0.7f))
    }
  }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: String,
    onChange: (Float) -> Unit,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.width(130.dp))
    Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
    Text(String.format(Locale.US, format, value), Modifier.width(120.dp), color = Color.White.copy(alpha = 0.7f))
  }
}

// ---------------------------------------------------------------- Bits

@Composable
private fun Header(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
  Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    if (onBack != null) {
      IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back") }
      Spacer(Modifier.width(8.dp))
    }
    Text(title, Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    actions()
  }
}

@Composable
private fun Hint(text: String) {
  Text(text, Modifier.padding(vertical = 16.dp), color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp)
}

@Composable
private fun Badge(text: String) {
  Text(
      text,
      Modifier.background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
          .padding(horizontal = 8.dp, vertical = 2.dp),
      color = MaterialTheme.colorScheme.secondary,
      fontSize = 13.sp,
  )
}

private fun formatTime(ms: Long): String {
  val total = (ms / 1000).coerceAtLeast(0)
  val h = total / 3600
  val m = (total % 3600) / 60
  val s = total % 60
  return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

private fun formatSize(bytes: Long): String {
  val units = listOf("B", "KB", "MB", "GB", "TB")
  var v = bytes.toDouble()
  var i = 0
  while (v >= 1024 && i < units.lastIndex) {
    v /= 1024
    i++
  }
  return if (i == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", v, units[i])
}
