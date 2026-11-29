package io.github.xperia888.vrplayer.data

import android.content.Context
import io.github.xperia888.vrplayer.smb.Projection
import io.github.xperia888.vrplayer.smb.StereoPacking
import io.github.xperia888.vrplayer.smb.VideoLayout

/** Per-file resume positions and layout overrides, plus viewing preferences. */
class PlaybackStore(context: Context) {
  private val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

  fun position(uri: String): Long = prefs.getLong("pos:$uri", 0L)

  fun savePosition(uri: String, positionMs: Long, durationMs: Long) {
    val edit = prefs.edit()
    // Forget the position once the video is (nearly) finished.
    if (durationMs > 0 && positionMs > durationMs - FINISHED_MARGIN_MS) edit.remove("pos:$uri")
    else edit.putLong("pos:$uri", positionMs)
    edit.apply()
  }

  fun layoutOverride(uri: String): VideoLayout? {
    val raw = prefs.getString("layout:$uri", null) ?: return null
    val (p, s) = raw.split('/').takeIf { it.size == 2 } ?: return null
    return runCatching { VideoLayout(Projection.valueOf(p), StereoPacking.valueOf(s)) }.getOrNull()
  }

  fun saveLayoutOverride(uri: String, layout: VideoLayout) =
      prefs.edit().putString("layout:$uri", "${layout.projection.name}/${layout.stereo.name}").apply()

  var screenHeightMeters: Float
    get() = prefs.getFloat("screen_height", 1.8f)
    set(v) = prefs.edit().putFloat("screen_height", v).apply()

  var screenDistanceMeters: Float
    get() = prefs.getFloat("screen_distance", 3.0f)
    set(v) = prefs.edit().putFloat("screen_distance", v).apply()

  var passthrough: Boolean
    get() = prefs.getBoolean("passthrough", false)
    set(v) = prefs.edit().putBoolean("passthrough", v).apply()

  private companion object {
    const val FINISHED_MARGIN_MS = 30_000L
  }
}
