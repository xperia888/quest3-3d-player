package io.github.xperia888.vrplayer

import android.os.Bundle
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.core.net.toUri
import com.meta.spatial.compose.ComposeFeature
import com.meta.spatial.compose.ComposeViewPanelRegistration
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.runtime.SessionState
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.DpPerMeterDisplayOptions
import com.meta.spatial.toolkit.Grabbable
import com.meta.spatial.toolkit.GrabbableType
import com.meta.spatial.toolkit.Material
import com.meta.spatial.toolkit.Mesh
import com.meta.spatial.toolkit.MeshCollision
import com.meta.spatial.toolkit.Panel
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.PanelStyleOptions
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.Visible
import com.meta.spatial.vr.LocomotionSystem
import com.meta.spatial.vr.VRFeature
import io.github.xperia888.vrplayer.data.Environment
import io.github.xperia888.vrplayer.data.NasDiscovery
import io.github.xperia888.vrplayer.data.NasRepository
import io.github.xperia888.vrplayer.data.PlaybackStore
import io.github.xperia888.vrplayer.player.PlayerController
import io.github.xperia888.vrplayer.player.SmbDataSource
import io.github.xperia888.vrplayer.smb.Projection
import io.github.xperia888.vrplayer.smb.SmbBrowser
import io.github.xperia888.vrplayer.smb.SmbClientPool
import io.github.xperia888.vrplayer.ui.AppState
import io.github.xperia888.vrplayer.ui.MainPanel
import io.github.xperia888.vrplayer.ui.MenuVisibilitySystem
import io.github.xperia888.vrplayer.ui.Screen
import kotlin.math.atan2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppSystemActivity() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private val smbPool = SmbClientPool()

  private lateinit var repo: NasRepository
  private lateinit var store: PlaybackStore
  private lateinit var player: PlayerController
  private lateinit var state: AppState
  private var uiPanel: Entity? = null
  private var skybox: Entity? = null
  private val menuVisibility = MenuVisibilitySystem { uiPanel }
  private var resumeAfterMenu = false

  override fun registerFeatures(): List<SpatialFeature> = listOf(VRFeature(this), ComposeFeature())

  override fun onCreate(savedInstanceState: Bundle?) {
    // Our objects must exist before super.onCreate(), which may already build the UI panel.
    repo = NasRepository(applicationContext)
    store = PlaybackStore(applicationContext)
    super.onCreate(savedInstanceState)

    // A cinema doesn't need thumbstick locomotion; it only moves you away from the screen.
    systemManager.findSystem<LocomotionSystem>().enableLocomotion(false)

    player = PlayerController(this, SmbDataSource.Factory(smbPool, repo::serverFor), store, scope)
    state =
        AppState(
            repo = repo,
            browser = SmbBrowser(smbPool),
            player = player,
            scope = scope,
            discovery = NasDiscovery(applicationContext),
            onEnvironmentChanged = { env ->
              store.environment = env
              applyEnvironment()
            },
            onScreenChanged = { screen ->
              // Get the menu out of the way as soon as a video starts; bring it back after.
              val watching = screen is Screen.Player
              menuVisibility.autoHide = watching
              if (watching) menuVisibility.hide() else menuVisibility.show()
            },
            initialEnvironment = store.environment,
        )
    systemManager.registerSystem(menuVisibility)
    if (repo.servers.isEmpty()) state.scanNetwork()
  }

  override fun onSceneReady() {
    super.onSceneReady()
    scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
    scene.setLightingEnvironment(
        ambientColor = Vector3(1.5f),
        sunColor = Vector3(0f),
        sunDirection = -Vector3(1f, 3f, 2f),
    )
    skybox =
        Entity.create(
            Mesh("mesh://skybox".toUri(), hittable = MeshCollision.NoCollision),
            Material().apply {
              baseTextureAndroidResourceId = R.drawable.skybox_space
              unlit = true // Stars shouldn't be shaded by scene lighting.
            },
            Transform(Pose(Vector3(0f))),
            Visible(false),
        )
    applyEnvironment()
    // Re-apply when a video starts/stops or changes between flat and 180°/360°.
    scope.launch {
      snapshotFlow { player.current != null && player.layout.projection != Projection.FLAT }
          .collect { applyEnvironment() }
    }
    uiPanel =
        Entity.create(
            Panel(R.id.ui_panel),
            Transform(uiPose()),
            Grabbable(true, GrabbableType.FACE),
        )
    // Head tracking often isn't live yet when the scene becomes ready, so the first placement may
    // use a guessed head pose. Place the panel again once tracking has settled.
    scope.launch {
      delay(1_500)
      uiPanel?.setComponent(Transform(uiPose()))
    }
  }

  override fun registerPanels(): List<PanelRegistration> =
      listOf(
          ComposeViewPanelRegistration(
              R.id.ui_panel,
              composeViewCreator = { _, ctx -> ComposeView(ctx).apply { setContent { MainPanel(state) } } },
              settingsCreator = {
                UIPanelSettings(
                    shape = QuadShapeOptions(width = UI_WIDTH_M, height = UI_HEIGHT_M),
                    style = PanelStyleOptions(themeResourceId = R.style.PanelTransparent),
                    display = DpPerMeterDisplayOptions(UI_LAYOUT_WIDTH_DP / UI_WIDTH_M),
                )
              },
          )
      )

  /** Long-press of the Meta button: bring the screen and controls back in front of the user. */
  override fun onRecenter(isUserInitiated: Boolean) {
    super.onRecenter(isUserInitiated)
    if (::player.isInitialized) player.recenter()
    uiPanel?.setComponent(Transform(uiPose()))
    menuVisibility.show()
  }

  /**
   * Space shows the starfield, Dark is an empty black void, My room turns on passthrough. While a
   * 180°/360° video plays the starfield is hidden: it sits in front of the video's compositor layer
   * and would cover it.
   */
  private fun applyEnvironment() {
    if (!::state.isInitialized) return
    val env = state.environment
    val immersiveVideo = player.current != null && player.layout.projection != Projection.FLAT
    skybox?.setComponent(Visible(env == Environment.SPACE && !immersiveVideo))
    scene.enablePassthrough(env == Environment.PASSTHROUGH)
  }

  /** Pause while the system menu is open (FOCUSED -> VISIBLE), resume when it closes. */
  override fun onSessionStateChanged(sessionState: SessionState) {
    super.onSessionStateChanged(sessionState)
    if (!::player.isInitialized) return
    when (sessionState) {
      SessionState.VISIBLE -> {
        resumeAfterMenu = player.isPlaying
        player.pause()
      }
      SessionState.FOCUSED -> if (resumeAfterMenu) player.resume()
      else -> Unit
    }
  }

  override fun onSpatialShutdown() {
    player.release()
    scope.cancel()
    Thread { smbPool.close() }.start()
    super.onSpatialShutdown()
  }

  /** Slightly below eye level and close, like a remote on your lap. */
  private fun uiPose(): Pose {
    val head = trackedHeadPose()
    val fwd = head.forward()
    val flat = if (fwd.x * fwd.x + fwd.z * fwd.z < 1e-4f) Vector3.Forward else Vector3(fwd.x, 0f, fwd.z).normalize()
    val yaw = Math.toDegrees(atan2(flat.x.toDouble(), flat.z.toDouble())).toFloat()
    val pos = head.t + flat * UI_DISTANCE_M + Vector3(0f, -UI_DROP_M, 0f)
    return Pose(pos, Quaternion(UI_TILT_DEG, yaw, 0f))
  }

  /**
   * The viewer's head pose, or a standing head at the origin if tracking hasn't started yet (the
   * pose is then all zeros, which in floor space would put the panel under the floor).
   */
  private fun trackedHeadPose(): Pose {
    val head = scene.getViewerPose()
    return if (head.t.y > MIN_TRACKED_HEAD_HEIGHT_M) head
    else Pose(Vector3(0f, DEFAULT_HEAD_HEIGHT_M, 0f), Quaternion(0f, 0f, 0f))
  }

  private companion object {
    const val MIN_TRACKED_HEAD_HEIGHT_M = 0.3f
    const val DEFAULT_HEAD_HEIGHT_M = 1.5f
    // Physical size of the menu. Its layout is always 1100x720 dp, so a smaller panel just means
    // more dp per meter (sharper, smaller text).
    const val UI_LAYOUT_WIDTH_DP = 1100f
    const val UI_WIDTH_M = 0.8f
    const val UI_HEIGHT_M = UI_WIDTH_M * 720f / UI_LAYOUT_WIDTH_DP
    const val UI_DISTANCE_M = 0.75f
    const val UI_DROP_M = 0.3f
    // Tilts the panel's face up toward your eyes; flip the sign if it leans the wrong way.
    const val UI_TILT_DEG = 15f
  }
}
