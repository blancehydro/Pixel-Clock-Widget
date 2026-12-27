package com.pixeldeck.clockwidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class GlanceSnapshot(
    val weather: WeatherData? = null,
    val bluetooth: BluetoothBatteryInfo? = null,
    val nextAlarm: String? = null,
    val nextPrayer: NextPrayer? = null
)

data class RenderedClock(
    val bitmap: Bitmap,
    val hasGlanceRow: Boolean
)

private data class GlanceChip(
    val iconRes: Int?,
    val text: String
)

object ClockBitmapRenderer {

    private var cachedClockTypeface: Typeface? = null
    private var cachedDateTypeface: Typeface? = null

    private fun clockTypeface(context: Context): Typeface {
        return cachedClockTypeface ?: (ResourcesCompat.getFont(context, R.font.outfit_clock)
            ?: Typeface.DEFAULT_BOLD).also { cachedClockTypeface = it }
    }

    private fun dateTypeface(context: Context): Typeface {
        return cachedDateTypeface ?: (ResourcesCompat.getFont(context, R.font.outfit_medium)
            ?: Typeface.DEFAULT).also { cachedDateTypeface = it }
    }

    fun collectGlance(context: Context, config: ClockWidgetConfig, now: Date = Date()): GlanceSnapshot {
        return GlanceSnapshot(
            weather = if (config.showWeather) WeatherRepository.getCachedWeather(context) else null,
            bluetooth = if (config.showBluetooth) BluetoothBatteryHelper.getConnectedDeviceBattery(context) else null,
            nextAlarm = if (config.showAlarm) NextAlarmHelper.getNextAlarmLabel(context, config.use24Hour) else null,
            nextPrayer = if (config.showPrayer) PrayerRepository.getNextPrayer(context, now) else null
        )
    }

    fun render(
        context: Context,
        config: ClockWidgetConfig,
        widthDp: Int,
        heightDp: Int,
        now: Date = Date(),
        snapshot: GlanceSnapshot = collectGlance(context, config, now)
    ): RenderedClock {
        val density = context.resources.displayMetrics.density
        val scale = density.coerceIn(2.0f, 3.0f)

        val safeW = widthDp.coerceIn(130, 460)
        val safeH = heightDp.coerceIn(48, 320)

        var bmpW = (safeW * scale).roundToInt()
        var bmpH = (safeH * scale).roundToInt()

        val maxPixels = 380_000
        if (bmpW * bmpH > maxPixels) {
            val shrink = kotlin.math.sqrt(maxPixels.toDouble() / (bmpW * bmpH).toDouble())
            bmpW = max(120, (bmpW * shrink).roundToInt())
            bmpH = max(48, (bmpH * shrink).roundToInt())
        }

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val resolved = config.resolvePalette(context)
        val isTransparent = config.bgOpacity <= 0
        val needsShadow = config.bgOpacity < 25

        // Draw smooth rounded background (0%..100% opacity)
        if (!isTransparent) {
            val cornerR = min(24f * scale, min(bmpW, bmpH) * 0.28f)
            val rect = RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat())
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = config.resolvedBgColor(context)
            }
            canvas.drawRoundRect(rect, cornerR, cornerR, bgPaint)

