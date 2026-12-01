package eu.woshicado.circletoshare.capture

import android.content.ComponentName
import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import eu.woshicado.circletoshare.Language
import eu.woshicado.circletoshare.MainActivity
import eu.woshicado.circletoshare.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The app shortcut "Capture", on the launcher icon and for the gesture apps
 * that start app shortcuts (Good Lock's One Hand Operation+). Published from
 * here, not in res/xml/shortcuts.xml: Android starts a shortcut declared
 * there with FLAG_ACTIVITY_TASK_ON_HOME, whatever the XML says. Started over
 * another app, that brings the Home screen up first, and the capture is of
 * that. One published by the app starts with the flags the app gives it.
 *
 * Its labels are plain text to Android, so they are published anew when the
 * language changes (see App and MainActivity.onResume).
 */
object CaptureShortcut {

    /** Not "capture", the ID of the one in res/xml/shortcuts.xml: Android
     *  never lets go of an ID declared there while someone has it pinned. */
    @VisibleForTesting
    const val ID = "capture_screen"

    enum class Outcome { PUBLISHED, UNCHANGED, FAILED }

    // (ShortcutManager's calls are not for the main thread. One thread, and
    // the labels read on it: the last language to be asked for stays.)
    @VisibleForTesting
    val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "shortcut") }

    /** Publishes the shortcut, where it isn't already as it should be. */
    fun publish(context: Context) {
        val app = context.applicationContext
        worker.execute { update(app) }
    }

    /** [publish], here and now. What fails (Android limits how often an app
     *  may do this in the background) is tried again the next time. */
    @VisibleForTesting
    @WorkerThread
    fun update(app: Context): Outcome = runCatching {
        Language.refresh(app)
        val shortcuts = app.getSystemService(ShortcutManager::class.java)
        val wanted = shortcut(app)
        when {
            shortcuts.dynamicShortcuts.singleOrNull()?.let { isSame(it, wanted) } == true -> Outcome.UNCHANGED
            shortcuts.setDynamicShortcuts(listOf(wanted)) -> Outcome.PUBLISHED
            else -> Outcome.FAILED.also { Log.w("CircleToShare", "shortcut: not published, too many tries") }
        }
    }.getOrElse {
        Log.w("CircleToShare", "shortcut: not published", it)
        Outcome.FAILED
    }

    private fun shortcut(app: Context): ShortcutInfo =
        ShortcutInfo.Builder(app, ID)
            .setActivity(ComponentName(app, MainActivity::class.java))
            .setShortLabel(app.getString(R.string.shortcut_capture))
            .setLongLabel(app.getString(R.string.shortcut_capture_long))
            .setIcon(Icon.createWithResource(app, R.mipmap.ic_launcher))
            .setIntent(CaptureTriggerActivity.intent(app))
            .build()

    /** (All but the icon, which Android doesn't hand back.) */
    private fun isSame(a: ShortcutInfo, b: ShortcutInfo): Boolean =
        a.id == b.id && a.activity == b.activity &&
            a.shortLabel?.toString() == b.shortLabel?.toString() &&
            a.longLabel?.toString() == b.longLabel?.toString() &&
            a.intent?.filterEquals(b.intent) == true && a.intent?.flags == b.intent?.flags
}
