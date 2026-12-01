package io.github.xperia888.vrplayer.ui

import com.meta.spatial.core.Entity
import com.meta.spatial.core.Query
import com.meta.spatial.core.SystemBase
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ButtonBits
import com.meta.spatial.toolkit.Controller
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.Visible

/**
 * Shows and hides the control panel while a video plays.
 *
 * With [autoHide] on (during playback) the menu disappears after [IDLE_HIDE_MS] without being
 * pointed at, or when you click anywhere that isn't the menu. Any controller button or trigger (or
 * a pinch) brings it back.
 */
class MenuVisibilitySystem(private val menu: () -> Entity?) : SystemBase() {
  var visible = true
    private set

  var autoHide = false
    set(value) {
      field = value
      lastActive = System.currentTimeMillis()
    }

  private var lastActive = System.currentTimeMillis()

  fun show() = setVisible(true)

  fun hide() = setVisible(false)

  override fun execute() {
    val panel = menu() ?: return
    val now = System.currentTimeMillis()
    val pointedAt = visible && isPointedAt(panel)
    if (pointedAt) lastActive = now

    if (anyButtonPressed()) {
      when {
        !visible -> setVisible(true)
        autoHide && !pointedAt -> setVisible(false)
      }
    }
    if (visible && autoHide && now - lastActive > IDLE_HIDE_MS) setVisible(false)
  }

  private fun setVisible(value: Boolean) {
    if (value) lastActive = System.currentTimeMillis()
    if (value == visible) return
    visible = value
    menu()?.setComponent(Visible(value))
  }

  private fun activeControllers(): List<Pair<Entity, Controller>> =
      Query.where { has(Controller.id) }
          .eval()
          .filter { it.isLocal() }
          .map { it to it.getComponent<Controller>() }
          .filter { it.second.isActive }

  private fun anyButtonPressed(): Boolean =
      activeControllers().any { (_, c) ->
        (c.changedButtons and BUTTONS) != 0 && (c.buttonState and BUTTONS) != 0
      }

  private fun isPointedAt(panel: Entity): Boolean =
      activeControllers().any { (entity, _) ->
        val pose = entity.getComponent<Transform>().transform
        getScene().lineSegmentIntersect(pose.t, pose * Vector3(0f, 0f, RAY_LENGTH_M))?.entity == panel
      }

  private companion object {
    const val IDLE_HIDE_MS = 4_000L
    const val RAY_LENGTH_M = 5f
    val BUTTONS =
        ButtonBits.ButtonA or
            ButtonBits.ButtonB or
            ButtonBits.ButtonX or
            ButtonBits.ButtonY or
            ButtonBits.ButtonTriggerL or
            ButtonBits.ButtonTriggerR
  }
}
