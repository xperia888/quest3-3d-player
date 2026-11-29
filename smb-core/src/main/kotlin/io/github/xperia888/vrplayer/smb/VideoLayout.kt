package io.github.xperia888.vrplayer.smb

/** How the picture is wrapped around the viewer. */
enum class Projection(val label: String) {
  FLAT("Flat"),
  DOME_180("180°"),
  SPHERE_360("360°"),
}

/** How the two eyes are packed into one frame. */
enum class StereoPacking(val label: String) {
  MONO("2D"),
  SIDE_BY_SIDE("SBS"),
  OVER_UNDER("OU"),
}

data class VideoLayout(
    val projection: Projection = Projection.FLAT,
    val stereo: StereoPacking = StereoPacking.MONO,
) {
  val label: String
    get() =
        when {
          projection == Projection.FLAT -> stereo.label.let { if (it == "2D") "2D" else "3D $it" }
          stereo == StereoPacking.MONO -> projection.label
          else -> "${projection.label} ${stereo.label}"
        }

  /**
   * Aspect ratio (width / height) of what one eye should see on a flat screen, given the decoded
   * frame size. Handles both "half" packing (each eye squeezed to half resolution, e.g. 1920x1080
   * Half-SBS, which should still look 16:9) and "full" packing (e.g. 3840x1080 Full-SBS).
   */
  fun eyeAspect(frameWidth: Int, frameHeight: Int): Float {
    if (frameWidth <= 0 || frameHeight <= 0) return 16f / 9f
    val frame = frameWidth.toFloat() / frameHeight
    return when (stereo) {
      StereoPacking.MONO -> frame
      // Wider than ~2.5:1 means two full-width eyes next to each other.
      StereoPacking.SIDE_BY_SIDE -> if (frame >= FULL_SBS_MIN_ASPECT) frame / 2f else frame
      // Taller than ~1.25:1 (h/w >= 0.8) means two full-height eyes stacked.
      StereoPacking.OVER_UNDER -> if (frame <= FULL_OU_MAX_ASPECT) frame * 2f else frame
    }
  }

  companion object {
    private const val FULL_SBS_MIN_ASPECT = 2.5f
    private const val FULL_OU_MAX_ASPECT = 1.25f

    /** Presets shown as quick-pick buttons in the player. */
    val PRESETS =
        listOf(
            VideoLayout(Projection.FLAT, StereoPacking.MONO),
            VideoLayout(Projection.FLAT, StereoPacking.SIDE_BY_SIDE),
            VideoLayout(Projection.FLAT, StereoPacking.OVER_UNDER),
            VideoLayout(Projection.DOME_180, StereoPacking.SIDE_BY_SIDE),
            VideoLayout(Projection.DOME_180, StereoPacking.MONO),
            VideoLayout(Projection.SPHERE_360, StereoPacking.MONO),
            VideoLayout(Projection.SPHERE_360, StereoPacking.OVER_UNDER),
            VideoLayout(Projection.SPHERE_360, StereoPacking.SIDE_BY_SIDE),
        )

    private val sbsTokens = setOf("sbs", "lr", "hsbs", "fsbs", "3dh", "halfsbs", "fullsbs", "sidebyside")
    private val ouTokens = setOf("ou", "tb", "tab", "hou", "fou", "htab", "3dv", "overunder", "topbottom")
    private val dome180Tokens = setOf("180", "vr180", "180x180", "180sbs", "180lr", "fisheye180", "dome")
    private val sphere360Tokens = setOf("360", "vr360", "360x180", "mono360", "360tb", "360ou", "360sbs")

    /**
     * Guesses the layout from common filename conventions, e.g. `Movie.2019.3D.HSBS.mkv`,
     * `clip_180_LR.mp4`, `tour_360_TB.mp4`, `scene_VR180_3dh.mp4`. Returns plain 2D when nothing
     * matches.
     */
    fun fromFileName(fileName: String): VideoLayout {
      val base = fileName.substringBeforeLast('.').lowercase()
      val tokens = base.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()
      val compact = base.replace(Regex("[^a-z0-9]"), "")

      val projection =
          when {
            tokens.any { it in sphere360Tokens } -> Projection.SPHERE_360
            tokens.any { it in dome180Tokens } -> Projection.DOME_180
            else -> Projection.FLAT
          }

      var stereo =
          when {
            tokens.any { it in sbsTokens } || "halfsbs" in compact || "fullsbs" in compact ->
                StereoPacking.SIDE_BY_SIDE
            tokens.any { it in ouTokens } || "halfou" in compact || "fullou" in compact ->
                StereoPacking.OVER_UNDER
            "180sbs" in compact || "180lr" in compact -> StereoPacking.SIDE_BY_SIDE
            "360tb" in compact || "360ou" in compact -> StereoPacking.OVER_UNDER
            "360sbs" in compact -> StereoPacking.SIDE_BY_SIDE
            else -> StereoPacking.MONO
          }

      // VR180 content is stereo side-by-side far more often than not.
      if (projection == Projection.DOME_180 && stereo == StereoPacking.MONO && "mono" !in tokens) {
        stereo = StereoPacking.SIDE_BY_SIDE
      }
      // A bare "3d" tag on a flat movie is almost always half-SBS.
      if (projection == Projection.FLAT && stereo == StereoPacking.MONO && "3d" in tokens) {
        stereo = StereoPacking.SIDE_BY_SIDE
      }
      return VideoLayout(projection, stereo)
    }
  }
}

object VideoFiles {
  val EXTENSIONS =
      setOf("mp4", "m4v", "mkv", "mov", "webm", "ts", "m2ts", "mts", "avi", "3gp", "flv")

  fun isVideo(fileName: String): Boolean =
      fileName.substringAfterLast('.', "").lowercase() in EXTENSIONS
}
