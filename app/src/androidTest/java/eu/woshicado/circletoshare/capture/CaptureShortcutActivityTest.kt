package eu.woshicado.circletoshare.capture

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What automation apps get from CaptureShortcutActivity: a shortcut, asked
 *  for one; a capture, started for itself. */
@RunWith(AndroidJUnit4::class)
class CaptureShortcutActivityTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val intent = Intent(app, CaptureShortcutActivity::class.java)

    // (Counts CaptureTriggerActivity's starts, and keeps it from running.)
    private val captures = Instrumentation.ActivityMonitor(
        CaptureTriggerActivity::class.java.name, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true
    )

    @Before
    fun watch() = instrumentation.addMonitor(captures)

    @After
    fun unwatch() = instrumentation.removeMonitor(captures)

    @Test
    fun askedForAShortcut_itHandsOneBack_andTakesNoCapture() {
        ActivityScenario.launchActivityForResult<CaptureShortcutActivity>(intent.setAction(Intent.ACTION_CREATE_SHORTCUT)).use {
            assertEquals(Activity.RESULT_OK, it.result.resultCode)
            @Suppress("DEPRECATION")
            val shortcut = it.result.resultData.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)
            assertNotNull(shortcut)
            assertEquals(ComponentName(app, CaptureTriggerActivity::class.java), shortcut!!.component)
        }
        assertEquals(0, captures.hits)
    }

    @Test
    fun startedForItself_itTakesTheCapture() {
        app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val until = System.currentTimeMillis() + 5000
        while (captures.hits == 0 && System.currentTimeMillis() < until) Thread.sleep(50)
        assertEquals(1, captures.hits)
    }
}
