package com.deletehorizon.homewidget.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.deletehorizon.homewidget.R
import android.content.ComponentName
import android.view.Gravity
import com.deletehorizon.homewidget.data.ApkIdentityReader
import com.deletehorizon.homewidget.data.AppIcons
import com.deletehorizon.homewidget.data.AppInstaller
import com.deletehorizon.homewidget.data.AppVersionInfo
import com.deletehorizon.homewidget.data.CalendarInfo
import com.deletehorizon.homewidget.data.DashboardClient
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.data.FetchResult
import com.deletehorizon.homewidget.data.GithubUpdateClient
import com.deletehorizon.homewidget.data.InstallForegroundTracker
import com.deletehorizon.homewidget.data.InstallStartResult
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.data.TokenLoadResult
import com.deletehorizon.homewidget.data.TokenStore
import com.deletehorizon.homewidget.data.UpdateCheckResult
import com.deletehorizon.homewidget.data.UpdateDownloadOutcome
import com.deletehorizon.homewidget.data.UpdateDownloader
import com.deletehorizon.homewidget.data.UpdateNotifier
import com.deletehorizon.homewidget.data.UpdateStateStore
import com.deletehorizon.homewidget.pure.AppChoice
import com.deletehorizon.homewidget.pure.AppShortcutLogic
import com.deletehorizon.homewidget.pure.ApkVerifier
import com.deletehorizon.homewidget.pure.AppVersion
import com.deletehorizon.homewidget.pure.CITY_PRESETS
import com.deletehorizon.homewidget.pure.DashboardParser
import com.deletehorizon.homewidget.pure.Placement
import com.deletehorizon.homewidget.pure.TextAlignmentSetting
import com.deletehorizon.homewidget.pure.TextSizeSetting
import com.deletehorizon.homewidget.pure.UpdateStateText
import com.deletehorizon.homewidget.pure.UrlPolicy
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.widget.InstallStatusReceiver
import com.deletehorizon.homewidget.widget.WidgetUpdater
import com.deletehorizon.homewidget.work.WorkScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Settings screen. Doubles as the widget configuration activity
 * (reconfigurable | configuration_optional) and the launcher activity.
 * The saved token is never redisplayed; the field starts empty and only a
 * newly typed value replaces it.
 */
