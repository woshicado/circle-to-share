package eu.woshicado.circletoshare.capture

import android.app.LocaleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Build
import android.os.LocaleList
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.woshicado.circletoshare.KeepPrefs
import eu.woshicado.circletoshare.Language
import eu.woshicado.circletoshare.MainActivity
import eu.woshicado.circletoshare.Prefs
import eu.woshicado.circletoshare.capture.CaptureShortcut.Outcome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ExecutionException

/** The app shortcut, as Android has it: what it starts, and that it is put
 *  right where it is out of date. */
@RunWith(AndroidJUnit4::class)
class CaptureShortcutTest {

    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val shortcuts = app.getSystemService(ShortcutManager::class.java)
    private val published get() = shortcuts.dynamicShortcuts.single()

    @get:Rule
    val kept = KeepPrefs()

    // (Android limits how often an app publishes in the background: not
    // here, where a running test counts as the foreground.)
    @Before
    fun publish() = onWorker { CaptureShortcut.update(app) }

    @After
    fun putBack() = onWorker { CaptureShortcut.update(app) }

    @Test
    fun itStartsTheCapture_andNothingThatBringsHomeUp() {
        assertEquals(CaptureShortcut.ID, published.id)
        assertEquals(ComponentName(app, MainActivity::class.java), published.activity)
        val intent = published.intents!!.single()
        assertEquals(CaptureTriggerActivity.ACTION, intent.action)
        assertEquals(ComponentName(app, CaptureTriggerActivity::class.java), intent.component)
        assertEquals(0, intent.flags and (Intent.FLAG_ACTIVITY_TASK_ON_HOME or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    @Test
    fun noneFromTheManifestIsLeftOnTheIcon() {
        assertTrue(shortcuts.manifestShortcuts.none { it.isEnabled })
    }

    @Test
    fun asItShouldBe_itIsLeftAlone() = onWorker {
        CaptureShortcut.update(app)
        assertEquals(Outcome.UNCHANGED, CaptureShortcut.update(app))
    }

    @Test
    fun withAnotherLabel_itIsPublishedAnew() = onWorker {
        publishInstead(label = "Old", CaptureTriggerActivity.intent(app))
        assertEquals(Outcome.PUBLISHED, CaptureShortcut.update(app))
        assertEquals(Outcome.UNCHANGED, CaptureShortcut.update(app))
    }

    @Test
    fun withOtherFlags_itIsPublishedAnew() = onWorker {
        publishInstead(
            published.shortLabel.toString(),
            CaptureTriggerActivity.intent(app).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        assertEquals(Outcome.PUBLISHED, CaptureShortcut.update(app))
        assertEquals(0, published.intent!!.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    /** (How a language picked in the app reaches it before Android 13.) */
    @Test
    fun openingTheApp_putsItRight() {
        val label = published.shortLabel.toString()
        onWorker { publishInstead(label = "Old", CaptureTriggerActivity.intent(app)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor { published.shortLabel.toString() == label }
            assertEquals(label, published.shortLabel.toString())
        }
    }

    @Test
    fun beforeAndroid13_itIsInTheLanguagePicked() {
        assumeTrue(Build.VERSION.SDK_INT < 33)
        val was = Prefs.getLanguage(app)
        try {
            for ((tag, label) in LABELS) onWorker {
                Prefs.setLanguage(app, tag)
                CaptureShortcut.update(app)
                assertEquals(label, published.shortLabel.toString())
            }
        } finally {
            // (Not left to KeepPrefs: it comes after putBack.)
            Prefs.setLanguage(app, was)
        }
    }

    /** With no screen of the app open, and nothing asking for it: by the
     *  receiver in App alone. */
    @Test
    fun fromAndroid13_itFollowsTheLanguageAndroidKeepsForTheApp() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val locales = app.getSystemService(LocaleManager::class.java)
        val was = locales.applicationLocales
        try {
            for ((tag, label) in LABELS) {
                locales.applicationLocales = LocaleList.forLanguageTags(tag)
                waitFor { published.shortLabel.toString() == label }
                assertEquals(label, published.shortLabel.toString())
            }
        } finally {
            locales.applicationLocales = was
            Language.refresh(app)
        }
    }

    /** [block], with nothing published in between by the app itself: at its
     *  start, or for a change of language still on its way. */
    private fun onWorker(block: () -> Unit) {
        try {
            CaptureShortcut.worker.submit(block).get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e // (a failed assertion, as such)
        }
    }

    private fun publishInstead(label: String, intent: Intent) = assertTrue(
        shortcuts.setDynamicShortcuts(
            listOf(
                ShortcutInfo.Builder(app, CaptureShortcut.ID)
                    .setActivity(published.activity!!)
                    .setShortLabel(label)
                    .setLongLabel(published.longLabel!!)
                    .setIntent(intent)
                    .build()
            )
        )
    )

    private fun waitFor(done: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 5000
        while (!done() && SystemClock.uptimeMillis() < until) SystemClock.sleep(50)
    }

    private companion object {
        val LABELS = listOf("de" to "Screenshot", "en" to "Capture", "de" to "Screenshot")
    }
}
