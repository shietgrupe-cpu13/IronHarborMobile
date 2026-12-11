package org.vera20k

import android.app.Activity
import android.view.MotionEvent
import android.view.View

/** Installs the Iron Harbor floating HUD through the upstream activity's single-HUD contract. */
class IronHarborHudFactory : GameHudFactory {
    override fun create(activity: Activity, bridge: GameHudBridge): GameHud {
        val gameActivity = activity as? VeraActivity
            ?: error("Iron Harbor HUD requires VeraActivity")
        val overlay = TouchHudOverlay(gameActivity, bridge)
        overlay.attach()
        return object : GameHud {
            override val view: View = overlay.view
            override fun usesEngineTouchHud() = false
            override fun setForeground(resumed: Boolean) = overlay.setForeground(resumed)
            override fun setMatchVisible(visible: Boolean) = overlay.setMatchVisible(visible)
            override fun ownsHardwarePress(event: MotionEvent): Boolean = overlay.ownsHardwarePress(event)
            override fun openLayoutEditor() = overlay.openLayoutEditor()
            override fun reloadSettings() = overlay.reloadSettings()
        }
    }
}