class SettingsActivity : AppCompatActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var calendars: List<CalendarInfo> = emptyList()
    private var selectedShortcuts: MutableList<AppChoice> = mutableListOf()

    /**
     * The stored shortcut list as last read by this screen. Favorites
     * changed elsewhere while settings is open (all-apps long-press)
     * are merged against this baseline instead of being overwritten
     * by the next settings save; preserved across recreation.
     */
    private var savedShortcutsBaseline: List<AppChoice> = emptyList()

    private lateinit var inputBaseUrl: EditText
    private lateinit var inputToken: EditText
    private lateinit var textTokenState: TextView
    private lateinit var textTestResult: TextView
    private lateinit var spinnerLocation: Spinner
    private lateinit var rowManualLocation: View
    private lateinit var inputLat: EditText
    private lateinit var inputLon: EditText
    private lateinit var textCalendarState: TextView
    private lateinit var calendarList: LinearLayout
    private lateinit var checkDate: CheckBox
    private lateinit var checkSchedule: CheckBox
    private lateinit var checkAppShortcuts: CheckBox
    private lateinit var buttonAppAdd: Button
    private lateinit var textAppShortcutEmpty: TextView
    private lateinit var appShortcutList: LinearLayout
    private lateinit var groupPlacement: RadioGroup
    private lateinit var groupAlignment: RadioGroup
    private lateinit var groupTextSize: RadioGroup
    private lateinit var textMarginLabel: TextView
    private lateinit var seekMargin: SeekBar
    private lateinit var textSavedResult: TextView
    private lateinit var settingsScroll: ScrollView
    private lateinit var sectionAppUpdate: View
    private lateinit var textInstalledVersion: TextView
    private lateinit var textUpdateState: TextView
    private lateinit var buttonCheckUpdate: Button
    private lateinit var buttonInstallUpdate: Button
    private lateinit var buttonInstallContinue: Button
    private lateinit var progressUpdate: ProgressBar
    private lateinit var textUpdateProgress: TextView
    private lateinit var textUpdateMessage: TextView
    private lateinit var switchAutoUpdate: Switch

    private var updateJob: Job? = null
    private var updateInProgress: Boolean = false
    private var syncingUpdateSwitch: Boolean = false

    /**
     * Re-renders the update section whenever the persisted update state
     * changes while this screen is resumed (e.g. an install outcome arrives
     * by broadcast). Registered in onResume, removed in onPause. Renders do
     * not loop: renderUpdateSection only writes back (via reconcile) when
     * stale state actually changes, and the follow-up render is a no-op.
     */
    private val updateStateListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            if (!isFinishing && !isDestroyed) {
                renderUpdateSection()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        applyEdgeToEdgeInsets(findViewById(R.id.settings_root))

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED)

        bindViews()
        val prefs = SettingsStore(this).load()
        fillFrom(prefs)
        refreshTokenState(prefs)
        initShortcuts(prefs, savedInstanceState)
        rebuildCalendarList(prefs)

        spinnerLocation.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                rowManualLocation.visibility =
                    if (position == CITY_PRESETS.size) View.VISIBLE else View.GONE
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        seekMargin.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                textMarginLabel.text = "바깥 여백 ${roundMargin(progress)}dp"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        findViewById<Button>(R.id.button_token_clear).setOnClickListener {
            TokenStore(this).clear()
            inputToken.text?.clear()
            refreshTokenState(SettingsStore(this).load())
            textTestResult.text = "저장된 토큰을 삭제했습니다."
        }
        findViewById<Button>(R.id.button_test).setOnClickListener { runConnectionTest() }
        findViewById<Button>(R.id.button_calendar_permission).setOnClickListener {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), REQUEST_CALENDAR)
        }
        findViewById<Button>(R.id.button_save).setOnClickListener { save() }
        buttonAppAdd.setOnClickListener { addSelectedShortcut() }

        // App update section. POST_NOTIFICATIONS is only ever requested from
        // these taps, never at launch.
        renderUpdateSection()
        buttonCheckUpdate.setOnClickListener { checkForUpdate() }
        buttonInstallUpdate.setOnClickListener { startUpdateInstall() }
        buttonInstallContinue.setOnClickListener {
            if (InstallStatusReceiver.launchPendingConfirm(this)) {
                setUpdateMessage("설치 확인을 기다리는 중입니다.")
                renderUpdateSection()
            }
        }
        switchAutoUpdate.setOnCheckedChangeListener { _, isChecked ->
            if (syncingUpdateSwitch) return@setOnCheckedChangeListener
            val store = UpdateStateStore(this)
            store.autoCheckEnabled = isChecked
            if (isChecked) {
                WorkScheduler.scheduleUpdateCheck(this)
                maybeRequestNotificationPermission()
            } else {
                WorkScheduler.cancelUpdateCheck(this)
            }
        }

        if (intent?.getBooleanExtra(UpdateNotifier.EXTRA_OPEN_UPDATE_SECTION, false) == true) {
            scrollToUpdateSection()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(UpdateNotifier.EXTRA_OPEN_UPDATE_SECTION, false)) {
            scrollToUpdateSection()
        }
    }

    private fun scrollToUpdateSection() {
        settingsScroll.post {
            settingsScroll.scrollTo(0, sectionAppUpdate.top)
        }
    }

    override fun onResume() {
        super.onResume()
        InstallForegroundTracker.isInForeground = true
        updateStore().registerChangeListener(updateStateListener)
        refreshShortcutsFromStore()
        renderUpdateSection()
    }

    override fun onPause() {
        updateStore().unregisterChangeListener(updateStateListener)
        InstallForegroundTracker.isInForeground = false
        super.onPause()
    }

    private fun bindViews() {
        inputBaseUrl = findViewById(R.id.input_base_url)
        inputToken = findViewById(R.id.input_token)
        textTokenState = findViewById(R.id.text_token_state)
        textTestResult = findViewById(R.id.text_test_result)
        spinnerLocation = findViewById(R.id.spinner_location)
        rowManualLocation = findViewById(R.id.row_manual_location)
        inputLat = findViewById(R.id.input_lat)
        inputLon = findViewById(R.id.input_lon)
        textCalendarState = findViewById(R.id.text_calendar_state)
        calendarList = findViewById(R.id.calendar_list)
        checkDate = findViewById(R.id.check_date_weather)
        checkSchedule = findViewById(R.id.check_schedule)
        checkAppShortcuts = findViewById(R.id.check_app_shortcuts)
        buttonAppAdd = findViewById(R.id.button_app_add)
        textAppShortcutEmpty = findViewById(R.id.text_app_shortcut_empty)
        appShortcutList = findViewById(R.id.app_shortcut_list)
        groupPlacement = findViewById(R.id.group_placement)
        groupAlignment = findViewById(R.id.group_alignment)
        groupTextSize = findViewById(R.id.group_text_size)
        textMarginLabel = findViewById(R.id.text_margin_label)
        seekMargin = findViewById(R.id.seek_margin)
        textSavedResult = findViewById(R.id.text_saved_result)
        settingsScroll = findViewById(R.id.settings_scroll)
        sectionAppUpdate = findViewById(R.id.section_app_update)
        textInstalledVersion = findViewById(R.id.text_installed_version)
        textUpdateState = findViewById(R.id.text_update_state)
        buttonCheckUpdate = findViewById(R.id.button_check_update)
        buttonInstallUpdate = findViewById(R.id.button_install_update)
        buttonInstallContinue = findViewById(R.id.button_install_continue)
        progressUpdate = findViewById(R.id.progress_update)
        textUpdateProgress = findViewById(R.id.text_update_progress)
        textUpdateMessage = findViewById(R.id.text_update_message)
        switchAutoUpdate = findViewById(R.id.switch_auto_update)
    }

    private fun fillFrom(prefs: WidgetPrefs) {
        inputBaseUrl.setText(prefs.baseUrl)
        checkDate.isChecked = prefs.showDateWeather
        checkSchedule.isChecked = prefs.showSchedule
        checkAppShortcuts.isChecked = prefs.showAppShortcuts
        findViewById<RadioButton>(
            when (prefs.placement) {
                Placement.CENTER_EMPTY -> R.id.radio_placement_center
                Placement.TOP -> R.id.radio_placement_top
                Placement.BOTTOM -> R.id.radio_placement_bottom
            }
        ).isChecked = true
        findViewById<RadioButton>(
            when (prefs.alignment) {
                TextAlignmentSetting.LEFT -> R.id.radio_align_left
                TextAlignmentSetting.RIGHT -> R.id.radio_align_right
            }
        ).isChecked = true
        findViewById<RadioButton>(
            when (prefs.textSize) {
                TextSizeSetting.SMALL -> R.id.radio_text_small
                TextSizeSetting.NORMAL -> R.id.radio_text_normal
                TextSizeSetting.LARGE -> R.id.radio_text_large
            }
        ).isChecked = true
        seekMargin.progress = prefs.marginDp
        textMarginLabel.text = "바깥 여백 ${roundMargin(prefs.marginDp)}dp"

        val labels = CITY_PRESETS.map { it.label } + "직접 입력"
        spinnerLocation.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        val presetIndex = CITY_PRESETS.indexOfFirst {
            kotlin.math.abs(it.latitude - prefs.latitude) < 0.0001 &&
                kotlin.math.abs(it.longitude - prefs.longitude) < 0.0001
        }
        spinnerLocation.setSelection(if (presetIndex >= 0) presetIndex else CITY_PRESETS.size)
        inputLat.setText(String.format(Locale.US, "%.4f", prefs.latitude))
        inputLon.setText(String.format(Locale.US, "%.4f", prefs.longitude))
        rowManualLocation.visibility =
            if (presetIndex >= 0) View.GONE else View.VISIBLE
    }

    private fun refreshTokenState(prefs: WidgetPrefs) {
        textTokenState.text = when (TokenStore(this).load()) {
            is TokenLoadResult.Loaded -> "토큰 저장됨 (새 토큰을 입력하면 교체됩니다)"
            TokenLoadResult.NoToken -> "토큰 없음"
            TokenLoadResult.Unreadable -> TOKEN_UNREADABLE_MESSAGE
        }
        @Suppress("UNUSED_VARIABLE") val unused = prefs
    }

    private fun initShortcuts(prefs: WidgetPrefs, savedInstanceState: Bundle?) {
        // A picker selection made before rotation/process recreation is
        // restored from saved state; otherwise start from the saved prefs.
        val restored = savedInstanceState?.getStringArrayList(KEY_SELECTED_SHORTCUTS_STATE)
        val flats = restored ?: prefs.appShortcutComponents
        selectedShortcuts = flats.mapNotNull { flat ->
            val component = ComponentName.unflattenFromString(flat) ?: return@mapNotNull null
            AppChoice(flat, AppIcons.labelFor(this, component))
        }.toMutableList()
        // The merge baseline is the stored list as last read; it is
        // restored alongside the pending selection so recreation does
        // not forget which stored state the screen started from.
        val restoredBaseline =
            savedInstanceState?.getStringArrayList(KEY_BASELINE_SHORTCUTS_STATE)
        val restoredBaselineLabels =
            savedInstanceState?.getStringArrayList(KEY_BASELINE_LABELS_STATE)
        val baselineFlats = restoredBaseline ?: prefs.appShortcutComponents
        savedShortcutsBaseline = baselineFlats.mapIndexedNotNull { index, flat ->
            val component = ComponentName.unflattenFromString(flat) ?: return@mapIndexedNotNull null
            val label = restoredBaselineLabels?.getOrNull(index)?.takeIf { it.isNotBlank() }
                ?: AppIcons.labelFor(this, component)
            AppChoice(flat, label)
        }
        rebuildShortcutRows()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(
            KEY_SELECTED_SHORTCUTS_STATE,
            ArrayList(selectedShortcuts.map { it.component }),
        )
        outState.putStringArrayList(
            KEY_BASELINE_SHORTCUTS_STATE,
            ArrayList(savedShortcutsBaseline.map { it.component }),
        )
        outState.putStringArrayList(
            KEY_BASELINE_LABELS_STATE,
            ArrayList(savedShortcutsBaseline.map { it.label }),
        )
    }

    /**
     * Re-reads the stored shortcuts and merges changes made elsewhere
     * (all-apps long-press) into the pending selection: external
     * additions append, external removals drop out, and unsaved screen
     * edits are kept. The baseline then advances to what was just read.
     * Called on resume and again right before saving, so a settings
     * save can never silently revert an outside change.
     */
    private fun refreshShortcutsFromStore() {
        if (!::appShortcutList.isInitialized) return
        val stored = SettingsStore(this).load().appShortcutComponents.mapNotNull { flat ->
            val component = ComponentName.unflattenFromString(flat) ?: return@mapNotNull null
            AppChoice(flat, AppIcons.labelFor(this, component))
        }
        val merged = AppShortcutLogic.mergeExternalChanges(
            baseline = savedShortcutsBaseline,
            current = selectedShortcuts,
            stored = stored,
        )
        if (merged.map { it.component } != selectedShortcuts.map { it.component }) {
            selectedShortcuts = merged.toMutableList()
            rebuildShortcutRows()
        }
        savedShortcutsBaseline = stored
    }

    /** "앱 여러 개 고르기": open the all-apps screen in picker mode (search included). */
    private fun addSelectedShortcut() {
        @Suppress("DEPRECATION")
        startActivityForResult(
            AllAppsActivity.pickerIntent(
                this,
                selectedShortcuts.map { it.component },
                selectedShortcuts.map { it.label },
            ),
            REQUEST_PICK_APP,
        )
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK_APP || resultCode != RESULT_OK) return
        // The picker returns the whole selection in order; it replaces
        // the pending shortcuts wholesale (saving still happens only
        // from the settings save button).
        val components = data?.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS)
            ?: return
        val labels = data?.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_LABELS)
            ?: emptyList()
        val seen = mutableSetOf<String>()
        selectedShortcuts = components.mapIndexedNotNull { index, flat ->
            if (!seen.add(flat)) return@mapIndexedNotNull null
            val component = ComponentName.unflattenFromString(flat) ?: return@mapIndexedNotNull null
            val label = labels.getOrNull(index)?.takeIf { it.isNotBlank() }
                ?: AppIcons.labelFor(this, component)
            AppChoice(flat, label)
        }.toMutableList()
        rebuildShortcutRows()
    }

    // Icons already loaded by this screen instance: rebuilding the rows on
    // every move/remove must not re-query the package manager per row, so
    // a long shortcut list stays smooth to reorder and scroll.
    private val shortcutIconCache = mutableMapOf<String, android.graphics.Bitmap?>()

    private fun shortcutIcon(component: ComponentName?, iconPx: Int): android.graphics.Bitmap? {
        if (component == null) return null
        val key = component.flattenToString()
        return shortcutIconCache.getOrPut(key) {
            AppIcons.bitmap(this, component, iconPx)
        }
    }

    private fun rebuildShortcutRows() {
        appShortcutList.removeAllViews()
        textAppShortcutEmpty.visibility =
            if (selectedShortcuts.isEmpty()) View.VISIBLE else View.GONE
        buttonAppAdd.isEnabled = true
        val density = resources.displayMetrics.density
        val iconPx = (40 * density).toInt().coerceAtLeast(1)
        val buttonPx = (48 * density).toInt().coerceAtLeast(1)
        selectedShortcuts.forEachIndexed { index, choice ->
            val component = ComponentName.unflattenFromString(choice.component)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val iconView = android.widget.ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(iconPx, iconPx)
                contentDescription = choice.label
                setImageBitmap(shortcutIcon(component, iconPx))
            }
            val labelView = TextView(this).apply {
                text = choice.label
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            fun rowButton(text: String, description: String, enabled: Boolean, action: () -> Unit): Button =
                Button(this).apply {
                    this.text = text
                    contentDescription = description
                    isEnabled = enabled
                    layoutParams = LinearLayout.LayoutParams(buttonPx, buttonPx)
                    setOnClickListener { action() }
                }
            val upButton = rowButton("↑", "${choice.label} 위로 이동", index > 0) {
                selectedShortcuts =
                    AppShortcutLogic.move(selectedShortcuts, index, -1).toMutableList()
                rebuildShortcutRows()
            }
            val downButton = rowButton("↓", "${choice.label} 아래로 이동", index < selectedShortcuts.lastIndex) {
                selectedShortcuts =
                    AppShortcutLogic.move(selectedShortcuts, index, 1).toMutableList()
                rebuildShortcutRows()
            }
            val removeButton = rowButton("✕", "${choice.label} 제거", true) {
                selectedShortcuts =
                    AppShortcutLogic.removeAt(selectedShortcuts, index).toMutableList()
                rebuildShortcutRows()
            }
            row.addView(iconView)
            row.addView(labelView)
            row.addView(upButton)
            row.addView(downButton)
            row.addView(removeButton)
            appShortcutList.addView(row)
        }
    }

    private fun rebuildCalendarList(prefs: WidgetPrefs) {
        calendarList.removeAllViews()
        if (!DeviceCalendarReader.hasPermission(this)) {
            calendars = emptyList()
            textCalendarState.text = "캘린더 권한이 없습니다. 권한을 요청한 뒤 캘린더를 선택할 수 있습니다."
            return
        }
        calendars = DeviceCalendarReader.listCalendars(this)
        if (calendars.isEmpty()) {
            textCalendarState.text = "선택할 수 있는 캘린더가 없습니다."
            return
        }
        textCalendarState.text =
            "위젯에 표시할 캘린더를 선택하세요. '여행 일정' 캘린더는 서버 피드와 중복되어 기본 선택에서 제외했습니다."
        val selected = if (prefs.calendarsConfigured) prefs.selectedCalendarIds
        else DeviceCalendarReader.defaultCalendarIds(calendars)
        for (cal in calendars) {
            val cb = CheckBox(this).apply {
                text = cal.name.ifBlank { "캘린더 ${cal.id}" }
                tag = cal.id
                isChecked = cal.id in selected
            }
            calendarList.addView(cb)
        }
    }

    private fun updateStore(): UpdateStateStore = UpdateStateStore(this)

    private fun setUpdateMessage(message: String?) {
        updateStore().installMessage = message
        textUpdateMessage.text = message.orEmpty()
    }

    private fun renderUpdateSection() {
        if (!::textInstalledVersion.isInitialized) return
        val store = updateStore()
        val installed = AppVersionInfo.installedVersionName(this)
        store.reconcileWithInstalled(installed)
        textInstalledVersion.text = "현재 버전: ${installed ?: "알 수 없음"}"
        val available = store.availableVersion?.takeIf { AppVersion.isNewer(it, installed) }
        textUpdateState.text = UpdateStateText.resolve(
            availableVersion = available,
            manualCheckFailed = store.lastManualCheckFailed,
            hasCheckedSuccessfully = store.hasCheckedSuccessfully,
        )
        buttonInstallUpdate.visibility =
            if (available != null && !updateInProgress) View.VISIBLE else View.GONE
        buttonCheckUpdate.isEnabled = !updateInProgress
        buttonInstallContinue.visibility =
            if (store.pendingConfirmAvailable &&
                InstallStatusReceiver.pendingConfirmIntent != null
            ) {
                View.VISIBLE
            } else {
                View.GONE
            }
        if (switchAutoUpdate.isChecked != store.autoCheckEnabled) {
            syncingUpdateSwitch = true
            switchAutoUpdate.isChecked = store.autoCheckEnabled
            syncingUpdateSwitch = false
        }
        textUpdateMessage.text = store.installMessage.orEmpty()
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATIONS,
            )
        }
    }

    private fun checkForUpdate() {
        maybeRequestNotificationPermission()
        updateStore().installMessage = null
        updateInProgress = true
        textUpdateState.text = "새 버전 확인 중…"
        buttonCheckUpdate.isEnabled = false
        buttonInstallUpdate.visibility = View.GONE
        updateJob = lifecycleScope.launch {
            val installed = AppVersionInfo.installedVersionName(this@SettingsActivity)
            val client = GithubUpdateClient(
                userAgent = GithubUpdateClient.userAgentFor(installed),
            )
            val result = withContext(Dispatchers.IO) {
                client.fetchLatestRelease(installed)
            }
            val now = System.currentTimeMillis()
            val store = updateStore()
            when (result) {
                is UpdateCheckResult.Available -> {
                    store.saveAvailable(result.release, now)
                    UpdateNotifier.notifyIfNewVersion(
                        this@SettingsActivity,
                        result.release.version,
                    )
                }
                UpdateCheckResult.UpToDate, UpdateCheckResult.NoRelease -> {
                    store.markCheckedUpToDate(now)
                }
                is UpdateCheckResult.Failed -> {
                    store.markManualCheckFailed(now)
                }
            }
            updateInProgress = false
            renderUpdateSection()
        }
    }

    private fun startUpdateInstall() {
        val store = updateStore()
        val installed = AppVersionInfo.installedVersionName(this)
        store.reconcileWithInstalled(installed)
        val candidate = store.knownCandidate()
        if (candidate == null || !AppVersion.isNewer(candidate.version, installed)) {
            checkForUpdate()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            !packageManager.canRequestPackageInstalls()
        ) {
            setUpdateMessage(
                "앱을 업데이트하려면 이 앱의 설치를 허용해야 합니다. " +
                    "다음 설정 화면에서 허용한 뒤 돌아와 다시 눌러 주세요.",
            )
            try {
                startActivity(
                    Intent(
                        AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"),
                    ),
                )
            } catch (_: Exception) {
                // Nothing can be launched; the explanation above stays visible.
            }
            return
        }
        maybeRequestNotificationPermission()
        store.installMessage = null
        updateInProgress = true
        progressUpdate.visibility = View.VISIBLE
        progressUpdate.isIndeterminate = true
        textUpdateProgress.text = "다운로드 중…"
        buttonCheckUpdate.isEnabled = false
        buttonInstallUpdate.visibility = View.GONE

        updateJob = lifecycleScope.launch {
            try {
                val client = GithubUpdateClient(
                    userAgent = GithubUpdateClient.userAgentFor(installed),
                )
                val downloader = UpdateDownloader(client)
                val outcome = withContext(Dispatchers.IO) {
                    downloader.downloadAndVerify(
                        candidate = candidate,
                        cacheDir = cacheDir,
                        onProgress = { downloaded, total ->
                            runOnUiThread {
                                if (total > 0) {
                                    val percent = ((downloaded * 100) / total)
                                        .coerceIn(0, 100).toInt()
                                    progressUpdate.isIndeterminate = false
                                    progressUpdate.progress = percent
                                    textUpdateProgress.text = "다운로드 중… $percent%"
                                } else {
                                    textUpdateProgress.text = "다운로드 중…"
                                }
                            }
                        },
                        isCancelled = { updateJob?.isCancelled == true },
                    )
                }
                when (outcome) {
                    is UpdateDownloadOutcome.Failed -> {
                        setUpdateMessage(UpdateDownloader.messageFor(outcome.reason))
                    }
                    is UpdateDownloadOutcome.Success -> {
                        textUpdateProgress.text = "설치 확인 중…"
                        val refusal = withContext(Dispatchers.IO) {
                            ApkIdentityReader.verifyCandidate(
                                this@SettingsActivity,
                                outcome.file,
                                candidate.version,
                            )
                        }
                        if (refusal != null) {
                            outcome.file.delete()
                            setUpdateMessage(ApkVerifier.messageFor(refusal))
                        } else {
                            val started = withContext(Dispatchers.IO) {
                                AppInstaller.install(this@SettingsActivity, outcome.file)
                            }
                            outcome.file.delete()
                            when (started) {
                                is InstallStartResult.Started -> {
                                    setUpdateMessage("설치 확인을 기다리는 중입니다.")
                                }
                                is InstallStartResult.Failed -> {
                                    setUpdateMessage(started.message)
                                }
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                runCatching { UpdateDownloader.tempFile(cacheDir).delete() }
                throw CancellationException()
            } finally {
                updateInProgress = false
                progressUpdate.visibility = View.GONE
                textUpdateProgress.text = ""
                if (!isFinishing && !isDestroyed) {
                    renderUpdateSection()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CALENDAR) {
            rebuildCalendarList(SettingsStore(this).load())
        } else if (requestCode == REQUEST_NOTIFICATIONS) {
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            if (granted) {
                val store = updateStore()
                val installed = AppVersionInfo.installedVersionName(this)
                val available = store.availableVersion
                    ?.takeIf { AppVersion.isNewer(it, installed) }
                if (available != null) {
                    UpdateNotifier.notifyIfNewVersion(this, available)
                }
            } else {
                // The section still shows any new version; only the
                // notification itself is unavailable.
                setUpdateMessage("알림 권한이 없어 새 버전 알림을 표시하지 않습니다.")
            }
        }
    }

    private fun currentLocation(): Pair<Double, Double>? {
        val pos = spinnerLocation.selectedItemPosition
        if (pos in CITY_PRESETS.indices) {
            val c = CITY_PRESETS[pos]
            return c.latitude to c.longitude
        }
        val lat = inputLat.text?.toString()?.toDoubleOrNull() ?: return null
        val lon = inputLon.text?.toString()?.toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return lat to lon
    }

    private fun runConnectionTest() {
        val rawBase = inputBaseUrl.text?.toString()
        val baseMessage = UrlPolicy.baseUrlMessageForTest(rawBase)
        if (baseMessage != null) {
            textTestResult.text = baseMessage
            return
        }
        val base = UrlPolicy.normalizeBaseUrl(rawBase)
        if (base == null) {
            textTestResult.text = UrlPolicy.INVALID_BASE_URL_MESSAGE
            return
        }
        val loc = currentLocation()
        if (loc == null) {
            textTestResult.text = "위도와 경도를 확인해 주세요."
            return
        }
        val typedToken = inputToken.text?.toString()?.trim().orEmpty()
        val token: String? = if (typedToken.isNotEmpty()) {
            typedToken
        } else {
            when (val stored = TokenStore(this).load()) {
                is TokenLoadResult.Loaded -> stored.token
                TokenLoadResult.NoToken -> null
                TokenLoadResult.Unreadable -> {
                    textTestResult.text = TOKEN_UNREADABLE_MESSAGE
                    return
                }
            }
        }
        if (token.isNullOrBlank()) {
            textTestResult.text = "토큰을 입력해 주세요."
            return
        }
        textTestResult.text = "연결 중…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                DashboardClient.fetch(base, token, loc.first, loc.second)
            }
            textTestResult.text = when (result) {
                is FetchResult.Success -> {
                    val parsed = DashboardParser.parse(result.json)
                    if (parsed != null) "연결 성공" else "연결 성공 · 응답 형식을 확인할 수 없습니다"
                }
                FetchResult.Unauthorized -> "토큰 확인 필요 (401)"
                FetchResult.NotConfigured -> "서버 주소 또는 토큰을 확인해 주세요"
                is FetchResult.HttpError -> "서버 오류 (HTTP ${result.code})"
                is FetchResult.NetworkError -> "네트워크에 연결할 수 없습니다"
            }
        }
    }

    private fun save() {
        val rawBase = inputBaseUrl.text?.toString()
        val typedTokenForSave = inputToken.text?.toString()?.trim().orEmpty()
        // An unreadable stored token still counts as a token: saving other
        // settings with an empty token field must not clear it (and reading
        // it never modifies the stored ciphertext either way).
        val hasEffectiveToken = typedTokenForSave.isNotEmpty() ||
            TokenStore(this).load() != TokenLoadResult.NoToken
        val baseMessage = UrlPolicy.baseUrlMessageForSave(rawBase, hasEffectiveToken)
        if (baseMessage != null) {
            textSavedResult.text = baseMessage
            return
        }
        // Only reachable with an empty address when there is no token at all
        // (calendar-only use); a usable https address normalizes as usual.
        val base = UrlPolicy.normalizeBaseUrl(rawBase) ?: ""
        val loc = currentLocation()
        if (loc == null) {
            textSavedResult.text = "위도와 경도를 확인해 주세요."
            return
        }
        if (typedTokenForSave.isNotEmpty() && !TokenStore(this).save(typedTokenForSave)) {
            // Keep the previously stored token; tell the user instead of crashing.
            textSavedResult.text = "토큰을 저장하지 못했어요. 다시 시도해 주세요."
            return
        }

        val checkedCalendarIds = mutableSetOf<Long>()
        var sawCalendar = false
        for (i in 0 until calendarList.childCount) {
            val child = calendarList.getChildAt(i) as? CheckBox ?: continue
            sawCalendar = true
            if (child.isChecked) (child.tag as? Long)?.let { checkedCalendarIds += it }
        }
        // Last chance to pick up favorites changed elsewhere while this
        // screen was open, so the save below cannot revert them.
        refreshShortcutsFromStore()
        val previous = SettingsStore(this).load()
        val locationLabel = if (spinnerLocation.selectedItemPosition in CITY_PRESETS.indices) {
            CITY_PRESETS[spinnerLocation.selectedItemPosition].label
        } else "직접 입력"
        val prefs = previous.copy(
            baseUrl = base,
            showDateWeather = checkDate.isChecked,
            showSchedule = checkSchedule.isChecked,
            showAppShortcuts = checkAppShortcuts.isChecked,
            appShortcutComponents = selectedShortcuts.map { it.component },
            placement = when (groupPlacement.checkedRadioButtonId) {
                R.id.radio_placement_top -> Placement.TOP
                R.id.radio_placement_bottom -> Placement.BOTTOM
                else -> Placement.CENTER_EMPTY
            },
            alignment = if (groupAlignment.checkedRadioButtonId == R.id.radio_align_right) {
                TextAlignmentSetting.RIGHT
            } else TextAlignmentSetting.LEFT,
            textSize = when (groupTextSize.checkedRadioButtonId) {
                R.id.radio_text_small -> TextSizeSetting.SMALL
                R.id.radio_text_large -> TextSizeSetting.LARGE
                else -> TextSizeSetting.NORMAL
            },
            marginDp = roundMargin(seekMargin.progress),
            latitude = loc.first,
            longitude = loc.second,
            locationLabel = locationLabel,
            selectedCalendarIds = if (sawCalendar) checkedCalendarIds else previous.selectedCalendarIds,
            calendarsConfigured = previous.calendarsConfigured || sawCalendar,
        )
        SettingsStore(this).save(prefs)
        // The store now holds exactly this screen's list: advance the
        // merge baseline to it, so later external-change merges (and
        // saves after recreation) do not resurrect or drop apps based
        // on the stale pre-save baseline. Early returns above never
        // reach this and keep the old baseline.
        savedShortcutsBaseline = selectedShortcuts.toList()
        inputToken.text?.clear()
        refreshTokenState(prefs)
        WidgetUpdater.updateAll(this)
        WorkScheduler.scheduleAll(this)
        WorkScheduler.enqueueImmediate(this)

        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            setResult(RESULT_OK, result)
            finish()
        } else {
            textSavedResult.text = "저장됨"
            Toast.makeText(this, "저장됨", Toast.LENGTH_SHORT).show()
        }
    }

    private fun roundMargin(progress: Int): Int = (progress / 4) * 4

    companion object {
        private const val REQUEST_CALENDAR = 42
        private const val REQUEST_NOTIFICATIONS = 43
        private const val REQUEST_PICK_APP = 44
        private const val KEY_SELECTED_SHORTCUTS_STATE = "selected_shortcuts_state"
        private const val KEY_BASELINE_SHORTCUTS_STATE = "baseline_shortcuts_state"
        private const val KEY_BASELINE_LABELS_STATE = "baseline_labels_state"
        const val TOKEN_UNREADABLE_MESSAGE =
            "저장된 토큰을 읽지 못했어요. 다시 시도해도 같으면 토큰을 다시 입력해 주세요."
    }
}
