package com.pixeldeck.clockwidget

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var editingCounterWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var activeTab: Int = TAB_CLOCK
    private var config: ClockWidgetConfig = ClockWidgetConfig()
    private var counterConfig: CounterConfig = CounterConfig()

    private val previewHandler = Handler(Looper.getMainLooper())
    private val previewTicker = object : Runnable {
        override fun run() {
            renderPreview()
            val delay = if (activeTab == TAB_CLOCK) {
                (1000L - (System.currentTimeMillis() % 1000L)).coerceAtLeast(32L)
            } else {
                5000L
            }
            previewHandler.postDelayed(this, delay)
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            fetchWeatherFromDeviceLocation()
        } else {
            Toast.makeText(this, R.string.weather_loc_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private val btPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val connectOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            grants[Manifest.permission.BLUETOOTH_CONNECT] == true || BluetoothBatteryHelper.hasConnectPermission(this)
        } else true
        if (connectOk) {
            config = config.copy(showBluetooth = true)
            updateBatteryPermissionUi()
            BluetoothBatteryHelper.triggerFastPairBatteryScan(this) { renderPreview() }
            renderPreview()
        } else {
            switchBluetooth.isChecked = false
            config = config.copy(showBluetooth = false)
            updateBatteryPermissionUi()
            Toast.makeText(this, R.string.bt_perm_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private lateinit var packTabScroll: View
    private lateinit var chipGroupPack: ChipGroup
    private lateinit var previewStage: FrameLayout
    private lateinit var previewClockImage: ImageView
    private lateinit var chipGroupTheme: ChipGroup
    private lateinit var chipDynamic: Chip
    private lateinit var customHexRow: LinearLayout
    private lateinit var customColorSwatch: View
    private lateinit var inputCustomHex: TextInputEditText
    private lateinit var sliderBgOpacity: Slider
    private lateinit var textOpacityValue: TextView

    // Section containers
    private lateinit var sectionClock: LinearLayout
    private lateinit var sectionLocation: LinearLayout
    private lateinit var sectionBattery: LinearLayout
    private lateinit var sectionCounter: LinearLayout

    // Clock controls
    private lateinit var toggleLayoutMode: MaterialButtonToggleGroup
    private lateinit var toggleSecondsStyle: MaterialButtonToggleGroup
    private lateinit var switchPulse: MaterialSwitch
    private lateinit var sliderTextScale: Slider
    private lateinit var textScaleValue: TextView
    private lateinit var switch24h: MaterialSwitch
    private lateinit var switchDate: MaterialSwitch
    private lateinit var switchWeather: MaterialSwitch
    private lateinit var textWeatherStatus: TextView
    private lateinit var switchBluetooth: MaterialSwitch
    private lateinit var switchAlarm: MaterialSwitch
    private lateinit var switchPrayer: MaterialSwitch
    private lateinit var textPrayerStatus: TextView
    private lateinit var switchChime: MaterialSwitch
    private lateinit var checkChimeQuiet: MaterialCheckBox
    private lateinit var btnTestChime: MaterialButton
    private lateinit var toggleTapAction: MaterialButtonToggleGroup

    // Location controls
    private lateinit var textLocationSummary: TextView
    private lateinit var inputWeatherCity: TextInputEditText
    private lateinit var btnWeatherApply: MaterialButton
    private lateinit var btnWeatherGps: MaterialButton

    // Battery controls
    private lateinit var textBtPermStatus: TextView
    private lateinit var btnGrantBt: MaterialButton
    private lateinit var btnScanBt: MaterialButton

    // Counter controls
    private lateinit var inputCounterTitle: TextInputEditText
    private lateinit var inputCounterTarget: TextInputEditText
    private lateinit var inputCounterStep: TextInputEditText
    private lateinit var btnCounterMinus: MaterialButton
    private lateinit var btnCounterPlus: MaterialButton
    private lateinit var btnCounterReset: MaterialButton

    // Action buttons
    private lateinit var btnPrimary: MaterialButton
    private lateinit var btnSecondary: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val scroll = findViewById<View>(R.id.main_scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        handleIncomingIntent(intent)
        bindViews()
        applyConfigToControls()
        setupListeners()
        updateTabVisibility()
        updateWeatherStatusUi()
        updatePrayerStatusUi()
        updateBatteryPermissionUi()
        updatePreviewStageHeight()
        renderPreview()
        updateActionButtons()

        WeatherRepository.refreshIfStale(this) {
            updateWeatherStatusUi()
            renderPreview()
        }
        PrayerRepository.refreshIfStale(this) {
            updatePrayerStatusUi()
            renderPreview()
        }
        ClockTickerService.ensureRunning(this)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        appWidgetId = incoming?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        editingCounterWidgetId = incoming?.getIntExtra(
            EXTRA_COUNTER_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        activeTab = incoming?.getIntExtra(EXTRA_INITIAL_TAB, TAB_CLOCK) ?: TAB_CLOCK

        if (isConfigureMode()) {
            activeTab = TAB_CLOCK
            setResult(
                Activity.RESULT_CANCELED,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            )
            config = WidgetPrefs.loadForWidget(this, appWidgetId)
        } else {
            config = WidgetPrefs.loadDefaults(this)
        }

        counterConfig = if (editingCounterWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            CounterPrefs.loadForWidget(this, editingCounterWidgetId)
        } else {
            CounterPrefs.loadDefaults(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        applyConfigToControls()
        updateTabVisibility()
        updateWeatherStatusUi()
        updatePrayerStatusUi()
        updateBatteryPermissionUi()
        updatePreviewStageHeight()
        renderPreview()
        updateActionButtons()
    }

    override fun onResume() {
        super.onResume()
        updateActionButtons()
        updateBatteryPermissionUi()
        previewHandler.removeCallbacks(previewTicker)
        previewHandler.post(previewTicker)
        ClockTickerService.ensureRunning(this)
    }

    override fun onPause() {
        previewHandler.removeCallbacks(previewTicker)
        super.onPause()
    }

    private fun isConfigureMode(): Boolean =
        appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID

    private fun bindViews() {
        packTabScroll = findViewById(R.id.pack_tab_scroll)
        chipGroupPack = findViewById(R.id.chip_group_pack)
        previewStage = findViewById(R.id.preview_stage)
        previewClockImage = findViewById(R.id.preview_clock_image)
        chipGroupTheme = findViewById(R.id.chip_group_theme)
        chipDynamic = findViewById(R.id.chip_theme_dynamic)
        customHexRow = findViewById(R.id.custom_hex_row)
        customColorSwatch = findViewById(R.id.custom_color_swatch)
        inputCustomHex = findViewById(R.id.input_custom_hex)
        sliderBgOpacity = findViewById(R.id.slider_bg_opacity)
        textOpacityValue = findViewById(R.id.text_opacity_value)

        sectionClock = findViewById(R.id.section_clock_container)
        sectionLocation = findViewById(R.id.section_location_container)
        sectionBattery = findViewById(R.id.section_battery_container)
        sectionCounter = findViewById(R.id.section_counter_container)

        toggleLayoutMode = findViewById(R.id.toggle_layout_mode)
        toggleSecondsStyle = findViewById(R.id.toggle_seconds_style)
        switchPulse = findViewById(R.id.switch_pulse)
        sliderTextScale = findViewById(R.id.slider_text_scale)
        textScaleValue = findViewById(R.id.text_scale_value)
        switch24h = findViewById(R.id.switch_24h)
        switchDate = findViewById(R.id.switch_date)
        switchWeather = findViewById(R.id.switch_weather)
        textWeatherStatus = findViewById(R.id.text_weather_status)
        switchBluetooth = findViewById(R.id.switch_bluetooth)
        switchAlarm = findViewById(R.id.switch_alarm)
        switchPrayer = findViewById(R.id.switch_prayer)
        textPrayerStatus = findViewById(R.id.text_prayer_status)
        switchChime = findViewById(R.id.switch_chime)
        checkChimeQuiet = findViewById(R.id.check_chime_quiet)
        btnTestChime = findViewById(R.id.btn_test_chime)
        toggleTapAction = findViewById(R.id.toggle_tap_action)

        textLocationSummary = findViewById(R.id.text_location_summary)
        inputWeatherCity = findViewById(R.id.input_weather_city)
        btnWeatherApply = findViewById(R.id.btn_weather_apply)
        btnWeatherGps = findViewById(R.id.btn_weather_gps)

        textBtPermStatus = findViewById(R.id.text_bt_perm_status)
        btnGrantBt = findViewById(R.id.btn_grant_bt)
        btnScanBt = findViewById(R.id.btn_scan_bt)

        inputCounterTitle = findViewById(R.id.input_counter_title)
        inputCounterTarget = findViewById(R.id.input_counter_target)
        inputCounterStep = findViewById(R.id.input_counter_step)
        btnCounterMinus = findViewById(R.id.btn_counter_minus)
        btnCounterPlus = findViewById(R.id.btn_counter_plus)
        btnCounterReset = findViewById(R.id.btn_counter_reset)

        btnPrimary = findViewById(R.id.btn_primary_action)
        btnSecondary = findViewById(R.id.btn_secondary_action)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            chipDynamic.visibility = View.GONE
            if (config.palette == ThemePalette.DYNAMIC) {
                config = config.copy(palette = ThemePalette.LAVENDER)
            }
        }
    }

    private fun applyConfigToControls() {
        val tabId = when (activeTab) {
            TAB_WEATHER -> R.id.tab_weather
            TAB_BATTERY -> R.id.tab_battery
            TAB_PRAYER -> R.id.tab_prayer
            TAB_COUNTER -> R.id.tab_counter
            else -> R.id.tab_clock
        }
        chipGroupPack.check(tabId)
        packTabScroll.visibility = View.VISIBLE

        val themeChipId = when (config.palette) {
            ThemePalette.LAVENDER -> R.id.chip_theme_lavender
            ThemePalette.LAVENDER_VIVID -> R.id.chip_theme_lavender_vivid
            ThemePalette.BLUE -> R.id.chip_theme_blue
            ThemePalette.GREEN -> R.id.chip_theme_green
            ThemePalette.AMBER -> R.id.chip_theme_amber
            ThemePalette.DYNAMIC -> R.id.chip_theme_dynamic
            ThemePalette.CUSTOM -> R.id.chip_theme_custom
        }
        chipGroupTheme.check(themeChipId)
        customHexRow.visibility = if (config.palette == ThemePalette.CUSTOM) View.VISIBLE else View.GONE
        inputCustomHex.setText(config.customHex)
        customColorSwatch.setBackgroundColor(
            ClockWidgetConfig.parseHexColorOrDefault(config.customHex, Color.parseColor("#D0BCFF"))
        )

        val snappedOpacity = ((config.bgOpacity / 5f).roundToInt() * 5).coerceIn(0, 100)
        sliderBgOpacity.value = snappedOpacity.toFloat()
        textOpacityValue.text = "${snappedOpacity}%"

        toggleLayoutMode.check(
            if (config.layoutMode == ClockLayoutMode.STACKED) R.id.btn_layout_stacked
            else R.id.btn_layout_horizontal
        )

        val secBtn = when (config.secondsStyle) {
            SecondsStyle.HIDDEN -> R.id.btn_sec_hidden
            SecondsStyle.NORMAL -> R.id.btn_sec_normal
            SecondsStyle.COMPACT -> R.id.btn_sec_compact
        }
        toggleSecondsStyle.check(secBtn)

        switchPulse.isChecked = config.pulseColons

        val snappedScale = ((config.textScale / 5f).roundToInt() * 5).coerceIn(70, 100)
        sliderTextScale.value = snappedScale.toFloat()
        textScaleValue.text = "${snappedScale}%"

        switch24h.isChecked = config.use24Hour
        switchDate.isChecked = config.showDate
        switchWeather.isChecked = config.showWeather
        switchBluetooth.isChecked = config.showBluetooth
        switchAlarm.isChecked = config.showAlarm
        switchPrayer.isChecked = config.showPrayer
        inputWeatherCity.setText(WeatherRepository.getLocation(this).city)

        switchChime.isChecked = config.hourlyChime
        checkChimeQuiet.isChecked = config.chimeQuietNight

        toggleTapAction.check(
            if (config.tapAction == TapAction.OPEN_SETTINGS) R.id.btn_tap_settings
            else R.id.btn_tap_clock
        )

        inputCounterTitle.setText(counterConfig.title)
        inputCounterTarget.setText(counterConfig.target.toString())
        inputCounterStep.setText(counterConfig.step.toString())
    }

    private fun updateTabVisibility() {
        sectionClock.visibility = if (activeTab == TAB_CLOCK) View.VISIBLE else View.GONE
        val showLoc = activeTab == TAB_WEATHER ||
            activeTab == TAB_PRAYER ||
            (activeTab == TAB_CLOCK && (config.showWeather || config.showPrayer))
        sectionLocation.visibility = if (showLoc) View.VISIBLE else View.GONE
        sectionBattery.visibility = if (activeTab == TAB_BATTERY) View.VISIBLE else View.GONE
        sectionCounter.visibility = if (activeTab == TAB_COUNTER) View.VISIBLE else View.GONE
    }

    private fun updatePreviewStageHeight() {
        val dp = when (activeTab) {
            TAB_CLOCK -> if (config.layoutMode == ClockLayoutMode.STACKED) 224 else 156
            TAB_WEATHER -> 206
            TAB_BATTERY -> 196
            TAB_PRAYER -> 178
            TAB_COUNTER -> 182
            else -> 156
        }
        val px = (dp * resources.displayMetrics.density).roundToInt()
        previewStage.updateLayoutParams { height = px }
    }

    private fun setupListeners() {
        chipGroupPack.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            activeTab = when (selected) {
                R.id.tab_weather -> TAB_WEATHER
                R.id.tab_battery -> TAB_BATTERY
                R.id.tab_prayer -> TAB_PRAYER
                R.id.tab_counter -> TAB_COUNTER
                else -> TAB_CLOCK
            }
            updateTabVisibility()
            updatePreviewStageHeight()
            updateActionButtons()
            renderPreview()
        }

        chipGroupTheme.setOnCheckedStateChangeListener { _, checkedIds ->
            val selected = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val palette = when (selected) {
                R.id.chip_theme_lavender_vivid -> ThemePalette.LAVENDER_VIVID
                R.id.chip_theme_blue -> ThemePalette.BLUE
                R.id.chip_theme_green -> ThemePalette.GREEN
                R.id.chip_theme_amber -> ThemePalette.AMBER
                R.id.chip_theme_dynamic -> ThemePalette.DYNAMIC
                R.id.chip_theme_custom -> ThemePalette.CUSTOM
                else -> ThemePalette.LAVENDER
            }
            config = config.copy(palette = palette)
            customHexRow.visibility = if (palette == ThemePalette.CUSTOM) View.VISIBLE else View.GONE
            renderPreview()
        }

        inputCustomHex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val raw = s?.toString()?.trim().orEmpty()
                val parsed = ClockWidgetConfig.parseHexColorOrDefault(raw, Int.MIN_VALUE)
                if (parsed != Int.MIN_VALUE) {
                    val normalized = if (raw.startsWith("#")) raw.uppercase(Locale.US) else "#${raw.uppercase(Locale.US)}"
                    config = config.copy(customHex = normalized)
                    customColorSwatch.setBackgroundColor(parsed)
                    renderPreview()
                }
            }
        })

        sliderBgOpacity.addOnChangeListener { _, value, _ ->
            val v = value.roundToInt().coerceIn(0, 100)
            config = config.copy(bgOpacity = v)
            textOpacityValue.text = "${v}%"
            renderPreview()
        }

        toggleLayoutMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val mode = if (checkedId == R.id.btn_layout_stacked) {
                ClockLayoutMode.STACKED
            } else {
                ClockLayoutMode.HORIZONTAL
            }
            config = config.copy(layoutMode = mode)
            updatePreviewStageHeight()
            renderPreview()
        }

        toggleSecondsStyle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val style = when (checkedId) {
                R.id.btn_sec_hidden -> SecondsStyle.HIDDEN
                R.id.btn_sec_compact -> SecondsStyle.COMPACT
                else -> SecondsStyle.NORMAL
            }
            config = config.copy(secondsStyle = style)
            renderPreview()
        }

        switchPulse.setOnCheckedChangeListener { _, checked ->
            config = config.copy(pulseColons = checked)
            renderPreview()
        }

        sliderTextScale.addOnChangeListener { _, value, _ ->
            val v = value.roundToInt().coerceIn(70, 100)
            config = config.copy(textScale = v)
            textScaleValue.text = "${v}%"
            renderPreview()
        }

        switch24h.setOnCheckedChangeListener { _, checked ->
            config = config.copy(use24Hour = checked)
            renderPreview()
        }

        switchDate.setOnCheckedChangeListener { _, checked ->
            config = config.copy(showDate = checked)
            renderPreview()
        }

        switchWeather.setOnCheckedChangeListener { _, checked ->
            config = config.copy(showWeather = checked)
            updateTabVisibility()
            if (checked) {
                WeatherRepository.refreshIfStale(this) {
                    updateWeatherStatusUi()
                    renderPreview()
                }
            }
            updateWeatherStatusUi()
            renderPreview()
        }

        switchBluetooth.setOnCheckedChangeListener { _, checked ->
            if (checked && (!BluetoothBatteryHelper.hasConnectPermission(this) || !BluetoothBatteryHelper.hasScanPermission(this)) &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                btPermissionLauncher.launch(
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                )
            } else {
                config = config.copy(showBluetooth = checked)
                if (checked) BluetoothBatteryHelper.triggerFastPairBatteryScan(this) { renderPreview() }
                renderPreview()
            }
        }

        btnGrantBt.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                btPermissionLauncher.launch(
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                )
            }
        }

        btnScanBt.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (!BluetoothBatteryHelper.hasConnectPermission(this) || !BluetoothBatteryHelper.hasScanPermission(this))
            ) {
                btPermissionLauncher.launch(
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                )
                return@setOnClickListener
            }
            btnScanBt.isEnabled = false
            textBtPermStatus.setText(R.string.bt_scanning)
            BluetoothBatteryHelper.triggerFastPairBatteryScan(this, 6500L) { detail ->
                btnScanBt.isEnabled = true
                updateBatteryPermissionUi()
                renderPreview()
                if (detail != null && detail.hasAnyComponent()) {
                    Toast.makeText(this, detail.summaryLine(), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.bt_scan_not_found, Toast.LENGTH_LONG).show()
                }
            }
        }

        switchAlarm.setOnCheckedChangeListener { _, checked ->
            config = config.copy(showAlarm = checked)
            renderPreview()
        }

        switchPrayer.setOnCheckedChangeListener { _, checked ->
            config = config.copy(showPrayer = checked)
            updateTabVisibility()
            if (checked) {
                PrayerRepository.refreshIfStale(this) {
                    updatePrayerStatusUi()
                    renderPreview()
                }
            }
            updatePrayerStatusUi()
            renderPreview()
        }

        btnWeatherApply.setOnClickListener { submitCitySearch() }
        inputWeatherCity.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                submitCitySearch()
                true
            } else {
                false
            }
        }

        btnWeatherGps.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
            ) {
                fetchWeatherFromDeviceLocation()
            } else {
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }

        switchChime.setOnCheckedChangeListener { _, checked ->
            config = config.copy(hourlyChime = checked)
        }

        checkChimeQuiet.setOnCheckedChangeListener { _, checked ->
            config = config.copy(chimeQuietNight = checked)
        }

        btnTestChime.setOnClickListener {
            HourlyChimePlayer.playTestChime(this)
        }

        toggleTapAction.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val tap = if (checkedId == R.id.btn_tap_settings) {
                TapAction.OPEN_SETTINGS
            } else {
                TapAction.OPEN_CLOCK
            }
            config = config.copy(tapAction = tap)
        }

        // Counter controls
        val counterWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val title = inputCounterTitle.text?.toString()?.trim().orEmpty().ifBlank { "Objectif" }
                val target = inputCounterTarget.text?.toString()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                val step = inputCounterStep.text?.toString()?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                counterConfig = counterConfig.copy(title = title, target = target, step = step)
                persistCounterAndRefresh()
            }
        }
        inputCounterTitle.addTextChangedListener(counterWatcher)
        inputCounterTarget.addTextChangedListener(counterWatcher)
        inputCounterStep.addTextChangedListener(counterWatcher)

        btnCounterMinus.setOnClickListener {
            val next = (counterConfig.count - counterConfig.step.coerceAtLeast(1)).coerceAtLeast(0)
            counterConfig = counterConfig.copy(count = next)
            persistCounterAndRefresh()
        }

        btnCounterPlus.setOnClickListener {
            val next = counterConfig.count + counterConfig.step.coerceAtLeast(1)
            counterConfig = counterConfig.copy(count = next)
            persistCounterAndRefresh()
        }

        btnCounterReset.setOnClickListener {
            counterConfig = counterConfig.copy(count = 0)
            persistCounterAndRefresh()
        }

        btnPrimary.setOnClickListener {
            if (isConfigureMode() && activeTab == TAB_CLOCK) {
                WidgetPrefs.saveForWidget(this, appWidgetId, config)
                WidgetPrefs.saveDefaults(this, config)
                PixelClockWidgetProvider.updateWidget(
                    this,
                    AppWidgetManager.getInstance(this),
                    appWidgetId
                )
                ClockTickerService.ensureRunning(this)
                setResult(
                    Activity.RESULT_OK,
                    Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                )
                finish()
            } else {
                WidgetPrefs.saveDefaults(this, config)
                CounterPrefs.saveDefaults(this, counterConfig)
                requestPinCurrentTabWidget()
            }
        }

        btnSecondary.setOnClickListener {
            WidgetPrefs.saveDefaults(this, config)
            CounterPrefs.saveDefaults(this, counterConfig)
            if (editingCounterWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                CounterPrefs.saveForWidget(this, editingCounterWidgetId, counterConfig)
            }
            val manager = AppWidgetManager.getInstance(this)
            val clockIds = manager.getAppWidgetIds(ComponentName(this, PixelClockWidgetProvider::class.java))
            for (id in clockIds) {
                WidgetPrefs.saveForWidget(this, id, config)
                PixelClockWidgetProvider.updateWidget(this, manager, id)
            }
            WeatherForecastWidgetProvider.updateAllWidgets(this)
            BatteryWidgetProvider.updateAllWidgets(this)
            PrayerTimesWidgetProvider.updateAllWidgets(this)
            CounterWidgetProvider.updateAllWidgets(this)
            ClockTickerService.ensureRunning(this)
            Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show()
        }
    }

    private fun persistCounterAndRefresh() {
        CounterPrefs.saveDefaults(this, counterConfig)
        if (editingCounterWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            CounterPrefs.saveForWidget(this, editingCounterWidgetId, counterConfig)
            CounterWidgetProvider.updateWidget(this, AppWidgetManager.getInstance(this), editingCounterWidgetId)
        }
        renderPreview()
    }

    private fun submitCitySearch() {
        val query = inputWeatherCity.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) return
        textLocationSummary.setText(R.string.weather_loading)
        btnWeatherApply.isEnabled = false
        WeatherRepository.searchAndApplyCity(this, query) { result ->
            btnWeatherApply.isEnabled = true
            result.onSuccess { data ->
                inputWeatherCity.setText(data.city)
                updateWeatherStatusUi()
                PrayerRepository.refreshIfStale(this, force = true) {
                    updatePrayerStatusUi()
                    renderPreview()
                }
                renderPreview()
                Toast.makeText(this, "${data.city} : ${data.tempC}°C", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                updateWeatherStatusUi()
                Toast.makeText(this, err.message ?: "Erreur météo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchWeatherFromDeviceLocation() {
        val lm = getSystemService(LocationManager::class.java)
        val bestLoc: Location? = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
            LocationManager.GPS_PROVIDER
        ).mapNotNull { provider ->
            try {
                lm?.getLastKnownLocation(provider)
            } catch (_: Exception) {
                null
            }
        }.maxByOrNull { it.time }

        if (bestLoc == null) {
            Toast.makeText(this, R.string.weather_loc_unavailable, Toast.LENGTH_SHORT).show()
            return
        }

        textLocationSummary.setText(R.string.weather_loading)
        btnWeatherGps.isEnabled = false

        val lat = bestLoc.latitude
        val lon = bestLoc.longitude
        Thread {
            val label = resolveCityLabel(lat, lon) ?: "Ma position"
            WeatherRepository.applyCoordinates(this, lat, lon, label) { result ->
                btnWeatherGps.isEnabled = true
                result.onSuccess { data ->
                    inputWeatherCity.setText(data.city)
                    updateWeatherStatusUi()
                    PrayerRepository.refreshIfStale(this, force = true) {
                        updatePrayerStatusUi()
                        renderPreview()
                    }
                    renderPreview()
                    Toast.makeText(this, "${data.city} : ${data.tempC}°C", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    updateWeatherStatusUi()
                    Toast.makeText(this, err.message ?: "Erreur météo", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun resolveCityLabel(lat: Double, lon: Double): String? {
        return try {
            val geo = Geocoder(this, Locale.getDefault())
            val list = geo.getFromLocation(lat, lon, 1)
            val addr = list?.firstOrNull()
            addr?.locality ?: addr?.subAdminArea ?: addr?.adminArea
        } catch (_: Exception) {
            null
        }
    }

    private fun updateWeatherStatusUi() {
        val cached = WeatherRepository.getCachedWeather(this)
        if (cached != null) {
            val summary = "${cached.city} · ${cached.tempC}°C — ${cached.labelFr()}"
            textLocationSummary.text = summary
            if (config.showWeather) {
                textWeatherStatus.text = summary
            } else {
                textWeatherStatus.setText(R.string.opt_weather_sub)
            }
        } else {
            textLocationSummary.text = WeatherRepository.getLocation(this).city
            if (config.showWeather) {
                textWeatherStatus.setText(R.string.weather_loading)
            } else {
                textWeatherStatus.setText(R.string.opt_weather_sub)
            }
        }
    }

    private fun updatePrayerStatusUi() {
        val next = PrayerRepository.getNextPrayer(this)
        if (config.showPrayer) {
            if (next != null) {
                textPrayerStatus.text = "Prochaine : ${next.shortLabel()} (${WeatherRepository.getLocation(this).city})"
            } else {
                textPrayerStatus.setText(R.string.weather_loading)
            }
        } else {
            textPrayerStatus.setText(R.string.opt_prayer_sub)
        }
    }

    private fun updateBatteryPermissionUi() {
        val granted = BluetoothBatteryHelper.hasConnectPermission(this) && BluetoothBatteryHelper.hasScanPermission(this)
        if (granted) {
            textBtPermStatus.setText(R.string.bt_granted_status)
            btnGrantBt.visibility = View.GONE
            btnScanBt.visibility = View.VISIBLE
        } else {
            textBtPermStatus.setText(R.string.bt_needed_status)
            btnGrantBt.visibility = View.VISIBLE
            btnScanBt.visibility = View.GONE
        }
    }

    private fun renderPreview() {
        val city = WeatherRepository.getLocation(this).city
        val bmp = when (activeTab) {
            TAB_WEATHER -> {
                val w = WeatherRepository.getCachedWeather(this)?.takeIf { it.daily.isNotEmpty() }
                    ?: WeatherData.samplePreview(city)
                PackWidgetRenderer.renderWeather5Day(this, config, w, 320, 174)
            }
            TAB_BATTERY -> {
                val phone = PhoneBatteryHelper.getPhoneBattery(this)
                val bt = BluetoothBatteryHelper.getConnectedDeviceBattery(this)
                    ?: BluetoothBatteryInfo(
                        name = "Écouteurs Bluetooth",
                        batteryPercent = 95,
                        details = EarbudDetailBattery(leftPercent = 95, rightPercent = 90, casePercent = 80)
                    )
                PackWidgetRenderer.renderBattery(this, config, phone, bt, 320, 164)
            }
            TAB_PRAYER -> {
                val sched = PrayerRepository.getCachedSchedule(this)
                    ?: PrayerSchedule.samplePreview(city)
                PackWidgetRenderer.renderPrayerTimes(this, config, sched, 320, 146)
            }
            TAB_COUNTER -> {
                PackWidgetRenderer.renderCounter(this, config, counterConfig, 240, 150)
            }
            else -> {
                val weatherForPreview = if (config.showWeather) {
                    WeatherRepository.getCachedWeather(this) ?: WeatherData.samplePreview(city)
                } else null
                val btForPreview = if (config.showBluetooth) {
                    BluetoothBatteryHelper.getConnectedDeviceBattery(this)
                        ?: BluetoothBatteryInfo("Casque", 85)
                } else null
                val alarmForPreview = if (config.showAlarm) {
                    NextAlarmHelper.getNextAlarmLabel(this, config.use24Hour) ?: "07:30"
                } else null
                val prayerForPreview = if (config.showPrayer) {
                    PrayerRepository.getNextPrayer(this) ?: NextPrayer("Maghrib", "17:04")
                } else null
                val isStacked = config.layoutMode == ClockLayoutMode.STACKED
                ClockBitmapRenderer.render(
                    context = this,
                    config = config,
                    widthDp = if (isStacked) 240 else 320,
                    heightDp = if (isStacked) 190 else 124,
                    snapshot = GlanceSnapshot(
                        weather = weatherForPreview,
                        bluetooth = btForPreview,
                        nextAlarm = alarmForPreview,
                        nextPrayer = prayerForPreview
                    ),
                    respectPowerSave = false
                ).bitmap
            }
        }
        previewClockImage.setImageBitmap(bmp)
    }

    private fun updateActionButtons() {
        if (isConfigureMode() && activeTab == TAB_CLOCK) {
            btnPrimary.setText(R.string.btn_apply_widget)
            btnSecondary.visibility = View.VISIBLE
            return
        }

        val primaryTextRes = when (activeTab) {
            TAB_WEATHER -> R.string.btn_add_weather
            TAB_BATTERY -> R.string.btn_add_battery
            TAB_PRAYER -> R.string.btn_add_prayer
            TAB_COUNTER -> R.string.btn_add_counter
            else -> R.string.btn_add_clock
        }
        btnPrimary.setText(primaryTextRes)

        val manager = AppWidgetManager.getInstance(this)
        val hasAnyPlaced = listOf(
            PixelClockWidgetProvider::class.java,
            WeatherForecastWidgetProvider::class.java,
            BatteryWidgetProvider::class.java,
            PrayerTimesWidgetProvider::class.java,
            CounterWidgetProvider::class.java
        ).any { manager.getAppWidgetIds(ComponentName(this, it)).isNotEmpty() }

        btnSecondary.visibility = if (hasAnyPlaced) View.VISIBLE else View.GONE
    }

    private fun requestPinCurrentTabWidget() {
        val manager = AppWidgetManager.getInstance(this)
        val cls = when (activeTab) {
            TAB_WEATHER -> WeatherForecastWidgetProvider::class.java
            TAB_BATTERY -> BatteryWidgetProvider::class.java
            TAB_PRAYER -> PrayerTimesWidgetProvider::class.java
            TAB_COUNTER -> CounterWidgetProvider::class.java
            else -> PixelClockWidgetProvider::class.java
        }
        val provider = ComponentName(this, cls)
        if (manager.isRequestPinAppWidgetSupported) {
            manager.requestPinAppWidget(provider, null, null)
            Toast.makeText(this, R.string.toast_pin_requested, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.toast_pin_unsupported, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
        const val EXTRA_COUNTER_WIDGET_ID = "extra_counter_widget_id"

        const val TAB_CLOCK = 0
        const val TAB_WEATHER = 1
        const val TAB_BATTERY = 2
        const val TAB_PRAYER = 3
        const val TAB_COUNTER = 4
    }
}
