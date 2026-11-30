@file:OptIn(UnstableApi::class)

package io.github.xperia888.vrplayer.player

import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.meta.spatial.toolkit.AppSystemActivity
import io.github.xperia888.vrplayer.data.PlaybackStore
import io.github.xperia888.vrplayer.smb.SmbLocation
import io.github.xperia888.vrplayer.smb.VideoLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Owns ExoPlayer and the [VideoScreen], and exposes playback state to the Compose UI. All methods
 * must be called on the main thread (Compose click handlers already are).
 */
class PlayerController(
    activity: AppSystemActivity,
    private val dataSourceFactory: SmbDataSource.Factory,
    private val store: PlaybackStore,
    private val scope: CoroutineScope,
) {
  val player: ExoPlayer =
      ExoPlayer.Builder(activity)
          .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
          .setLoadControl(
              DefaultLoadControl.Builder()
                  // Generous buffer: NAS Wi-Fi throughput fluctuates and 8K files are 100+ Mbps.
                  .setBufferDurationsMs(20_000, 60_000, 2_000, 4_000)
                  .setPrioritizeTimeOverSizeThresholds(true)
                  .build()
          )
          // Holds a Wi-Fi lock while playing so the headset doesn't throttle the radio.
          .setWakeMode(C.WAKE_MODE_NETWORK)
          .setSeekBackIncrementMs(10_000)
          .setSeekForwardIncrementMs(10_000)
          .build()

  private val screen = VideoScreen(activity, player)

  // ---- State read by the UI ----
  var current by mutableStateOf<SmbLocation?>(null)
    private set
  var layout by mutableStateOf(VideoLayout())
    private set
  var isPlaying by mutableStateOf(false)
    private set
  var isBuffering by mutableStateOf(false)
    private set
  var positionMs by mutableLongStateOf(0L)
    private set
  var durationMs by mutableLongStateOf(0L)
    private set
  var error by mutableStateOf<String?>(null)
    private set
  var videoInfo by mutableStateOf("")
    private set
  var screenHeight by mutableFloatStateOf(store.screenHeightMeters)
    private set
  var screenDistance by mutableFloatStateOf(store.screenDistanceMeters)
    private set

  private var frameWidth = 0
  private var frameHeight = 0
  private var ticker: Job? = null
  private var lastSavedAt = 0L

  init {
    screen.screenHeight = screenHeight
    screen.distance = screenDistance
    player.addListener(
        object : Player.Listener {
          override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            if (!playing) savePosition()
          }

          override fun onPlaybackStateChanged(state: Int) {
            isBuffering = state == Player.STATE_BUFFERING
            if (state == Player.STATE_READY) durationMs = player.duration.coerceAtLeast(0L)
            if (state == Player.STATE_ENDED) savePosition()
          }

          override fun onTracksChanged(tracks: Tracks) {
            val video =
                tracks.groups
                    .firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                    ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let(g::getTrackFormat) }
                    ?: return
            videoInfo =
                listOfNotNull(
                        "${video.width}x${video.height}",
                        video.codecs ?: video.sampleMimeType?.substringAfter('/'),
                        video.frameRate.takeIf { it > 0 }?.let { "%.0f fps".format(it) },
                    )
                    .joinToString(" · ")
            onFrameSize(video.width, video.height)
          }

          override fun onVideoSizeChanged(videoSize: VideoSize) {
            // Some containers only report the real size once decoding starts.
            if (videoSize.width > 0 && videoSize.height > 0) onFrameSize(videoSize.width, videoSize.height)
          }

          override fun onPlayerError(e: PlaybackException) {
            Log.e(TAG, "Playback failed", e)
            error = describe(e)
          }
        }
    )
  }

  fun play(location: SmbLocation) {
    stop()
    val uri = location.toUri()
    current = location
    error = null
    videoInfo = ""
    frameWidth = 0
    frameHeight = 0
    layout = store.layoutOverride(uri) ?: VideoLayout.fromFileName(location.name)
    player.setMediaItem(MediaItem.fromUri(uri), store.position(uri))
    player.prepare()
    player.playWhenReady = true
    startTicker()
  }

  fun stop() {
    savePosition()
    ticker?.cancel()
    player.stop()
    player.clearMediaItems()
    screen.hide()
    dataSourceFactory.release()
    current = null
    isPlaying = false
    positionMs = 0
    durationMs = 0
  }

  fun togglePlay() {
    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
    if (player.isPlaying) player.pause() else player.play()
  }

  fun pause() = player.pause()

  fun resume() = player.play()

  fun seekTo(ms: Long) {
    player.seekTo(ms.coerceIn(0, durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE))
    positionMs = player.currentPosition
  }

  fun seekBy(deltaMs: Long) = seekTo(player.currentPosition + deltaMs)

  /** User picked a layout; remember it for this file. */
  fun changeLayout(newLayout: VideoLayout) {
    layout = newLayout
    current?.let { store.saveLayoutOverride(it.toUri(), newLayout) }
    if (frameWidth > 0) screen.show(newLayout, frameWidth, frameHeight)
  }

  fun changeScreenHeight(meters: Float) {
    screenHeight = meters
    screen.screenHeight = meters
    store.screenHeightMeters = meters
  }

  fun changeScreenDistance(meters: Float) {
    screenDistance = meters
    screen.distance = meters
    store.screenDistanceMeters = meters
  }

  fun recenter() = screen.recenter()

  fun release() {
    stop()
    player.release()
  }

  private fun onFrameSize(width: Int, height: Int) {
    if (width <= 0 || height <= 0) return
    if (width == frameWidth && height == frameHeight && screen.isShowing) return
    frameWidth = width
    frameHeight = height
    screen.show(layout, width, height)
  }

  private fun startTicker() {
    ticker?.cancel()
    ticker =
        scope.launch {
          while (isActive) {
            positionMs = player.currentPosition
            if (player.duration > 0) durationMs = player.duration
            if (player.isPlaying && System.currentTimeMillis() - lastSavedAt > 5_000) savePosition()
            delay(250)
          }
        }
  }

  private fun savePosition() {
    val loc = current ?: return
    lastSavedAt = System.currentTimeMillis()
    store.savePosition(loc.toUri(), player.currentPosition, player.duration)
  }

  private fun describe(e: PlaybackException): String =
      when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "File not found on the NAS."
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "NAS refused access. Check the login."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Lost connection to the NAS."
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            "The headset can't decode this video (codec or resolution too high)."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "Unsupported file format."
        else -> e.errorCodeName + (e.cause?.message?.let { ": $it" } ?: "")
      }

  private companion object {
    const val TAG = "PlayerController"
  }
}
