package eu.woshicado.circletoshare.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import eu.woshicado.circletoshare.Language
import eu.woshicado.circletoshare.R
import eu.woshicado.circletoshare.capture.ScreenshotAccessibilityService.Refusal

/**
 * Opens the crop tool on a broadcast (action [CaptureTriggerActivity.ACTION]):
 * for automation apps that send one (Tasker, MacroDroid, Key Mapper). Unlike
 * CaptureTriggerActivity it starts no activity, so no task is opened or closed
 * over the app on screen: some launchers of shortcuts (Good Lock on One UI 9)
 * show the Home screen once such a task ends, and the capture then shows that.
 * Exported, as the activity is: whoever sends it only gets the tool shown to
 * the person at the phone, never the picture.
 */
class CaptureReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != CaptureTriggerActivity.ACTION) return
        // (In the language picked, before Android 13 too: see Language.)
        val app = Language.wrap(context.applicationContext)
        val service = ScreenshotAccessibilityService.instance
        val why = ScreenshotAccessibilityService.whyNotReady(app)
        when {
            // No activity to open the app from the background: just say why.
            why != null -> ScreenshotAccessibilityService.notify(app, why)
            service != null -> when (service.triggerCaptureFromApp()) {
                Refusal.LOCKED -> ScreenshotAccessibilityService.notify(app, R.string.error_tile_locked)
                Refusal.NONE, Refusal.BUSY, Refusal.NO_CONSENT -> Unit
            }
        }
    }
}
