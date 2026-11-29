package io.github.xperia888.vrplayer.player

import android.view.Surface
import androidx.media3.exoplayer.ExoPlayer
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.StereoMode
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.Equirect180ShapeOptions
import com.meta.spatial.toolkit.Equirect360ShapeOptions
import com.meta.spatial.toolkit.Grabbable
import com.meta.spatial.toolkit.GrabbableType
import com.meta.spatial.toolkit.MediaPanelRenderOptions
import com.meta.spatial.toolkit.MediaPanelSettings
import com.meta.spatial.toolkit.MeshCollision
import com.meta.spatial.toolkit.Panel
import com.meta.spatial.toolkit.PanelCreationSystem
import com.meta.spatial.toolkit.PixelDisplayOptions
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.VideoSurfacePanelRegistration
import io.github.xperia888.vrplayer.smb.Projection
import io.github.xperia888.vrplayer.smb.StereoPacking
import io.github.xperia888.vrplayer.smb.VideoLayout
import kotlin.math.atan2

/**
 * The surface the video is drawn on: a flat (grabbable) cinema screen, a 180° dome or a 360°
 * sphere, with the right stereo mode so each eye gets its half of the frame.
 *
 * ExoPlayer renders straight into the panel's compositor-layer surface (no extra GPU copy), which is
 * the fastest path for 8K and the only one that keeps stereo sharp. The stereo mode is part of the
 * panel registration, so changing layout rebuilds the panel; size and distance are just transforms.
 */
class VideoScreen(
    private val activity: AppSystemActivity,
    private val player: ExoPlayer,
) {
  private var panelId: Int? = null
  private var entity: Entity? = null
  private var surface: Surface? = null

  var layout: VideoLayout = VideoLayout()
    private set

  private var frameWidth = 0
  private var frameHeight = 0

  /** Height of the flat screen in meters. */
  var screenHeight: Float = 1.8f
    set(value) {
      field = value
      applyFlatTransform()
    }

  /** Distance from the viewer to the flat screen in meters. */
  var distance: Float = 3.0f
    set(value) {
      field = value
      applyFlatTransform()
    }

  private var anchor: Pose = Pose()

  val isShowing: Boolean
    get() = entity != null

  /** Creates (or rebuilds) the screen for [layout] at the current viewer position. */
  fun show(layout: VideoLayout, frameWidth: Int, frameHeight: Int) {
    val sameShape =
        isShowing && layout == this.layout && frameWidth == this.frameWidth && frameHeight == this.frameHeight
    if (sameShape) return
    val keepAnchor = isShowing
    hide()
    this.layout = layout
    this.frameWidth = frameWidth
    this.frameHeight = frameHeight
    if (!keepAnchor) anchor = viewerAnchor()

    val id = nextPanelId++
    panelId = id
    activity.registerPanel(
        VideoSurfacePanelRegistration(
            id,
            surfaceConsumer = { _, s ->
              surface = s
              player.setVideoSurface(s)
            },
            settingsCreator = { settingsFor(layout, frameWidth, frameHeight) },
        )
    )

    entity =
        if (layout.projection == Projection.FLAT) {
          Entity.create(
              Panel(id),
              Transform(flatPose()),
              Scale(Vector3(screenHeight)),
              Grabbable(true, GrabbableType.PIVOT_Y),
          )
        } else {
          // Domes/spheres surround the viewer; they must never catch controller rays.
          Entity.create(Panel(id, MeshCollision.NoCollision), Transform(anchor))
        }
  }

  fun hide() {
    surface?.let { player.clearVideoSurface(it) }
    surface = null
    entity?.destroy()
    entity = null
    panelId?.let(::unregisterPanel)
    panelId = null
  }

  /** Re-anchors the screen in front of wherever the viewer is now looking. */
  fun recenter() {
    anchor = viewerAnchor()
    entity?.let { e ->
      if (layout.projection == Projection.FLAT) applyFlatTransform()
      else e.setComponent(Transform(anchor))
    }
  }

  private fun applyFlatTransform() {
    val e = entity ?: return
    if (layout.projection != Projection.FLAT) return
    e.setComponents(Transform(flatPose()), Scale(Vector3(screenHeight)))
  }

  private fun flatPose(): Pose {
    val forward = anchor.q * Vector3.Forward
    return Pose(anchor.t + forward * distance, anchor.q)
  }

  /** Viewer head position with yaw only, so screens stay level even if the head is tilted. */
  private fun viewerAnchor(): Pose {
    val head = activity.scene.getViewerPose()
    val fwd = head.forward()
    val yawDeg = Math.toDegrees(atan2(fwd.x.toDouble(), fwd.z.toDouble())).toFloat()
    return Pose(head.t, Quaternion(0f, yawDeg, 0f))
  }

  private fun unregisterPanel(id: Int) {
    activity.panelRegistrations.remove(id)
    activity.systemManager.findSystem<PanelCreationSystem>().panelCreator.remove(id)
  }

  private companion object {
    // Outside the 0x7fxxxxxx range used by R.id values.
    var nextPanelId = 0x10000000

    const val DOME_RADIUS = 50f
    const val SPHERE_RADIUS = 300f

    fun stereoModeOf(stereo: StereoPacking): StereoMode =
        when (stereo) {
          StereoPacking.MONO -> StereoMode.None
          StereoPacking.SIDE_BY_SIDE -> StereoMode.LeftRight
          StereoPacking.OVER_UNDER -> StereoMode.UpDown
        }

    fun settingsFor(layout: VideoLayout, w: Int, h: Int): MediaPanelSettings {
      val width = if (w > 0) w else 1920
      val height = if (h > 0) h else 1080
      val shape =
          when (layout.projection) {
            // 1 m tall; the entity's Scale sets the real size.
            Projection.FLAT -> QuadShapeOptions(width = layout.eyeAspect(width, height), height = 1f)
            Projection.DOME_180 -> Equirect180ShapeOptions(radius = DOME_RADIUS)
            Projection.SPHERE_360 -> Equirect360ShapeOptions(radius = SPHERE_RADIUS)
          }
      return MediaPanelSettings(
          shape = shape,
          display = PixelDisplayOptions(width = width, height = height),
          rendering =
              MediaPanelRenderOptions(
                  stereoMode = stereoModeOf(layout.stereo),
                  // Immersive video sits behind the UI panel layer.
                  zIndex = if (layout.projection == Projection.FLAT) 0 else -1,
              ),
      )
    }
  }
}
