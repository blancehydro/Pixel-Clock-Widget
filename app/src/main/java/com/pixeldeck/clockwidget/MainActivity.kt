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
    private var config: ClockWidgetConfig = ClockWidgetConfig()

    private val previewHandler = Handler(Looper.getMainLooper())
    private val previewTicker = object : Runnable {
        override fun run() {
            renderPreview()
            val delay = (1000L - (System.currentTimeMillis() % 1000L)).coerceAtLeast(32L)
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
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            config = config.copy(showBluetooth = true)
            renderPreview()
        } else {
            switchBluetooth.isChecked = false
            config = config.copy(showBluetooth = false)
            Toast.makeText(this, R.string.bt_perm_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private lateinit var previewStage: FrameLayout
    private lateinit var previewClockImage: ImageView
    private lateinit var chipGroupTheme: ChipGroup
    private lateinit var chipDynamic: Chip
    private lateinit var customHexRow: LinearLayout
    private lateinit var customColorSwatch: View
    private lateinit var inputCustomHex: TextInputEditText
    private lateinit var toggleLayoutMode: MaterialButtonToggleGroup
    private lateinit var toggleSecondsStyle: MaterialButtonToggleGroup
    private lateinit var switchPulse: MaterialSwitch
    private lateinit var sliderBgOpacity: Slider
    private lateinit var textOpacityValue: TextView
    private lateinit var sliderTextScale: Slider
    private lateinit var textScaleValue: TextView
    private lateinit var switch24h: MaterialSwitch
    private lateinit var switchDate: MaterialSwitch
    private lateinit var switchWeather: MaterialSwitch
    private lateinit var textWeatherStatus: TextView
    private lateinit var weatherCityRow: LinearLayout
    private lateinit var inputWeatherCity: TextInputEditText
    private lateinit var btnWeatherApply: MaterialButton
    private lateinit var btnWeatherGps: MaterialButton
    private lateinit var switchBluetooth: MaterialSwitch
    private lateinit var switchAlarm: MaterialSwitch
    private lateinit var switchPrayer: MaterialSwitch
    private lateinit var textPrayerStatus: TextView
    private lateinit var switchChime: MaterialSwitch
    private lateinit var checkChimeQuiet: MaterialCheckBox
    private lateinit var btnTestChime: MaterialButton
    private lateinit var toggleTapAction: MaterialButtonToggleGroup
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

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (isConfigureMode()) {
            setResult(
                Activity.RESULT_CANCELED,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            )
            config = WidgetPrefs.loadForWidget(this, appWidgetId)
        } else {
            config = WidgetPrefs.loadDefaults(this)
        }

        bindViews()
        applyConfigToControls()
        setupListeners()
        updateWeatherStatusUi()
        updatePrayerStatusUi()
        updatePreviewStageHeight()
        renderPreview()
        updateActionButtons()

        if (config.showWeather) {
            WeatherRepository.refreshIfStale(this) {
                updateWeatherStatusUi()
                renderPreview()
            }
        }
        if (config.showPrayer) {
            PrayerRepository.refreshIfStale(this) {
                updatePrayerStatusUi()
                renderPreview()
            }
        }
        ClockTickerService.ensureRunning(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newId = intent.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (newId != appWidgetId) {
            appWidgetId = newId
            config = if (isConfigureMode()) {
                WidgetPrefs.loadForWidget(this, appWidgetId)
            } else {
                WidgetPrefs.loadDefaults(this)
            }
            applyConfigToControls()
            updateWeatherStatusUi()
            updatePrayerStatusUi()
            updatePreviewStageHeight()
            renderPreview()
            updateActionButtons()
        }
    }

    override fun onResume() {
        super.onResume()
        updateActionButtons()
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
        previewStage = findViewById(R.id.preview_stage)
        previewClockImage = findViewById(R.id.preview_clock_image)
        chipGroupTheme = findViewById(R.id.chip_group_theme)
        chipDynamic = findViewById(R.id.chip_theme_dynamic)
        customHexRow = findViewById(R.id.custom_hex_row)
        customColorSwatch = findViewById(R.id.custom_color_swatch)
        inputCustomHex = findViewById(R.id.input_custom_hex)
        toggleLayoutMode = findViewById(R.id.toggle_layout_mode)
        toggleSecondsStyle = findViewById(R.id.toggle_seconds_style)
        switchPulse = findViewById(R.id.switch_pulse)
        sliderBgOpacity = findViewById(R.id.slider_bg_opacity)
        textOpacityValue = findViewById(R.id.text_opacity_value)
        sliderTextScale = findViewById(R.id.slider_text_scale)
        textScaleValue = findViewById(R.id.text_scale_value)
        switch24h = findViewById(R.id.switch_24h)
        switchDate = findViewById(R.id.switch_date)
        switchWeather = findViewById(R.id.switch_weather)
        textWeatherStatus = findViewById(R.id.text_weather_status)
        weatherCityRow = findViewById(R.id.weather_city_row)
        inputWeatherCity = findViewById(R.id.input_weather_city)
        btnWeatherApply = findViewById(R.id.btn_weather_apply)
        btnWeatherGps = findViewById(R.id.btn_weather_gps)
        switchBluetooth = findViewById(R.id.switch_bluetooth)
        switchAlarm = findViewById(R.id.switch_alarm)
        switchPrayer = findViewById(R.id.switch_prayer)
        textPrayerStatus = findViewById(R.id.text_prayer_status)
        switchChime = findViewById(R.id.switch_chime)
        checkChimeQuiet = findViewById(R.id.check_chime_quiet)
        btnTestChime = findViewById(R.id.btn_test_chime)
        toggleTapAction = findViewById(R.id.toggle_tap_action)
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

        val snappedOpacity = ((config.bgOpacity / 5f).roundToInt() * 5).coerceIn(0, 100)
        sliderBgOpacity.value = snappedOpacity.toFloat()
        textOpacityValue.text = "${snappedOpacity}%"

        val snappedScale = ((config.textScale / 5f).roundToInt() * 5).coerceIn(70, 100)
        sliderTextScale.value = snappedScale.toFloat()
        textScaleValue.text = "${snappedScale}%"

        switch24h.isChecked = config.use24Hour
        switchDate.isChecked = config.showDate
        switchWeather.isChecked = config.showWeather
        switchBluetooth.isChecked = config.showBluetooth
        switchAlarm.isChecked = config.showAlarm
        switchPrayer.isChecked = config.showPrayer
        updateCityRowVisibility()
        inputWeatherCity.setText(WeatherRepository.getLocation(this).city)

        switchChime.isChecked = config.hourlyChime
        checkChimeQuiet.isChecked = config.chimeQuietNight

        toggleTapAction.check(
            if (config.tapAction == TapAction.OPEN_SETTINGS) R.id.btn_tap_settings
            else R.id.btn_tap_clock
        )
    }

    private fun updateCityRowVisibility() {
        weatherCityRow.visibility = if (config.showWeather || config.showPrayer) View.VISIBLE else View.GONE
    }

    private fun updatePreviewStageHeight() {
        val dp = if (config.layoutMode == ClockLayoutMode.STACKED) 224 else 156
        val px = (dp * resources.displayMetrics.density).roundToInt()
        previewStage.updateLayoutParams { height = px }
    }

    private fun setupListeners() {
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

        sliderBgOpacity.addOnChangeListener { _, value, _ ->
            val v = value.roundToInt().coerceIn(0, 100)
            config = config.copy(bgOpacity = v)
            textOpacityValue.text = "${v}%"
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
            updateCityRowVisibility()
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
            if (checked && !BluetoothBatteryHelper.hasPermission(this) &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                config = config.copy(showBluetooth = checked)
                renderPreview()
            }
        }

        switchAlarm.setOnCheckedChangeListener { _, checked ->
            config = config.copy(showAlarm = checked)
            renderPreview()
        }

        switchPrayer.setOnCheckedChangeListener { _, checked ->
            config = config.copy(showPrayer = checked)
            updateCityRowVisibility()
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

        btnPrimary.setOnClickListener {
            if (isConfigureMode()) {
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
                requestPinWidget()
            }
        }

        btnSecondary.setOnClickListener {
            WidgetPrefs.saveDefaults(this, config)
            val manager = AppWidgetManager.getInstance(this)
            val ids = manager.getAppWidgetIds(
                ComponentName(this, PixelClockWidgetProvider::class.java)
            )
            for (id in ids) {
                WidgetPrefs.saveForWidget(this, id, config)
                PixelClockWidgetProvider.updateWidget(this, manager, id)
            }
            ClockTickerService.ensureRunning(this)
            Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show()
        }
    }

    private fun submitCitySearch() {
        val query = inputWeatherCity.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) return
        textWeatherStatus.setText(R.string.weather_loading)
        btnWeatherApply.isEnabled = false
        WeatherRepository.searchAndApplyCity(this, query) { result ->
            btnWeatherApply.isEnabled = true
            result.onSuccess { data ->
                inputWeatherCity.setText(data.city)
                updateWeatherStatusUi()
                if (config.showPrayer) {
                    PrayerRepository.refreshIfStale(this, force = true) {
                        updatePrayerStatusUi()
                        renderPreview()
                    }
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

        textWeatherStatus.setText(R.string.weather_loading)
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
                    if (config.showPrayer) {
                        PrayerRepository.refreshIfStale(this, force = true) {
                            updatePrayerStatusUi()
                            renderPreview()
                        }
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
        if (!config.showWeather) {
            textWeatherStatus.setText(R.string.opt_weather_sub)
            return
        }
        val cached = WeatherRepository.getCachedWeather(this)
        if (cached != null) {
            textWeatherStatus.text = "${cached.city} · ${cached.tempC}°C — ${cached.labelFr()}"
        } else {
            textWeatherStatus.setText(R.string.weather_loading)
        }
    }

    private fun updatePrayerStatusUi() {
        if (!config.showPrayer) {
            textPrayerStatus.setText(R.string.opt_prayer_sub)
            return
        }
        val next = PrayerRepository.getNextPrayer(this)
        if (next != null) {
            textPrayerStatus.text = "Prochaine : ${next.shortLabel()} (${WeatherRepository.getLocation(this).city})"
        } else {
            textPrayerStatus.setText(R.string.weather_loading)
        }
    }

    private fun renderPreview() {
        val weatherForPreview = if (config.showWeather) {
            WeatherRepository.getCachedWeather(this)
                ?: WeatherData(
                    city = WeatherRepository.getLocation(this).city,
                    tempC = 9,
                    weatherCode = 0,
                    isDay = true,
                    fetchedAtMs = 0L
                )
        } else {
            null
        }

        val btForPreview = if (config.showBluetooth) {
            BluetoothBatteryHelper.getConnectedDeviceBattery(this)
                ?: BluetoothBatteryInfo("Casque", 85)
        } else {
            null
        }

        val alarmForPreview = if (config.showAlarm) {
            NextAlarmHelper.getNextAlarmLabel(this, config.use24Hour) ?: "07:30"
        } else {
            null
        }

        val prayerForPreview = if (config.showPrayer) {
            PrayerRepository.getNextPrayer(this) ?: NextPrayer("Maghrib", "17:12")
        } else {
            null
        }

        val isStacked = config.layoutMode == ClockLayoutMode.STACKED
        val rendered = ClockBitmapRenderer.render(
            context = this,
            config = config,
            widthDp = if (isStacked) 240 else 320,
            heightDp = if (isStacked) 190 else 124,
            snapshot = GlanceSnapshot(
                weather = weatherForPreview,
                bluetooth = btForPreview,
                nextAlarm = alarmForPreview,
                nextPrayer = prayerForPreview
            )
        )
        previewClockImage.setImageBitmap(rendered.bitmap)
    }

    private fun updateActionButtons() {
        if (isConfigureMode()) {
            btnPrimary.setText(R.string.btn_apply_widget)
            btnSecondary.visibility = View.GONE
        } else {
            btnPrimary.setText(R.string.btn_add_widget)
            val manager = AppWidgetManager.getInstance(this)
            val existing = manager.getAppWidgetIds(
                ComponentName(this, PixelClockWidgetProvider::class.java)
            )
            btnSecondary.visibility = if (existing.isNotEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun requestPinWidget() {
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, PixelClockWidgetProvider::class.java)
        if (manager.isRequestPinAppWidgetSupported) {
            manager.requestPinAppWidget(provider, null, null)
            Toast.makeText(this, R.string.toast_pin_requested, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.toast_pin_unsupported, Toast.LENGTH_LONG).show()
        }
    }
}
