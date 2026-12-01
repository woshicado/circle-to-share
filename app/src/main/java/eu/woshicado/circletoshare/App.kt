package eu.woshicado.circletoshare

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import eu.woshicado.circletoshare.capture.CaptureShortcut

/** The app as a whole: in the language picked (see [Language]), for what
 *  is said through it once the screen or service that asked has moved on;
 *  and with its shortcut published (see [CaptureShortcut]). */
class App : Application() {

    // The system's language changed, or (from Android 13) the app's own.
    // Registered here, not in the manifest: Android can't start a receiver
    // declared there in an app whose base context is wrapped, as below, and
    // the process crashes. A process not running catches up when it starts.
    private val localeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = CaptureShortcut.publish(this@App)
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Language.wrap(base))

    override fun onCreate() {
        super.onCreate()
        Language.refresh(this)
        registerReceiver(localeReceiver, IntentFilter(Intent.ACTION_LOCALE_CHANGED))
        CaptureShortcut.publish(this)
    }
}