            if (config.bgOpacity in 1..95) {
                val strokeW = max(1f, scale * 0.9f)
                val inset = strokeW / 2f
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    color = Color.argb(
                        40,
                        Color.red(resolved.digitColor),
                        Color.green(resolved.digitColor),
                        Color.blue(resolved.digitColor)
                    )
                }
                canvas.drawRoundRect(
                    RectF(inset, inset, bmpW - inset, bmpH - inset),
                    max(0f, cornerR - inset),
                    max(0f, cornerR - inset),
                    strokePaint
                )
            }
        }

        val cal = Calendar.getInstance().apply { time = now }
        val second = cal.get(Calendar.SECOND)

        val colonAlpha = if (config.pulseColons) {
            if (second % 2 == 0) 218 else 84
        } else {
            184
        }
        val effectiveColonColor = Color.argb(
            colonAlpha,
            Color.red(resolved.digitColor),
            Color.green(resolved.digitColor),
            Color.blue(resolved.digitColor)
        )

        val secondaryDigitColor = Color.argb(
            188,
            Color.red(resolved.digitColor),
            Color.green(resolved.digitColor),
            Color.blue(resolved.digitColor)
        )

        // Build modular At-a-Glance chips
        val extraCount = listOfNotNull(
            snapshot.weather,
            snapshot.bluetooth,
            snapshot.nextAlarm,
            snapshot.nextPrayer
        ).size

        val chips = mutableListOf<GlanceChip>()
        if (config.showDate) {
            val locale = Locale.getDefault()
            val datePattern = if (extraCount >= 2 || config.layoutMode == ClockLayoutMode.STACKED) {
                "EEE d MMM"
            } else {
                "EEEE d MMMM"
            }
            val rawDate = SimpleDateFormat(datePattern, locale).format(now)
            val capDate = rawDate.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(locale) else it.toString()
            }
            chips.add(GlanceChip(null, capDate))
        }
        snapshot.weather?.let { w ->
            chips.add(GlanceChip(w.iconRes(), "${w.tempC}°C"))
        }
        snapshot.bluetooth?.let { bt ->
            chips.add(GlanceChip(R.drawable.ic_glance_headphones, "${bt.batteryPercent}%"))
        }
        snapshot.nextAlarm?.let { alarm ->
            chips.add(GlanceChip(R.drawable.ic_glance_alarm, alarm))
        }
        snapshot.nextPrayer?.let { prayer ->
            chips.add(GlanceChip(R.drawable.ic_glance_mosque, prayer.shortLabel()))
        }

        val hasGlanceRow = chips.isNotEmpty()

        val scaleFactor = config.textScale.coerceIn(70, 100) / 100f
        val basePadX = bmpW * (if (isTransparent) 0.03f else 0.06f)
        val basePadY = bmpH * (if (isTransparent) 0.05f else 0.11f)
        val availW = max(10f, (bmpW - 2f * basePadX) * scaleFactor)
        val availH = max(10f, (bmpH - 2f * basePadY) * scaleFactor)

        val digitPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = clockTypeface(context)
            color = resolved.digitColor
            fontFeatureSettings = "tnum"
        }
        val colonPaint = TextPaint(digitPaint).apply { color = effectiveColonColor }
        val compactSecPaint = TextPaint(digitPaint).apply { color = secondaryDigitColor }

        if (needsShadow) {
            val shadowRadius = max(3f, bmpH * 0.042f)
            val shadowDy = max(1f, bmpH * 0.014f)
            val shadowColor = Color.argb(125, 0, 0, 0)
            digitPaint.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
            colonPaint.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
            compactSecPaint.setShadowLayer(shadowRadius * 0.8f, 0f, shadowDy, shadowColor)
        }

        val glanceRatio = if (config.layoutMode == ClockLayoutMode.STACKED) 0.17f else 0.22f
        val gapRatio = if (config.layoutMode == ClockLayoutMode.STACKED) 0.06f else 0.08f
        val clockBoxH = if (hasGlanceRow) availH * (1f - glanceRatio - gapRatio) else availH
        val glanceBoxH = if (hasGlanceRow) availH * glanceRatio else 0f
        val gapH = if (hasGlanceRow) availH * gapRatio else 0f

        val hourPattern = if (config.use24Hour) "HH" else "hh"
        val hh = SimpleDateFormat(hourPattern, Locale.getDefault()).format(now)
        val mm = SimpleDateFormat("mm", Locale.getDefault()).format(now)
        val ss = SimpleDateFormat("ss", Locale.getDefault()).format(now)

        // Pre-measure Glance row height so clock + glance are dead-centered vertically as a single block
        val glanceMetrics = if (hasGlanceRow) {
            measureGlanceRow(
                context = context,
                chips = chips,
                availW = availW,
                maxTextSize = min(glanceBoxH * 1.02f, bmpW * 0.055f).coerceAtLeast(11f * scale * 0.52f),
                resolved = resolved,
                needsShadow = needsShadow,
                bmpH = bmpH
            )
        } else {
            null
        }

        val actualGlanceH = glanceMetrics?.rowHeight ?: 0f

        if (config.layoutMode == ClockLayoutMode.STACKED) {
            drawStackedClock(
                canvas = canvas,
                bmpW = bmpW,
                bmpH = bmpH,
                availW = availW,
                clockBoxH = clockBoxH,
                gapH = gapH,
                glanceH = actualGlanceH,
                hh = hh,
                mm = mm,
                ss = ss,
                secondsStyle = config.secondsStyle,
                digitPaint = digitPaint,
                compactSecPaint = compactSecPaint,
                glanceMetrics = glanceMetrics,
                context = context,
                resolved = resolved,
                needsShadow = needsShadow
            )
        } else {
            drawHorizontalClock(
                canvas = canvas,
                bmpW = bmpW,
                bmpH = bmpH,
                availW = availW,
                clockBoxH = clockBoxH,
                gapH = gapH,
                glanceH = actualGlanceH,
                hh = hh,
                mm = mm,
                ss = ss,
                secondsStyle = config.secondsStyle,
                digitPaint = digitPaint,
                colonPaint = colonPaint,
                compactSecPaint = compactSecPaint,
                glanceMetrics = glanceMetrics,
                context = context,
                resolved = resolved,
                needsShadow = needsShadow
            )
        }

        return RenderedClock(bitmap = bitmap, hasGlanceRow = hasGlanceRow)
    }

    private fun drawHorizontalClock(
        canvas: Canvas,
        bmpW: Int,
        bmpH: Int,
        availW: Float,
        clockBoxH: Float,
        gapH: Float,
        glanceH: Float,
        hh: String,
        mm: String,
        ss: String,
        secondsStyle: SecondsStyle,
        digitPaint: TextPaint,
        colonPaint: TextPaint,
        compactSecPaint: TextPaint,
        glanceMetrics: GlanceRowMetrics?,
        context: Context,
        resolved: ResolvedPalette,
        needsShadow: Boolean
    ) {
        val testSize = 100f
        digitPaint.textSize = testSize
        val bounds100 = Rect()
        digitPaint.getTextBounds("8", 0, 1, bounds100)
        val refH100 = max(1f, bounds100.height().toFloat())

        val compactRatio = 0.50f
        val compactGapRatio = 0.10f

        val refW100 = when (secondsStyle) {
            SecondsStyle.NORMAL -> measureTrackedWidth("88:88:88", digitPaint, -0.02f * testSize)
            SecondsStyle.HIDDEN -> measureTrackedWidth("88:88", digitPaint, -0.02f * testSize)
            SecondsStyle.COMPACT -> {
                val mainW = measureTrackedWidth("88:88", digitPaint, -0.02f * testSize)
                compactSecPaint.textSize = testSize * compactRatio
                val secW = measureTrackedWidth("88", compactSecPaint, -0.02f * testSize * compactRatio)
                mainW + testSize * compactGapRatio + secW
            }
        }

        val finalSize = min(
            testSize * (availW / max(1f, refW100)),
            testSize * (clockBoxH / refH100)
        ).coerceAtLeast(16f)

        digitPaint.textSize = finalSize
        colonPaint.textSize = finalSize
        val tracking = -0.02f * finalSize

        val digitBounds = Rect()
        digitPaint.getTextBounds("8", 0, 1, digitBounds)
        val glyphH = digitBounds.height().toFloat()

        val totalBlockH = if (glanceMetrics != null) glyphH + gapH + glanceH else glyphH
        val blockTop = (bmpH - totalBlockH) / 2f
        val baseline = blockTop - digitBounds.top

        when (secondsStyle) {
            SecondsStyle.NORMAL, SecondsStyle.HIDDEN -> {
                val str = if (secondsStyle == SecondsStyle.NORMAL) "$hh:$mm:$ss" else "$hh:$mm"
                val totalW = measureTrackedWidth(str, digitPaint, tracking)
                var x = (bmpW - totalW) / 2f
                for (i in str.indices) {
                    val ch = str[i].toString()
                    val p = if (str[i] == ':') colonPaint else digitPaint
                    canvas.drawText(ch, x, baseline, p)
                    x += digitPaint.measureText(ch) + tracking
                }
            }
            SecondsStyle.COMPACT -> {
                val mainStr = "$hh:$mm"
                val secSize = finalSize * compactRatio
                compactSecPaint.textSize = secSize
                val secTracking = -0.02f * secSize
                val gapPx = finalSize * compactGapRatio

                val mainW = measureTrackedWidth(mainStr, digitPaint, tracking)
                val secW = measureTrackedWidth(ss, compactSecPaint, secTracking)
                val totalW = mainW + gapPx + secW

                var x = (bmpW - totalW) / 2f
                for (i in mainStr.indices) {
                    val ch = mainStr[i].toString()
                    val p = if (mainStr[i] == ':') colonPaint else digitPaint
                    canvas.drawText(ch, x, baseline, p)
                    x += digitPaint.measureText(ch) + tracking
                }
                x += gapPx
                for (i in ss.indices) {
                    val ch = ss[i].toString()
                    canvas.drawText(ch, x, baseline, compactSecPaint)
                    x += compactSecPaint.measureText(ch) + secTracking
                }
            }
        }

        if (glanceMetrics != null) {
            drawGlanceRow(
                canvas = canvas,
                bmpW = bmpW,
                bmpH = bmpH,
                rowTop = blockTop + glyphH + gapH,
                metrics = glanceMetrics,
                context = context,
                resolved = resolved,
                needsShadow = needsShadow
            )
        }
    }

    private fun drawStackedClock(
        canvas: Canvas,
        bmpW: Int,
        bmpH: Int,
        availW: Float,
        clockBoxH: Float,
        gapH: Float,
        glanceH: Float,
        hh: String,
        mm: String,
        ss: String,
        secondsStyle: SecondsStyle,
        digitPaint: TextPaint,
        compactSecPaint: TextPaint,
        glanceMetrics: GlanceRowMetrics?,
        context: Context,
        resolved: ResolvedPalette,
        needsShadow: Boolean
    ) {
        val testSize = 100f
        digitPaint.textSize = testSize
        val b100 = Rect()
        digitPaint.getTextBounds("8", 0, 1, b100)
        val singleH100 = max(1f, b100.height().toFloat())
        val lineGapRatio = 0.14f
        val totalH100 = singleH100 * (2f + lineGapRatio)

        val secRatio = 0.34f
        val secGapRatio = 0.10f
        val mainW100 = measureTrackedWidth("88", digitPaint, -0.02f * testSize)
        val totalW100 = if (secondsStyle != SecondsStyle.HIDDEN) {
            compactSecPaint.textSize = testSize * secRatio
            mainW100 + testSize * secGapRatio + measureTrackedWidth("88", compactSecPaint, -0.02f * testSize * secRatio)
        } else {
            mainW100
        }

        val finalSize = min(
            testSize * (availW / max(1f, totalW100)),
            testSize * (clockBoxH / totalH100)
        ).coerceAtLeast(16f)

        digitPaint.textSize = finalSize
        val tracking = -0.02f * finalSize
        val digitBounds = Rect()
        digitPaint.getTextBounds("8", 0, 1, digitBounds)
        val lineH = digitBounds.height().toFloat()
        val lineGap = lineH * lineGapRatio
        val clockTotalH = lineH * 2f + lineGap

        val totalBlockH = if (glanceMetrics != null) clockTotalH + gapH + glanceH else clockTotalH
        val blockTop = (bmpH - totalBlockH) / 2f

        val hhW = measureTrackedWidth(hh, digitPaint, tracking)
        val mmW = measureTrackedWidth(mm, digitPaint, tracking)

        // Line 1: Hours (centered)
        val line1Baseline = blockTop - digitBounds.top
        var x1 = (bmpW - hhW) / 2f
        for (i in hh.indices) {
            val ch = hh[i].toString()
            canvas.drawText(ch, x1, line1Baseline, digitPaint)
            x1 += digitPaint.measureText(ch) + tracking
        }

        // Line 2: Minutes (centered with hours; optional compact seconds neatly tucked on the right)
        val line2Top = blockTop + lineH + lineGap
        val line2Baseline = line2Top - digitBounds.top
        var x2 = (bmpW - mmW) / 2f
        for (i in mm.indices) {
            val ch = mm[i].toString()
            canvas.drawText(ch, x2, line2Baseline, digitPaint)
            x2 += digitPaint.measureText(ch) + tracking
        }

        if (secondsStyle != SecondsStyle.HIDDEN) {
            val secSize = finalSize * secRatio
            compactSecPaint.textSize = secSize
            val secTracking = -0.02f * secSize
            var xs = x2 + finalSize * secGapRatio
            for (i in ss.indices) {
                val ch = ss[i].toString()
                canvas.drawText(ch, xs, line2Baseline, compactSecPaint)
                xs += compactSecPaint.measureText(ch) + secTracking
            }
        }

        if (glanceMetrics != null) {
            drawGlanceRow(
                canvas = canvas,
                bmpW = bmpW,
                bmpH = bmpH,
                rowTop = blockTop + clockTotalH + gapH,
                metrics = glanceMetrics,
                context = context,
                resolved = resolved,
                needsShadow = needsShadow
            )
        }
    }

    private data class GlanceRowMetrics(
        val chips: List<GlanceChip>,
        val textPaint: TextPaint,
        val sepPaint: TextPaint,
        val textBounds: Rect,
        val iconSize: Float,
        val iconGap: Float,
        val sepGap: Float,
        val sepW: Float,
        val chipWidths: List<Float>,
        val totalWidth: Float,
        val rowHeight: Float
    )

    private fun measureGlanceRow(
        context: Context,
        chips: List<GlanceChip>,
        availW: Float,
        maxTextSize: Float,
        resolved: ResolvedPalette,
        needsShadow: Boolean,
        bmpH: Int
    ): GlanceRowMetrics {
        val gp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = dateTypeface(context)
            color = resolved.dateColor
            textAlign = Paint.Align.LEFT
            if (needsShadow) {
                setShadowLayer(max(2f, bmpH * 0.022f), 0f, max(1f, bmpH * 0.01f), Color.argb(120, 0, 0, 0))
            }
        }

        var textSize = maxTextSize
        var iconSize = 0f
        var iconGap = 0f
        var sepGap = 0f
        var sepW = 0f
        var chipWidths = emptyList<Float>()
        var totalW = 0f

        fun compute() {
            gp.textSize = textSize
            iconSize = textSize * 1.20f
            iconGap = textSize * 0.25f
            sepGap = textSize * 0.42f
            sepW = gp.measureText("·")
            chipWidths = chips.map { c ->
                val tw = gp.measureText(c.text)
                if (c.iconRes != null) iconSize + iconGap + tw else tw
            }
            totalW = chipWidths.sum() + max(0, chips.size - 1) * (sepGap * 2f + sepW)
        }

        compute()
        if (totalW > availW && totalW > 0f) {
            textSize *= (availW / totalW)
            compute()
        }

        val bounds = Rect()
        val sample = chips.first().text
        gp.getTextBounds(sample, 0, sample.length, bounds)
        val rowH = max(bounds.height().toFloat(), if (chips.any { it.iconRes != null }) iconSize else 0f)

        val sp = TextPaint(gp).apply {
            color = Color.argb(
                (Color.alpha(resolved.dateColor) * 0.55f).roundToInt(),
                Color.red(resolved.dateColor),
                Color.green(resolved.dateColor),
                Color.blue(resolved.dateColor)
            )
        }

        return GlanceRowMetrics(
            chips = chips,
            textPaint = gp,
            sepPaint = sp,
            textBounds = bounds,
            iconSize = iconSize,
            iconGap = iconGap,
            sepGap = sepGap,
            sepW = sepW,
            chipWidths = chipWidths,
            totalWidth = totalW,
            rowHeight = rowH
        )
    }

    private fun drawGlanceRow(
        canvas: Canvas,
        bmpW: Int,
        bmpH: Int,
        rowTop: Float,
        metrics: GlanceRowMetrics,
        context: Context,
        resolved: ResolvedPalette,
        needsShadow: Boolean
    ) {
        val centerY = rowTop + metrics.rowHeight / 2f
        val baseline = centerY - (metrics.textBounds.top + metrics.textBounds.bottom) / 2f
        var x = (bmpW - metrics.totalWidth) / 2f

        for (i in metrics.chips.indices) {
            if (i > 0) {
                x += metrics.sepGap
                canvas.drawText("·", x, baseline, metrics.sepPaint)
                x += metrics.sepW + metrics.sepGap
            }
            val chip = metrics.chips[i]
            if (chip.iconRes != null) {
                val drawable = ContextCompat.getDrawable(context, chip.iconRes)?.mutate()
                if (drawable != null) {
                    val left = x.roundToInt()
                    val top = (centerY - metrics.iconSize / 2f).roundToInt()
                    val size = metrics.iconSize.roundToInt().coerceAtLeast(1)
                    if (needsShadow) {
                        val sOff = max(1, (bmpH * 0.008f).roundToInt())
                        drawable.colorFilter = PorterDuffColorFilter(Color.argb(110, 0, 0, 0), PorterDuff.Mode.SRC_IN)
                        drawable.setBounds(left, top + sOff, left + size, top + size + sOff)
                        drawable.draw(canvas)
                    }
                    drawable.colorFilter = PorterDuffColorFilter(resolved.digitColor, PorterDuff.Mode.SRC_IN)
                    drawable.setBounds(left, top, left + size, top + size)
                    drawable.draw(canvas)
                }
                x += metrics.iconSize + metrics.iconGap
            }
            canvas.drawText(chip.text, x, baseline, metrics.textPaint)
            x += metrics.textPaint.measureText(chip.text)
        }
    }

    private fun measureTrackedWidth(text: String, paint: Paint, trackingPx: Float): Float {
        if (text.isEmpty()) return 0f
        var sum = 0f
        for (i in text.indices) {
            sum += paint.measureText(text, i, i + 1)
            if (i < text.lastIndex) sum += trackingPx
        }
        return sum
    }
}
