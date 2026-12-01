package eu.woshicado.circletoshare

import android.app.StatusBarManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.graphics.drawable.Icon
import android.os.Build
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import eu.woshicado.circletoshare.assist.AssistInteractionService
import eu.woshicado.circletoshare.capture.CaptureShortcut
import eu.woshicado.circletoshare.capture.ScreenshotAccessibilityService
import eu.woshicado.circletoshare.share.ShareHelper
import eu.woshicado.circletoshare.tile.CaptureTileService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    // True while the switches are being written by anything but the user, so
    // the listeners can tell programmatic sync from real input. (Checking
    // view.isPressed instead would also drop toggles made via TalkBack or a
    // keyboard.)
    //
    // It starts out true, and stays so until the first updateStatus() has
    // run: when the activity is recreated (rotation, dark mode, font size)
    // the framework restores each switch's saved state between onCreate and
    // onResume, and that calls the listeners exactly like a tap would. For
    // the bubble switch a phantom "turned on" resets the bubble's position.
    private var syncingSwitches = true

    // True while a finger is on the opacity slider: the bubble previews the
    // value, which is saved only when the touch ends (see onCreate).
    private var opacityTracking = false

    // Tells the status lines when either setup step changes in Settings
    // while this screen is in view (see onStart).
    private val setupObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = updateStatus()
    }

    // The accessibility disclosure, asked from two places with two things to
    // do next. From the settings button, agreeing carries on to where the
    // button was going.
    private val disclosureBeforeSettings =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) openAccessibilitySettings() else turnOffUnconsentedService()
        }

    // And for a service found switched on with no answer on record — an
    // update from a version that didn't ask, or one enabled straight from
    // Settings. Agreeing needs nothing more; the service is already there.
    private val disclosureForRunningService =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) turnOffUnconsentedService()
        }

    // And to someone who agreed before the disclosure said the text on screen
    // is read too (for "Copy text"), until they answer it — Back is no answer.
    // A no keeps the service as it was; "Copy text" then reads the picture
    // instead. The accessibility settings button offers it again.
    private val disclosureForText =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (answered(result)) Prefs.setTextConsentAsked(this)
        }
    private val disclosureForTextBeforeSettings =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (answered(result)) Prefs.setTextConsentAsked(this)
            openAccessibilitySettings()
        }

    // Where the save folder's provider is asked about it (see renderSaveDir),
    // and the latest such asking: an older one's answer is not shown.
    private val saveDirWorker = Executors.newSingleThreadExecutor { Thread(it, "save-dir") }
    private var saveDirRender = 0

    // Android's folder picker, for where Save puts images. Picking is the
    // grant: the app may then write to that folder, and only to it.
    private val pickSaveDir =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
            if (tree != null) saveDirPicked(tree)
        }

    private fun answered(result: androidx.activity.result.ActivityResult) =
        result.resultCode == RESULT_OK ||
            result.data?.getBooleanExtra(DisclosureActivity.EXTRA_DECLINED, false) == true

    // That second case is put to the user once per time the service is found
    // on, not on every resume: a "no" switches the service off, but the
    // setting that says so changes a moment later.
    private var disclosureOffered = false

    // Whether the user opened or closed the setup steps by hand (null: no,
    // they are as renderSetup would have them), and whether setup was done
    // the last time it looked: the user's choice holds until that changes.
    private var setupOpenedByHand: Boolean? = null
    private var setupWasDone: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        disclosureOffered = savedInstanceState?.getBoolean(STATE_DISCLOSURE_OFFERED) ?: false
        if (savedInstanceState?.containsKey(STATE_SETUP_OPENED) == true) {
            setupOpenedByHand = savedInstanceState.getBoolean(STATE_SETUP_OPENED)
            setupWasDone = savedInstanceState.getBoolean(STATE_SETUP_WAS_DONE)
        }
        // Android 15+ lays the activity out edge to edge whether we ask or
        // not (targetSdk 36); ask for the same below that, so every version
        // takes the one code path and looks alike. The theme makes the bars
        // transparent to match.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        // Edge to edge, nothing keeps the content clear of the status bar,
        // the navigation bar or a display cutout unless we inset it
        // ourselves — and adjustResize alone does
        // nothing, so the keyboard would cover the hex field at the bottom
        // with no way to scroll it into view. Pad the scroll container by the
        // bars (and by the IME when it is taller) so content rests and clips
        // inside the safe area and the focused field can scroll above the
        // keyboard.
        val scroll = findViewById<ScrollView>(R.id.root_scroll)
        // Somewhere for focus to land when the hex field clears it on Done —
        // clearFocus() on the window's only focusable bounces right back.
        scroll.isFocusableInTouchMode = true
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            // Padding makes the field reachable, but doesn't move it — and
            // requestRectangleOnScreen can't help, because ScrollView's
            // visibility math ignores its own bottom padding and considers
            // the covered field "already on screen". Scroll the focused
            // field above the keyboard by explicit screen geometry instead.
            if (ime.bottom > 0) {
                v.post {
                    val focus = currentFocus ?: return@post
                    val focusLoc = IntArray(2).also { focus.getLocationOnScreen(it) }
                    val scrollLoc = IntArray(2).also { v.getLocationOnScreen(it) }
                    val focusBottom = focusLoc[1] + focus.height - scrollLoc[1]
                    val visibleBottom = v.height - ime.bottom
                    val margin = dp(16)
                    val delta = focusBottom - visibleBottom + margin
                    if (delta > 0) (v as ScrollView).smoothScrollBy(0, delta)
                }
            }
            insets
        }

        val setupHeader = findViewById<View>(R.id.setup_header)
        setupHeader.setOnClickListener {
            val open = findViewById<View>(R.id.setup_content).visibility != View.VISIBLE
            setupOpenedByHand = open
            showSetupSteps(open)
        }
        setupHeader.readAsButton()

        // The other sections fold too, but only by hand, and stay as left.
        for (fold in folds) {
            findViewById<View>(fold.header).apply {
                readAsButton()
                setOnClickListener {
                    // (From what is shown, like the setup header: a tap always
                    // does something, whatever is stored.)
                    val open = this@MainActivity.findViewById<View>(fold.content).visibility != View.VISIBLE
                    Prefs.setSectionExpanded(this@MainActivity, fold.name, open)
                    showFold(fold, open)
                }
            }
            showFold(fold, Prefs.isSectionExpanded(this, fold.name))
        }

        findViewById<Button>(R.id.btn_assistant_settings).setOnClickListener {
            openFirstAvailable(
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            )
        }
        // (There is no way into the "Voice input" picker itself; it is two
        // taps from here: Speech, then Voice input.)
        findViewById<Button>(R.id.btn_voice_input_settings).setOnClickListener {
            openFirstAvailable(Intent(Settings.ACTION_LOCALE_SETTINGS))
        }
        findViewById<Button>(R.id.btn_accessibility_settings).setOnClickListener {
            if (Prefs.hasAccessibilityConsent(this) && !Prefs.hasTextConsent(this)) {
                disclosureForTextBeforeSettings.launch(
                    Intent(this, DisclosureActivity::class.java).putExtra(DisclosureActivity.EXTRA_UPDATE, true)
                )
            } else if (Prefs.hasAccessibilityConsent(this)) {
                openAccessibilitySettings()
            } else {
                disclosureBeforeSettings.launch(Intent(this, DisclosureActivity::class.java))
            }
        }
        attachSetupHelp(
            findViewById(R.id.help_assistant),
            R.string.help_title_assistant, R.raw.help_assistant, R.string.help_steps_assistant
        )
        attachSetupHelp(
            findViewById(R.id.help_fallback),
            R.string.help_title_fallback, R.raw.help_fallback, R.string.help_steps_fallback
        )
        attachSetupHelp(
            findViewById(R.id.help_tile),
            R.string.help_title_tile, R.raw.help_tile, R.string.help_steps_tile
        )
        attachSetupHelp(
            findViewById(R.id.help_trigger_power),
            R.string.help_title_trigger_power, R.raw.help_trigger_power, R.string.help_steps_trigger_power
        )
        attachSetupHelp(
            findViewById(R.id.help_trigger_corner),
            R.string.help_title_trigger_corner, R.raw.help_trigger_corner, R.string.help_steps_trigger_corner
        )
        attachSetupHelp(
            findViewById(R.id.help_trigger_tile),
            R.string.help_title_trigger_tile, R.raw.help_trigger_tile, R.string.help_steps_trigger_tile
        )
        attachSetupHelp(
            findViewById(R.id.help_trigger_bubble),
            R.string.help_title_trigger_bubble, R.raw.help_trigger_bubble, R.string.help_steps_trigger_bubble
        )

        findViewById<Button>(R.id.btn_test).setOnClickListener {
            val service = AssistInteractionService.instance
            if (service == null) {
                Toast.makeText(this, R.string.error_not_assistant, Toast.LENGTH_LONG).show()
            } else {
                service.launchCaptureSession()
            }
        }

        val addTile = findViewById<Button>(R.id.btn_add_tile)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addTile.setOnClickListener {
                // Refuse at the source like the bubble/snap switches, rather
                // than letting the user place a tile that can only ever bounce
                // them back here.
                if (!fallbackUsable()) {
                    Toast.makeText(
                        this, ScreenshotAccessibilityService.whyNotRunning(this), Toast.LENGTH_LONG
                    ).show()
                } else {
                    requestAddTile()
                }
            }
        } else {
            // Pre-33 the tile can only be placed by hand from the shade's edit
            // screen, which the tile's line under "How to open it" explains.
            addTile.visibility = View.GONE
        }

        findViewById<MaterialSwitch>(R.id.switch_bubble).setOnCheckedChangeListener { view, checked ->
            if (syncingSwitches) return@setOnCheckedChangeListener
            if (checked && refusedWithoutFallback(view)) return@setOnCheckedChangeListener
            ScreenshotAccessibilityService.setBubblePref(this, checked)
            setOpacityRowVisible(checked)
        }

        findViewById<Slider>(R.id.slider_bubble_opacity).apply {
            // Range and step come from the service, which snaps stored values
            // to exactly these.
            valueFrom = Prefs.BUBBLE_OPACITY_MIN.toFloat()
            valueTo = Prefs.BUBBLE_OPACITY_MAX.toFloat()
            stepSize = Prefs.BUBBLE_OPACITY_STEP.toFloat()
            value = valueTo
            setLabelFormatter { getString(R.string.bubble_opacity_value, it.roundToInt()) }
            // While a finger is on the slider the bubble only previews the
            // value; it is saved once, on release (or cancel).
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {
                    opacityTracking = true
                }

                override fun onStopTrackingTouch(slider: Slider) = saveBubbleOpacity()
            })
            addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                if (opacityTracking) {
                    ScreenshotAccessibilityService.instance?.previewBubbleOpacity(value.roundToInt())
                } else {
                    // TalkBack and keyboard adjustments come without a touch
                    // to end: each one is a finished change.
                    ScreenshotAccessibilityService.setBubbleOpacity(this@MainActivity, value.roundToInt())
                }
            }
        }

        findViewById<MaterialSwitch>(R.id.switch_freeform).setOnCheckedChangeListener { _, checked ->
            if (syncingSwitches) return@setOnCheckedChangeListener
            Prefs.setFreeformCrop(this, checked)
        }

        findViewById<MaterialSwitch>(R.id.switch_snap_edges).setOnCheckedChangeListener { _, checked ->
            if (syncingSwitches) return@setOnCheckedChangeListener
            Prefs.setSnapToEdgesEnabled(this, checked)
        }

        findViewById<MaterialSwitch>(R.id.switch_snap).setOnCheckedChangeListener { view, checked ->
            if (syncingSwitches) return@setOnCheckedChangeListener
            if (checked && refusedWithoutFallback(view)) return@setOnCheckedChangeListener
            Prefs.setSnapEnabled(this, checked)
        }

        findViewById<MaterialSwitch>(R.id.switch_capture_more).setOnCheckedChangeListener { view, checked ->
            if (syncingSwitches) return@setOnCheckedChangeListener
            scrollshotButtonsSwitched(view, checked)
        }
        // The text beside that switch is a button of its own: the page with
        // the scrollshot settings, which are worth looking at (and setting)
        // whether the buttons are switched on just now or not.
        findViewById<View>(R.id.btn_scrollshot_settings).apply {
            readAsButton()
            setOnClickListener {
                startActivity(Intent(this@MainActivity, ScrollshotSettingsActivity::class.java))
            }
        }

        findViewById<View>(R.id.btn_save_dir).apply {
            readAsButton()
            setOnClickListener {
                // Opening where the images go now: the folder picked, else
                // Pictures, the one Screenshots is in.
                // (The picker takes a document, not a tree: the tree's own.)
                val start = Prefs.getSaveDir(this@MainActivity)?.let { saved ->
                    runCatching { ShareHelper.treeRoot(Uri.parse(saved)) }.getOrNull()
                } ?: DocumentsContract.buildDocumentUri(ShareHelper.EXTERNAL_STORAGE, "primary:Pictures")
                try {
                    pickSaveDir.launch(start)
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this@MainActivity, R.string.save_dir_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
        findViewById<View>(R.id.btn_save_dir_reset).setOnClickListener {
            Prefs.getSaveDir(this)?.let(::releaseSaveDir)
            Prefs.setSaveDir(this, null)
            renderSaveDir()
        }
        findViewById<MaterialSwitch>(R.id.switch_save_per_app).setOnCheckedChangeListener { _, checked ->
            if (syncingSwitches) return@setOnCheckedChangeListener
            Prefs.setSavePerApp(this, checked)
        }

        findViewById<MaterialSwitch>(R.id.switch_qr).setOnCheckedChangeListener { _, checked ->
            // (Before the guard: the color follows the switch however it
            // came to be where it is.)
            setQrColorRowVisible(checked)
            if (syncingSwitches) return@setOnCheckedChangeListener
            Prefs.setQrDetectEnabled(this, checked)
        }

        setupQrColorField()

        findViewById<MaterialSwitch>(R.id.switch_copy_text).setOnCheckedChangeListener { view, checked ->
            // (Before the guard, as the QR color: the formatting follows the switch.)
            findViewById<View>(R.id.copy_text_markdown_group).visibility = if (checked) View.VISIBLE else View.GONE
            if (syncingSwitches) return@setOnCheckedChangeListener
            copyTextSwitched(view, checked)
        }
        findViewById<MaterialSwitch>(R.id.switch_copy_text_markdown).setOnCheckedChangeListener { _, checked ->
            if (syncingSwitches) return@setOnCheckedChangeListener
            Prefs.setCopyTextMarkdown(this, checked)
        }

        setupSupportButton(findViewById(R.id.btn_support))
        findViewById<Button>(R.id.btn_feedback).setOnClickListener { composeFeedback() }
        findViewById<Button>(R.id.btn_privacy).setOnClickListener { openUrl(R.string.url_privacy) }
        findViewById<Button>(R.id.btn_imprint).setOnClickListener { openUrl(R.string.url_imprint) }
        findViewById<View>(R.id.btn_language).apply {
            readAsButton()
            setOnClickListener { pickLanguage() }
        }
        // (A new pick starts this screen again.)
        findViewById<TextView>(R.id.language_summary).text = languageLabel(Language.picked())
        findViewById<View>(R.id.btn_licenses).apply {
            readAsButton()
            setOnClickListener {
                startActivity(Intent(this@MainActivity, LicensesActivity::class.java))
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_DISCLOSURE_OFFERED, disclosureOffered)
        setupOpenedByHand?.let {
            outState.putBoolean(STATE_SETUP_OPENED, it)
            outState.putBoolean(STATE_SETUP_WAS_DONE, setupWasDone == true)
        }
    }

    // Guards the color field's TextWatcher against programmatic setText
    // (initial render, Done-normalize, focus-loss revert).
    private var syncingColorText = false

    /**
     * Hex field + live swatch for the QR highlight color. Every edit that
     * forms a valid color commits immediately (and recolors the swatch);
     * partial or invalid text simply doesn't commit — the last valid color
     * stays stored. Enter/Done on a valid color normalizes the text to
     * "#RRGGBB", drops focus, and closes the keyboard; on an invalid one it
     * toasts and keeps the field open for fixing. Focus loss reverts the
     * display to whatever is stored.
     */
    private fun setupQrColorField() {
        val input = findViewById<EditText>(R.id.qr_color_input)
        val swatch = findViewById<View>(R.id.qr_color_swatch)
        fun renderSwatch() {
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Prefs.getQrColor(this@MainActivity))
            }
        }
        fun showStored() {
            syncingColorText = true
            input.setText(Prefs.getQrColorHex(this))
            syncingColorText = false
            renderSwatch()
        }
        showStored()

        // Keep the XML LengthFilter; android:digits can't be used for the
        // hex restriction (see the layout comment), so add our own filter —
        // ahead of it: filters run in order, and pasted text has to lose the
        // characters that don't count before it is cut to length, not after
        // (" #FFCA28" would otherwise come out one digit short).
        val hexOnly = InputFilter { source, start, end, _, _, _ ->
            // ('0'..'9', not isDigit(): that one takes the digits of every
            // script, which a hex code doesn't.)
            fun allowed(c: Char) = c == '#' || c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
            if ((start until end).all { allowed(source[it]) }) {
                null
            } else {
                // The others cut out — and the keyboard's composing spans
                // carried over to what is left: they mark the word being
                // typed, and without them the next keystroke adds the word a
                // second time instead of replacing it. (By hand, because the
                // copying constructors skip exactly those: NoCopySpan. And
                // only those: styling pasted along with text has no business
                // here, and a paragraph span set down where the line breaks
                // used to be throws.)
                val kept = StringBuilder()
                // keptBefore[i]: how many kept characters precede source[start + i].
                val keptBefore = IntArray(end - start + 1)
                for (i in start until end) {
                    keptBefore[i - start] = kept.length
                    if (allowed(source[i])) kept.append(source[i])
                }
                keptBefore[end - start] = kept.length
                val filtered = SpannableString(kept)
                if (source is Spanned) {
                    for (span in source.getSpans(start, end, Any::class.java)) {
                        val flags = source.getSpanFlags(span)
                        if (flags and Spanned.SPAN_COMPOSING == 0) continue
                        val from = keptBefore[source.getSpanStart(span).coerceIn(start, end) - start]
                        val to = keptBefore[source.getSpanEnd(span).coerceIn(start, end) - start]
                        if (from < to) filtered.setSpan(span, from, to, flags)
                    }
                }
                filtered
            }
        }
        input.filters = arrayOf(hexOnly) + input.filters

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable) {
                if (syncingColorText) return
                if (Prefs.setQrColorHex(this@MainActivity, s.toString()) != null) {
                    renderSwatch()
                }
            }
        })

        // IME_NULL is what a hardware Enter arrives as — the soft keyboard's
        // Done button sends IME_ACTION_DONE.
        input.setOnEditorActionListener { _, actionId, event ->
            if (event?.action == KeyEvent.ACTION_UP) {
                // A hardware Enter is offered twice, going down and coming
                // up. It was dealt with going down.
                true
            } else if (actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_NULL
            ) {
                val stored = Prefs.setQrColorHex(this, input.text.toString())
                if (stored == null) {
                    Toast.makeText(this, R.string.qr_color_invalid, Toast.LENGTH_SHORT).show()
                } else {
                    showStored()
                    input.clearFocus()
                    getSystemService(InputMethodManager::class.java)
                        .hideSoftInputFromWindow(input.windowToken, 0)
                }
                true
            } else {
                false
            }
        }

        input.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) showStored() }
    }

    override fun onStart() {
        super.onStart()
        // Both setup steps are done in Settings, which may well be open
        // beside this screen (split-screen, a foldable, a desktop window)
        // rather than over it — and then nothing resumes this activity when
        // they change. Watch the settings themselves while visible.
        for (name in WATCHED_SETTINGS) {
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(name), false, setupObserver
            )
        }
    }

    override fun onDestroy() {
        saveDirWorker.shutdownNow()
        super.onDestroy()
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(setupObserver)
        // Leaving mid-drag (rotation, another window taking over) may not end
        // the touch first: keep what the bubble is previewing rather than
        // leave it showing a value the setting doesn't have.
        if (opacityTracking) saveBubbleOpacity()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        // (Its labels follow the language, which may just have been picked;
        // and here Android doesn't limit how often it is published.)
        CaptureShortcut.publish(this)
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        // Coming back from the window beside this one: catch whatever the
        // observer has no way of seeing (the bubble switch, say, after the
        // service was turned on over there).
        if (isTopResumedActivity) updateStatus()
    }

    private fun updateStatus() {
        val roleManager = getSystemService(RoleManager::class.java)
        val isAssistant = roleManager?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true ||
            Settings.Secure.getString(contentResolver, VOICE_INTERACTION_SERVICE)
                ?.contains(packageName) == true
        val fallbackEnabled = ScreenshotAccessibilityService.isListedAsEnabled(this)
        // Android 17 picks a voice input by itself only from the system's
        // own apps. With none set — on a system that has none, GrapheneOS —
        // it drops a third-party assistant at every restart (the role, which
        // Settings shows, stays): the user has to choose one.
        val voiceInputMissing = isAssistant &&
            Settings.Secure.getString(contentResolver, VOICE_RECOGNITION_SERVICE).isNullOrEmpty()

        // Named in the settings, and yet not running: what Android leaves
        // behind after an update that changes what the accessibility service
        // may do (it stops the service for good until the user switches it
        // off and on), and what some devices make of the assistant after a
        // restart. Nothing here can mend it; the user can, once told. Only
        // once it has lasted a moment, though: a service just switched on is
        // bound while this screen comes back.
        val now = SystemClock.uptimeMillis()
        val (assistantStale, assistantSince) = staleAfterGrace(
            isAssistant && AssistInteractionService.instance == null, assistantStaleSince, now
        )
        val (fallbackStale, fallbackSince) = staleAfterGrace(
            fallbackEnabled && ScreenshotAccessibilityService.instance == null, fallbackStaleSince, now
        )
        // (Each on its own clock: one long stale must not make the other,
        // just switched on, stale before its moment is up.)
        if ((assistantSince != 0L && !assistantStale) || (fallbackSince != 0L && !fallbackStale)) {
            window.decorView.postDelayed({ if (!isDestroyed) updateStatus() }, STALE_GRACE_MS + 100)
        }
        assistantStaleSince = assistantSince
        fallbackStaleSince = fallbackSince
        showSetupStatus(isAssistant, assistantStale, fallbackEnabled, fallbackStale, voiceInputMissing)

        if (!fallbackEnabled) {
            disclosureOffered = false
        } else if (!Prefs.hasAccessibilityConsent(this) && !disclosureOffered) {
            disclosureOffered = true
            disclosureForRunningService.launch(Intent(this, DisclosureActivity::class.java))
        } else if (!Prefs.hasTextConsent(this) && !Prefs.wasTextConsentAsked(this) && !disclosureOffered) {
            disclosureOffered = true
            disclosureForText.launch(
                Intent(this, DisclosureActivity::class.java).putExtra(DisclosureActivity.EXTRA_UPDATE, true)
            )
        }

        syncingSwitches = true
        val bubbleEnabled = Prefs.isBubbleEnabled(this)
        findViewById<MaterialSwitch>(R.id.switch_bubble).isChecked = bubbleEnabled
        // Not under the user's finger: this also runs when a watched setting
        // changes, which can be mid-drag.
        if (!opacityTracking) {
            findViewById<Slider>(R.id.slider_bubble_opacity).value =
                Prefs.getBubbleOpacity(this).toFloat()
        }
        setOpacityRowVisible(bubbleEnabled)
        renderTriggersSummary()

        findViewById<MaterialSwitch>(R.id.switch_freeform).isChecked =
            Prefs.isFreeformCrop(this)

        findViewById<MaterialSwitch>(R.id.switch_snap_edges).isChecked = Prefs.isSnapToEdgesEnabled(this)
        findViewById<MaterialSwitch>(R.id.switch_snap).isChecked =
            Prefs.isSnapEnabled(this)

        findViewById<MaterialSwitch>(R.id.switch_capture_more).isChecked =
            Prefs.isCaptureMoreEnabled(this)

        findViewById<MaterialSwitch>(R.id.switch_save_per_app).isChecked = Prefs.isSavePerApp(this)
        renderSaveDir()

        val qr = Prefs.isQrDetectEnabled(this)
        findViewById<MaterialSwitch>(R.id.switch_qr).isChecked = qr
        setQrColorRowVisible(qr)
        val copyText = Prefs.isCopyTextEnabled(this)
        findViewById<MaterialSwitch>(R.id.switch_copy_text).isChecked = copyText
        findViewById<View>(R.id.copy_text_markdown_group).visibility = if (copyText) View.VISIBLE else View.GONE
        findViewById<MaterialSwitch>(R.id.switch_copy_text_markdown).isChecked = Prefs.isCopyTextMarkdown(this)
        syncingSwitches = false
    }

    /** Keep the folder [tree] the user picked for Save, and give up the one
     *  picked before: Android grants an app only so many folders. */
    private fun saveDirPicked(tree: Uri) {
        try {
            contentResolver.takePersistableUriPermission(tree, SAVE_DIR_ACCESS)
        } catch (e: SecurityException) {
            Toast.makeText(this, R.string.save_dir_failed, Toast.LENGTH_LONG).show()
            return
        }
        val before = Prefs.getSaveDir(this)
        Prefs.setSaveDir(this, tree.toString())
        if (before != null && before != tree.toString()) releaseSaveDir(before)
        renderSaveDir()
    }

    private fun releaseSaveDir(tree: String) {
        runCatching { contentResolver.releasePersistableUriPermission(Uri.parse(tree), SAVE_DIR_ACCESS) }
    }

    private fun languageLabel(tag: String?): String =
        tag?.let(Language::name) ?: getString(R.string.language_system)

    /** The app's language, picked from the system's, English and the
     *  translations; a new one restarts the app's screens in it. */
    private fun pickLanguage() {
        val options = Language.options()
        val picked = Language.picked()
        // (None checked for a language picked elsewhere that isn't offered.)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.language)
            .setSingleChoiceItems(options.map(::languageLabel).toTypedArray(), options.indexOf(picked)) { dialog, which ->
                dialog.dismiss()
                if (options[which] != picked) Language.pick(this, options[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Where Save puts images, under its row — and whether it can: a
     *  folder deleted, or its card taken out, is saved around, not into.
     *  That takes asking the folder's provider, which may be slow (a card,
     *  one that goes online): in the background, said when known. */
    private fun renderSaveDir() {
        val tree = Prefs.getSaveDir(this)?.let(Uri::parse)
        val summary = findViewById<TextView>(R.id.save_dir_summary)
        findViewById<View>(R.id.btn_save_dir_reset).visibility = if (tree != null) View.VISIBLE else View.GONE
        val render = ++saveDirRender
        if (tree == null) {
            summary.text = getString(R.string.save_dir_default)
            return
        }
        // Its path at once, where the URI has it, until the provider has said.
        summary.text = ShareHelper.saveDirPath(tree) ?: ""
        if (saveDirWorker.isShutdown) return
        saveDirWorker.execute {
            val name = ShareHelper.describeSaveDir(this, tree)
            val text = when {
                !ShareHelper.isSaveDirUsable(this, tree) ->
                    if (name != null) getString(R.string.save_dir_unusable, name)
                    else getString(R.string.save_dir_unusable_unnamed)
                else -> name ?: tree.toString()
            }
            runOnUiThread { if (render == saveDirRender && !isDestroyed) summary.text = text }
        }
    }

    /** The two setup steps' status lines, and the section's header after
     *  them: done, not done — or set and yet not running (see updateStatus),
     *  which is not done either, and says what to do. */
    internal fun showSetupStatus(
        isAssistant: Boolean, assistantStale: Boolean, fallbackEnabled: Boolean, fallbackStale: Boolean,
        voiceInputMissing: Boolean = false
    ) {
        val assistantDone = isAssistant && !assistantStale && !voiceInputMissing
        showStatus(
            R.id.status_assistant, assistantDone,
            R.string.status_assistant_on,
            when {
                assistantStale -> R.string.status_assistant_stale
                voiceInputMissing -> R.string.status_assistant_no_voice_input
                else -> R.string.status_assistant_off
            }
        )
        findViewById<View>(R.id.voice_input_group).visibility =
            if (voiceInputMissing) View.VISIBLE else View.GONE
        showStatus(
            R.id.status_accessibility, fallbackEnabled && !fallbackStale,
            R.string.status_fallback_on,
            if (fallbackStale) R.string.status_fallback_stale else R.string.status_fallback_off
        )
        renderSetup(assistantDone, fallbackEnabled && !fallbackStale)
    }

    /**
     * The setup section's header and whether its steps show under it.
     *
     * Done — assistant set and fallback on — the steps are so much scrolling
     * past on the way to the settings, and fold away; with anything still to
     * do they are what this screen is for, and show. A tap on the header
     * overrides either, until what is done changes: steps folded away by
     * hand come back by themselves when one of them stops being done.
     */
    internal fun renderSetup(isAssistant: Boolean, fallbackEnabled: Boolean) {
        val done = isAssistant && fallbackEnabled
        if (setupWasDone != done) setupOpenedByHand = null
        setupWasDone = done
        findViewById<TextView>(R.id.setup_summary).text = getString(
            R.string.setup_summary,
            getString(
                if (isAssistant) R.string.setup_summary_assistant_on
                else R.string.setup_summary_assistant_off
            ),
            getString(
                if (fallbackEnabled) R.string.setup_summary_fallback_on
                else R.string.setup_summary_fallback_off
            )
        )
        showSetupSteps(setupOpenedByHand ?: !done)
    }

    /**
     * The switch for the scrollshot buttons was set to [checked]. Switched
     * on — not found on: a rotation sets the switch too — they need the
     * accessibility service, and are refused like the bubble and snapping
     * without it.
     */
    private fun scrollshotButtonsSwitched(switch: CompoundButton, checked: Boolean) {
        val switchedOn = checked && !Prefs.isCaptureMoreEnabled(this)
        if (switchedOn && refusedWithoutFallback(switch)) return
        Prefs.setCaptureMoreEnabled(this, checked)
    }

    /**
     * The Copy text switch was set to [checked]. Switched on — not found
     * on, as above — it is experimental, and the notice says so.
     */
    private fun copyTextSwitched(switch: CompoundButton, checked: Boolean) {
        val switchedOn = checked && !Prefs.isCopyTextEnabled(this)
        // Not on without its notice (a screen on its way out cannot show
        // one).
        if (switchedOn &&
            !ExperimentalNoticeDialog.show(supportFragmentManager, ExperimentalNoticeDialog.Feature.COPY_TEXT)
        ) {
            switch.isChecked = false
            return
        }
        Prefs.setCopyTextEnabled(this, checked)
    }

    /** A switch for something that needs the accessibility service was set
     *  on. Without the service it goes off again, with a word on why: true
     *  then, and there is nothing more to do. */
    private fun refusedWithoutFallback(switch: CompoundButton): Boolean {
        if (fallbackUsable()) return false
        switch.isChecked = false
        Toast.makeText(this, ScreenshotAccessibilityService.whyNotRunning(this), Toast.LENGTH_LONG).show()
        return true
    }

    private fun showSetupSteps(show: Boolean) =
        showSection(R.id.setup_header, R.id.setup_chevron, R.id.setup_content, show)

    private fun showFold(fold: Fold, show: Boolean) {
        showSection(fold.header, fold.chevron, fold.content, show)
        fold.then()
    }

    /** Folded, the header of "How to open it" says what of the section is
     *  a setting and now out of sight: whether the floating button is on.
     *  As its switch has it — where the two differed (switched on, but the
     *  service it needs is off, which Setup's header says) the header would
     *  send the user to a switch that is on already. */
    internal fun renderTriggersSummary(
        bubbleOn: Boolean = Prefs.isBubbleEnabled(this)
    ) {
        val folded = findViewById<View>(R.id.triggers_content).visibility != View.VISIBLE
        findViewById<TextView>(R.id.triggers_summary).apply {
            setText(
                if (bubbleOn) R.string.triggers_summary_bubble_on
                else R.string.triggers_summary_bubble_off
            )
            // (Its room is kept: the chevron stays at the row's end.)
            visibility = if (folded) View.VISIBLE else View.INVISIBLE
        }
    }

    /** A section that folds away under its header, open or folded. */
    private fun showSection(header: Int, chevron: Int, content: Int, show: Boolean) {
        findViewById<View>(content).visibility = if (show) View.VISIBLE else View.GONE
        showExpanded(findViewById(header), findViewById(chevron), show)
    }

    /** The highlight color only means something while codes are looked for. */
    private fun setQrColorRowVisible(visible: Boolean) {
        findViewById<View>(R.id.qr_color_row).visibility =
            if (visible) View.VISIBLE else View.GONE
    }

    /** The opacity slider only means something while the bubble is on. */
    private fun setOpacityRowVisible(visible: Boolean) {
        findViewById<View>(R.id.bubble_opacity_row).visibility =
            if (visible) View.VISIBLE else View.GONE
    }

    /** End a slider drag: store the value the bubble has been previewing. */
    private fun saveBubbleOpacity() {
        opacityTracking = false
        ScreenshotAccessibilityService.setBubbleOpacity(
            this, findViewById<Slider>(R.id.slider_bubble_opacity).value.roundToInt()
        )
    }

    /** A setup step's state line. The ✓/✗ in the text carries the meaning;
     *  the color only makes it scannable among the body text around it. */
    private fun showStatus(viewId: Int, done: Boolean, doneText: Int, pendingText: Int) {
        val view = findViewById<TextView>(viewId)
        view.setText(if (done) doneText else pendingText)
        view.setTextColor(
            MaterialColors.getColor(
                view,
                if (done) com.google.android.material.R.attr.colorPrimary
                else com.google.android.material.R.attr.colorError
            )
        )
    }

    /**
     * Ask the system to show its "add this tile?" prompt. The system silently
     * returns TILE_ALREADY_ADDED without a dialog when the tile is in place,
     * so that case needs its own feedback or the button looks broken.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun requestAddTile() {
        // Nullable like the RoleManager lookup above — absent on form factors
        // and stripped AOSP images with no status bar service.
        val statusBar = getSystemService(StatusBarManager::class.java)
        if (statusBar == null) {
            Toast.makeText(this, R.string.tile_add_failed, Toast.LENGTH_LONG).show()
            return
        }
        statusBar.requestAddTileService(
            ComponentName(this, CaptureTileService::class.java),
            getString(R.string.tile_label),
            Icon.createWithResource(this, R.drawable.ic_app_glyph),
            mainExecutor
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    Toast.makeText(this, R.string.tile_already_added, Toast.LENGTH_SHORT).show()
                // The user saw the dialog and answered (added, or declined /
                // dismissed) — the outcome is on screen already, so stay quiet.
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                // Everything else is a TILE_ADD_REQUEST_ERROR_* (1000+), e.g.
                // a request already in progress from a double-tap. No dialog is
                // shown for those, so without this the button looks dead.
                else -> Toast.makeText(this, R.string.tile_add_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** The accessibility service is running and may be used: the tile, the
     *  bubble, snapping and the scrollshot buttons all need both. */
    private fun fallbackUsable(): Boolean = fallbackCheck()

    /** How [fallbackUsable] finds out. A test, which cannot have the
     *  service running, puts its own answer here. */
    @VisibleForTesting
    internal var fallbackCheck: () -> Boolean = {
        ScreenshotAccessibilityService.whyNotReady(this) == null
    }

    private fun openAccessibilitySettings() =
        openFirstAvailable(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    /** The disclosure was declined. A service that is on anyway holds back
     *  for want of consent (see ScreenshotAccessibilityService), but leaving
     *  it enabled would show a setup step as done that does nothing. */
    private fun turnOffUnconsentedService() {
        val service = ScreenshotAccessibilityService.instance ?: return
        service.disableSelf()
        Toast.makeText(this, R.string.fallback_turned_off, Toast.LENGTH_SHORT).show()
    }

    private fun openFirstAvailable(vararg intents: Intent) {
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
        Toast.makeText(this, R.string.error_no_settings, Toast.LENGTH_SHORT).show()
    }

    // When the assistant, and the service, was first seen named but not
    // running (see updateStatus); 0 while it is not.
    private var assistantStaleSince = 0L
    private var fallbackStaleSince = 0L

    /** A section that folds under its header by hand: kept by [name].
     *  [then]: what changes with it, open or folded. */
    private class Fold(
        val name: String, val header: Int, val chevron: Int, val content: Int, val then: () -> Unit = {},
    )

    private val folds = listOf(
        Fold("triggers", R.id.triggers_header, R.id.triggers_chevron, R.id.triggers_content) {
            renderTriggersSummary()
        },
        Fold("crop", R.id.crop_header, R.id.crop_chevron, R.id.crop_content),
        Fold("extras", R.id.extras_header, R.id.extras_chevron, R.id.extras_content),
        Fold("experimental", R.id.experimental_header, R.id.experimental_chevron, R.id.experimental_content),
        Fold("saving", R.id.saving_header, R.id.saving_chevron, R.id.saving_content),
        Fold("about", R.id.about_header, R.id.about_chevron, R.id.about_content),
    )

    companion object {
        /**
         * Whether a service seen named-but-not-running counts as stale (see
         * updateStatus): only once that has lasted [STALE_GRACE_MS], from
         * [since] (0: not before). Returns the verdict and the new [since].
         */
        internal fun staleAfterGrace(looksStale: Boolean, since: Long, now: Long): Pair<Boolean, Long> {
            if (!looksStale) return false to 0L
            val from = if (since == 0L) now else since
            return (now - from >= STALE_GRACE_MS) to from
        }

        internal const val STALE_GRACE_MS = 1500L

        // Settings.Secure.VOICE_INTERACTION_SERVICE: readable, but hidden
        // from the SDK.
        private const val VOICE_INTERACTION_SERVICE = "voice_interaction_service"

        // Settings.Secure.VOICE_RECOGNITION_SERVICE, likewise.
        private const val VOICE_RECOGNITION_SERVICE = "voice_recognition_service"

        const val STATE_DISCLOSURE_OFFERED = "disclosure_offered"
        const val STATE_SETUP_OPENED = "setup_opened_by_hand"
        const val STATE_SETUP_WAS_DONE = "setup_was_done"

        private const val SAVE_DIR_ACCESS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        val WATCHED_SETTINGS = listOf(
            VOICE_INTERACTION_SERVICE,
            VOICE_RECOGNITION_SERVICE,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        )
    }
}
