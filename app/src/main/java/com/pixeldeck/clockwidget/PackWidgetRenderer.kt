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
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PackWidgetRenderer {

    private var clockTf: Typeface? = null
    private var semiTf: Typeface? = null
    private var medTf: Typeface? = null

    private fun tfClock(context: Context): Typeface =
        clockTf ?: (ResourcesCompat.getFont(context, R.font.outfit_clock) ?: Typeface.DEFAULT_BOLD)
            .also { clockTf = it }

    private fun tfSemi(context: Context): Typeface =
        semiTf ?: (ResourcesCompat.getFont(context, R.font.outfit_semibold) ?: Typeface.DEFAULT_BOLD)
            .also { semiTf = it }

    private fun tfMed(context: Context): Typeface =
        medTf ?: (ResourcesCompat.getFont(context, R.font.outfit_medium) ?: Typeface.DEFAULT)
            .also { medTf = it }

    private fun allocateCanvas(
        context: Context,
        config: ClockWidgetConfig,
        widthDp: Int,
        heightDp: Int
    ): Triple<Bitmap, Canvas, Float> {
        val density = context.resources.displayMetrics.density
        val scale = density.coerceIn(2.0f, 3.0f)
        val safeW = widthDp.coerceIn(130, 460)
        val safeH = heightDp.coerceIn(72, 320)

        var bmpW = (safeW * scale).roundToInt()
        var bmpH = (safeH * scale).roundToInt()
        val maxPixels = 400_000
        if (bmpW * bmpH > maxPixels) {
            val shrink = kotlin.math.sqrt(maxPixels.toDouble() / (bmpW * bmpH).toDouble())
            bmpW = max(130, (bmpW * shrink).roundToInt())
            bmpH = max(72, (bmpH * shrink).roundToInt())
        }

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawCardBackground(context, canvas, bmpW, bmpH, scale, config)
        return Triple(bitmap, canvas, scale)
    }

    private fun drawCardBackground(
        context: Context,
        canvas: Canvas,
        bmpW: Int,
        bmpH: Int,
        scale: Float,
        config: ClockWidgetConfig
    ) {
        if (config.bgOpacity <= 0) return
        val resolved = config.resolvePalette(context)
        val cornerR = min(24f * scale, min(bmpW, bmpH) * 0.24f)
        val rect = RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat())
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = config.resolvedBgColor(context)
        }
        canvas.drawRoundRect(rect, cornerR, cornerR, bgPaint)

        if (config.bgOpacity in 1..95) {
            val sw = max(1f, scale * 0.9f)
            val inset = sw / 2f
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = sw
                color = withAlpha(resolved.digitColor, 42)
            }
            canvas.drawRoundRect(
                RectF(inset, inset, bmpW - inset, bmpH - inset),
                max(0f, cornerR - inset),
                max(0f, cornerR - inset),
                stroke
            )
        }
    }

    private fun drawTintedIcon(
        context: Context,
        canvas: Canvas,
        resId: Int,
        cx: Float,
        cy: Float,
        sizePx: Float,
        tint: Int,
        shadow: Boolean
    ) {
        val d = ContextCompat.getDrawable(context, resId)?.mutate() ?: return
        val half = sizePx / 2f
        val left = (cx - half).roundToInt()
        val top = (cy - half).roundToInt()
        val sz = sizePx.roundToInt().coerceAtLeast(1)
        if (shadow) {
            val off = max(1, (sizePx * 0.04f).roundToInt())
            d.colorFilter = PorterDuffColorFilter(Color.argb(110, 0, 0, 0), PorterDuff.Mode.SRC_IN)
            d.setBounds(left, top + off, left + sz, top + sz + off)
            d.draw(canvas)
        }
        d.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        d.setBounds(left, top, left + sz, top + sz)
        d.draw(canvas)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun makeTextPaint(
        tf: Typeface,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.LEFT,
        shadow: Boolean = false
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        typeface = tf
        textSize = size
        this.color = color
        textAlign = align
        if (shadow) {
            setShadowLayer(max(2f, size * 0.12f), 0f, max(1f, size * 0.04f), Color.argb(120, 0, 0, 0))
        }
    }

    // =========================================================================
    // 1. 5-DAY WEATHER FORECAST WIDGET
    // =========================================================================
    fun renderWeather5Day(
        context: Context,
        config: ClockWidgetConfig,
        weather: WeatherData,
        widthDp: Int,
        heightDp: Int
    ): Bitmap {
        val (bitmap, canvas, scale) = allocateCanvas(context, config, widthDp, heightDp)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val resolved = config.resolvePalette(context)
        val shadow = config.bgOpacity < 25
        val onSurface = Color.parseColor("#E6E0E9")

        val padX = w * 0.06f
        val padY = h * 0.09f
        val innerW = w - 2f * padX
        val innerH = h - 2f * padY

        // Top section (~44% height): Current icon + big temp + city/condition + today hi/lo
        val topH = innerH * 0.43f
        val topCenterY = padY + topH * 0.48f

        val curIconSize = min(topH * 0.78f, innerW * 0.14f)
        drawTintedIcon(
            context, canvas, weather.iconRes(),
            padX + curIconSize * 0.5f, topCenterY, curIconSize, resolved.digitColor, shadow
        )

        val tempPaint = makeTextPaint(tfClock(context), min(topH * 0.80f, innerW * 0.16f), resolved.digitColor, Paint.Align.LEFT, shadow)
        val tempStr = "${weather.tempC}°"
        val tempBounds = Rect()
        tempPaint.getTextBounds(tempStr, 0, tempStr.length, tempBounds)
        val tempX = padX + curIconSize + innerW * 0.028f
        val tempBase = topCenterY - (tempBounds.top + tempBounds.bottom) / 2f
        canvas.drawText(tempStr, tempX, tempBase, tempPaint)

        val tempW = tempPaint.measureText(tempStr)
        val metaX = tempX + tempW + innerW * 0.032f

        val today = weather.daily.firstOrNull()
        val rightColW = if (today != null) innerW * 0.28f else 0f
        val metaMaxW = max(20f, (padX + innerW - rightColW) - metaX - innerW * 0.02f)

        val cityPaint = makeTextPaint(tfSemi(context), min(topH * 0.30f, innerW * 0.062f), onSurface, Paint.Align.LEFT, shadow)
        val condPaint = makeTextPaint(tfMed(context), min(topH * 0.23f, innerW * 0.048f), resolved.dateColor, Paint.Align.LEFT, shadow)

        val cityClipped = TextUtils.ellipsize(weather.city, cityPaint, metaMaxW, TextUtils.TruncateAt.END).toString()
        val condClipped = TextUtils.ellipsize(weather.labelFr(), condPaint, metaMaxW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(cityClipped, metaX, topCenterY - topH * 0.05f, cityPaint)
        canvas.drawText(condClipped, metaX, topCenterY + topH * 0.27f, condPaint)

        // Right-aligned Hi / Lo + Rain chance
        if (today != null) {
            val statPaint = makeTextPaint(tfClock(context), min(topH * 0.25f, innerW * 0.052f), onSurface, Paint.Align.RIGHT, shadow)
            val subStatPaint = makeTextPaint(tfMed(context), min(topH * 0.22f, innerW * 0.046f), resolved.dateColor, Paint.Align.RIGHT, shadow)
            val rightX = padX + innerW
            canvas.drawText("↑${today.maxC}°  ↓${today.minC}°", rightX, topCenterY - topH * 0.04f, statPaint)

            val probStr = "${today.precipProb}%"
            val probW = subStatPaint.measureText(probStr)
            val dropSize = subStatPaint.textSize * 1.05f
            val probBase = topCenterY + topH * 0.27f
            val probBounds = Rect()
            subStatPaint.getTextBounds(probStr, 0, probStr.length, probBounds)
            val dropCy = probBase + (probBounds.top + probBounds.bottom) / 2f
            drawTintedIcon(context, canvas, R.drawable.ic_pack_water_drop, rightX - probW - dropSize * 0.65f, dropCy, dropSize, resolved.digitColor, shadow)
            canvas.drawText(probStr, rightX, probBase, subStatPaint)
        }

        // Subtle divider line
        val divY = padY + topH + innerH * 0.04f
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(resolved.dateColor, 34)
            strokeWidth = max(1f, scale * 0.6f)
        }
        canvas.drawLine(padX, divY, padX + innerW, divY, divPaint)

        // Bottom section: 5-day forecast strip
        val days = weather.daily.take(5)
        if (days.isNotEmpty()) {
            val stripTop = divY + innerH * 0.05f
            val stripH = (padY + innerH) - stripTop
            val colW = innerW / days.size

            val dayPaint = makeTextPaint(tfMed(context), min(stripH * 0.22f, colW * 0.26f), resolved.dateColor, Paint.Align.CENTER, shadow)
            val dayTodayPaint = makeTextPaint(tfSemi(context), dayPaint.textSize, resolved.digitColor, Paint.Align.CENTER, shadow)
            val hiPaint = makeTextPaint(tfClock(context), min(stripH * 0.23f, colW * 0.27f), onSurface, Paint.Align.CENTER, shadow)
            val loPaint = makeTextPaint(tfClock(context), min(stripH * 0.19f, colW * 0.23f), withAlpha(resolved.dateColor, 195), Paint.Align.CENTER, shadow)
            val dIconSize = min(stripH * 0.34f, colW * 0.42f)

            for (i in days.indices) {
                val d = days[i]
                val cx = padX + colW * (i + 0.5f)

                if (i == 0 && config.bgOpacity > 0) {
                    val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(resolved.digitColor, 26)
                    }
                    val pillR = min(colW, stripH) * 0.22f
                    canvas.drawRoundRect(
                        RectF(cx - colW * 0.44f, stripTop, cx + colW * 0.44f, stripTop + stripH),
                        pillR, pillR, pillPaint
                    )
                }

                canvas.drawText(d.dayShort, cx, stripTop + stripH * 0.22f, if (i == 0) dayTodayPaint else dayPaint)
                drawTintedIcon(
                    context, canvas, d.iconRes(),
                    cx, stripTop + stripH * 0.50f, dIconSize,
                    if (i == 0) resolved.digitColor else withAlpha(resolved.digitColor, 215),
                    shadow
                )
                canvas.drawText("${d.maxC}°", cx, stripTop + stripH * 0.80f, hiPaint)
                canvas.drawText("${d.minC}°", cx, stripTop + stripH * 0.97f, loPaint)
            }
        }

        return bitmap
    }

    // =========================================================================
    // 2. BATTERY & BLUETOOTH DEVICES WIDGET (FULL-WIDTH STACKED ROWS + G/D/CASE)
    // =========================================================================
    fun renderBattery(
        context: Context,
        config: ClockWidgetConfig,
        phone: PhoneBatteryInfo,
        bluetooth: BluetoothBatteryInfo?,
        widthDp: Int,
        heightDp: Int
    ): Bitmap {
        val (bitmap, canvas, scale) = allocateCanvas(context, config, widthDp, heightDp)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val resolved = config.resolvePalette(context)
        val shadow = config.bgOpacity < 25
        val onSurface = Color.parseColor("#E6E0E9")

        val padX = w * (if (config.bgOpacity <= 0) 0.03f else 0.055f)
        val padY = h * (if (config.bgOpacity <= 0) 0.05f else 0.09f)
        val innerW = w - 2f * padX
        val innerH = h - 2f * padY

        fun drawDeviceRow(
            rect: RectF,
            iconRes: Int,
            title: String,
            subtitle: String,
            percent: Int,
            charging: Boolean,
            highlightTile: Boolean
        ) {
            val rw = rect.width()
            val rh = rect.height()
            // Cap visual layout height relative to width so stretching a widget tall never stretches line gaps
            val effH = min(rh, rw * 0.34f)
            val tileTop = rect.centerY() - effH / 2f
            val tileRect = RectF(rect.left, tileTop, rect.right, tileTop + effH)

            if (highlightTile && config.bgOpacity > 0) {
                val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(resolved.digitColor, 20)
                }
                val r = min(rw, effH) * 0.24f
                canvas.drawRoundRect(tileRect, r, r, tilePaint)
            }

            val rPadX = if (highlightTile && config.bgOpacity > 0) rw * 0.045f else rw * 0.02f
            val contentW = rw - 2f * rPadX

            // Tight, consistent typographic sizes independent of extra vertical whitespace
            val pctSize = min(effH * 0.36f, contentW * 0.115f).coerceAtLeast(14f * scale * 0.5f)
            val titleSize = min(effH * 0.23f, contentW * 0.058f).coerceAtLeast(11f * scale * 0.5f)
            val subSize = min(effH * 0.19f, contentW * 0.046f).coerceAtLeast(10f * scale * 0.5f)
            val barH = (effH * 0.095f).coerceIn(5f * scale * 0.5f, 9f * scale * 0.55f)

            val pctPaint = makeTextPaint(tfClock(context), pctSize, resolved.digitColor, Paint.Align.RIGHT, shadow)
            val pctStr = "$percent%"
            val pctW = pctPaint.measureText(pctStr)

            var rightEdgeForText = tileRect.right - rPadX - pctW - contentW * 0.025f
            val boltSz = pctSize * 0.64f
            if (charging) {
                rightEdgeForText -= boltSz * 0.90f
            }

            val iconSz = min(effH * 0.34f, contentW * 0.088f)
            val textX = tileRect.left + rPadX + iconSz + contentW * 0.030f
            val availTextW = max(24f, rightEdgeForText - textX)

            val titlePaint = makeTextPaint(tfSemi(context), titleSize, onSurface, Paint.Align.LEFT, shadow)
            val subPaint = makeTextPaint(tfMed(context), subSize, resolved.dateColor, Paint.Align.LEFT, shadow)

            // Auto-shrink smoothly before ellipsizing so "Téléphone · Pixel 8" or "Redmi Buds" stays readable in full
            val rawTitleW = titlePaint.measureText(title)
            if (rawTitleW > availTextW && rawTitleW > 0f) {
                titlePaint.textSize = titleSize * (availTextW / rawTitleW).coerceAtLeast(0.74f)
            }
            val rawSubW = subPaint.measureText(subtitle)
            if (rawSubW > availTextW && rawSubW > 0f) {
                subPaint.textSize = subSize * (availTextW / rawSubW).coerceAtLeast(0.72f)
            }

            val clippedTitle = TextUtils.ellipsize(title, titlePaint, availTextW, TextUtils.TruncateAt.END).toString()
            val clippedSub = TextUtils.ellipsize(subtitle, subPaint, availTextW, TextUtils.TruncateAt.END).toString()

            val tb = Rect()
            titlePaint.getTextBounds("Ag", 0, 2, tb)
            val sb = Rect()
            subPaint.getTextBounds("Ag", 0, 2, sb)
            val titleH = tb.height().toFloat()
            val subH = sb.height().toFloat()
            val lineGap = titlePaint.textSize * 0.34f
            val textBlockH = titleH + lineGap + subH
            val topBlockH = max(textBlockH, max(iconSz, pctSize * 0.78f))
            val barGap = effH * 0.16f
            val totalContentH = topBlockH + barGap + barH

            val contentTop = tileRect.centerY() - totalContentH / 2f
            val topCenterY = contentTop + topBlockH / 2f

            // Draw Icon (vertically aligned with the 2-line text block)
            drawTintedIcon(
                context, canvas, iconRes,
                tileRect.left + rPadX + iconSz * 0.5f, topCenterY, iconSz,
                resolved.digitColor, shadow
            )

            // Draw Line 1 (Title) and Line 2 (Status / G·D·Boîtier) tightly stacked
            val textStartTop = topCenterY - textBlockH / 2f
            val line1Baseline = textStartTop - tb.top
            val line2Baseline = textStartTop + titleH + lineGap - sb.top
            canvas.drawText(clippedTitle, textX, line1Baseline, titlePaint)
            canvas.drawText(clippedSub, textX, line2Baseline, subPaint)

            // Draw Bolt + Big Percentage on the right
            val pctBounds = Rect()
            pctPaint.getTextBounds(pctStr, 0, pctStr.length, pctBounds)
            canvas.drawText(pctStr, tileRect.right - rPadX, topCenterY - (pctBounds.top + pctBounds.bottom) / 2f, pctPaint)
            if (charging) {
                drawTintedIcon(
                    context, canvas, R.drawable.ic_pack_bolt,
                    tileRect.right - rPadX - pctW - boltSz * 0.55f, topCenterY, boltSz,
                    resolved.digitColor, shadow
                )
            }

            // Material 3 Pill Progress Bar directly below text block
            val barTop = contentTop + topBlockH + barGap
            val barRect = RectF(tileRect.left + rPadX, barTop, tileRect.right - rPadX, barTop + barH)
            val barR = barH / 2f

            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(resolved.dateColor, 48)
            }
            canvas.drawRoundRect(barRect, barR, barR, trackPaint)

            val fillFrac = (percent / 100f).coerceIn(0.04f, 1f)
            val fillRect = RectF(barRect.left, barRect.top, barRect.left + barRect.width() * fillFrac, barRect.bottom)
            val barColor = if (percent <= 15 && !charging) Color.parseColor("#FFB4AB") else resolved.digitColor
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
            canvas.drawRoundRect(fillRect, barR, barR, fillPaint)
        }

        val modelName = android.os.Build.MODEL?.trim().orEmpty()
        val phoneTitle = if (modelName.isNotEmpty() && !modelName.equals("unknown", ignoreCase = true)) {
            "Téléphone · $modelName"
        } else {
            "Téléphone"
        }
        val phoneSubtitle = if (phone.isCharging) {
            "En charge · ${phone.percent}%"
        } else {
            "Chargé à ${phone.percent}%"
        }

        if (bluetooth == null) {
            drawDeviceRow(
                rect = RectF(padX, padY, padX + innerW, padY + innerH),
                iconRes = R.drawable.ic_pack_smartphone,
                title = phoneTitle,
                subtitle = phoneSubtitle,
                percent = phone.percent,
                charging = phone.isCharging,
                highlightTile = false
            )
        } else {
            val rowCapH = min(innerH * 0.46f, innerW * 0.34f)
            val gap = min(innerH * 0.08f, rowCapH * 0.16f)
            val pairH = rowCapH * 2f + gap
            val startY = padY + (innerH - pairH) / 2f
            val btDetail = bluetooth.details?.takeIf { it.hasAnyComponent() }
            val btSubtitle = btDetail?.summaryLine() ?: "Chargé à ${bluetooth.batteryPercent}%"

            drawDeviceRow(
                rect = RectF(padX, startY, padX + innerW, startY + rowCapH),
                iconRes = R.drawable.ic_pack_smartphone,
                title = phoneTitle,
                subtitle = phoneSubtitle,
                percent = phone.percent,
                charging = phone.isCharging,
                highlightTile = true
            )
            drawDeviceRow(
                rect = RectF(padX, startY + rowCapH + gap, padX + innerW, startY + pairH),
                iconRes = R.drawable.ic_glance_headphones,
                title = bluetooth.name,
                subtitle = btSubtitle,
                percent = bluetooth.batteryPercent,
                charging = false,
                highlightTile = true
            )
        }

        return bitmap
    }

    // =========================================================================
    // 3. PRAYER TIMES WIDGET (5 DAILY PRAYERS + LIVE COUNTDOWN)
    // =========================================================================
    fun renderPrayerTimes(
        context: Context,
        config: ClockWidgetConfig,
        schedule: PrayerSchedule,
        widthDp: Int,
        heightDp: Int,
        now: Date = Date()
    ): Bitmap {
        val (bitmap, canvas, scale) = allocateCanvas(context, config, widthDp, heightDp)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val resolved = config.resolvePalette(context)
        val shadow = config.bgOpacity < 25
        val onSurface = Color.parseColor("#E6E0E9")

        val padX = w * 0.055f
        val padY = h * 0.10f
        val innerW = w - 2f * padX
        val innerH = h - 2f * padY

        val nextInfo = schedule.nextPrayerInfo(now)
        val nextIdx = nextInfo?.index ?: 0

        // Header row (~34% height)
        val headerH = innerH * 0.34f
        val headerCy = padY + headerH * 0.45f
        val iconSz = min(headerH * 0.72f, innerW * 0.085f)
        drawTintedIcon(context, canvas, R.drawable.ic_glance_mosque, padX + iconSz * 0.5f, headerCy, iconSz, resolved.digitColor, shadow)

        // Countdown pill on the right
        val pillText = nextInfo?.countdown ?: ""
        val pillPaint = makeTextPaint(tfMed(context), min(headerH * 0.42f, innerW * 0.042f), resolved.digitColor, Paint.Align.CENTER, shadow)
        var pillW = 0f
        if (pillText.isNotEmpty()) {
            val tw = pillPaint.measureText(pillText)
            val px = pillPaint.textSize * 0.75f
            val py = pillPaint.textSize * 0.42f
            pillW = tw + px * 2f
            val pillH = pillPaint.textSize + py * 1.6f
            val pillRect = RectF(padX + innerW - pillW, headerCy - pillH / 2f, padX + innerW, headerCy + pillH / 2f)
            val bgPill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(resolved.digitColor, 38) }
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, bgPill)
            val pb = Rect()
            pillPaint.getTextBounds(pillText, 0, pillText.length, pb)
            canvas.drawText(pillText, pillRect.centerX(), pillRect.centerY() - (pb.top + pb.bottom) / 2f, pillPaint)
        }

        val titlePaint = makeTextPaint(tfSemi(context), min(headerH * 0.50f, innerW * 0.054f), onSurface, Paint.Align.LEFT, shadow)
        val titleX = padX + iconSz + innerW * 0.025f
        val titleMaxW = max(20f, (padX + innerW - pillW) - titleX - innerW * 0.03f)
        val titleStr = if (nextInfo != null) {
            "${nextInfo.next.name} · ${schedule.city}"
        } else {
            schedule.city
        }
        val titleClipped = TextUtils.ellipsize(titleStr, titlePaint, titleMaxW, TextUtils.TruncateAt.END).toString()
        val tb = Rect()
        titlePaint.getTextBounds("Ag", 0, 2, tb)
        canvas.drawText(titleClipped, titleX, headerCy - (tb.top + tb.bottom) / 2f, titlePaint)

        // 5-column prayer strip
        val stripTop = padY + headerH + innerH * 0.08f
        val stripH = (padY + innerH) - stripTop
        val entries = schedule.orderedEntries()
        val gap = innerW * 0.018f
        val colW = (innerW - gap * (entries.size - 1)) / entries.size

        val namePaint = makeTextPaint(tfMed(context), min(stripH * 0.25f, colW * 0.24f), resolved.dateColor, Paint.Align.CENTER, shadow)
        val nameActPaint = makeTextPaint(tfSemi(context), namePaint.textSize, resolved.digitColor, Paint.Align.CENTER, shadow)
        val timePaint = makeTextPaint(tfClock(context), min(stripH * 0.30f, colW * 0.27f), onSurface, Paint.Align.CENTER, shadow)
        val timeActPaint = makeTextPaint(tfClock(context), timePaint.textSize, resolved.digitColor, Paint.Align.CENTER, shadow)

        for (i in entries.indices) {
            val (name, timeStr) = entries[i]
            val left = padX + i * (colW + gap)
            val rect = RectF(left, stripTop, left + colW, stripTop + stripH)
            val isNext = i == nextIdx
            val r = min(colW, stripH) * 0.22f

            if (isNext) {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(resolved.digitColor, 46) }
                canvas.drawRoundRect(rect, r, r, fill)
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1f, scale * 0.7f)
                    color = withAlpha(resolved.digitColor, 110)
                }
                canvas.drawRoundRect(rect, r, r, border)
            } else if (config.bgOpacity > 0) {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(resolved.dateColor, 16) }
                canvas.drawRoundRect(rect, r, r, fill)
            }

            val cx = rect.centerX()
            canvas.drawText(name, cx, stripTop + stripH * 0.40f, if (isNext) nameActPaint else namePaint)
            canvas.drawText(timeStr, cx, stripTop + stripH * 0.76f, if (isNext) timeActPaint else timePaint)
        }

        return bitmap
    }

    // =========================================================================
    // 4. INTERACTIVE COUNTER / HABIT GOAL WIDGET
    // =========================================================================
    fun renderCounter(
        context: Context,
        config: ClockWidgetConfig,
        counter: CounterConfig,
        widthDp: Int,
        heightDp: Int
    ): Bitmap {
        val (bitmap, canvas, scale) = allocateCanvas(context, config, widthDp, heightDp)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val resolved = config.resolvePalette(context)
        val shadow = config.bgOpacity < 25
        val onSurface = Color.parseColor("#E6E0E9")

        val padX = w * 0.08f
        val padY = h * 0.11f
        val innerW = w - 2f * padX
        val innerH = h - 2f * padY
        val hasTarget = counter.target > 0

        // Top row: Title + optional goal badge
        val topH = innerH * 0.22f
        val topCy = padY + topH * 0.5f
        val titlePaint = makeTextPaint(tfSemi(context), min(topH * 0.85f, innerW * 0.085f), onSurface, Paint.Align.LEFT, shadow)
        val goalStr = if (hasTarget) "${counter.count} / ${counter.target}" else ""
        val goalPaint = makeTextPaint(tfClock(context), min(topH * 0.78f, innerW * 0.075f), resolved.dateColor, Paint.Align.RIGHT, shadow)
        val goalW = if (hasTarget) goalPaint.measureText(goalStr) + innerW * 0.04f else 0f

        val clippedTitle = TextUtils.ellipsize(counter.title, titlePaint, max(20f, innerW - goalW), TextUtils.TruncateAt.END).toString()
        val tb = Rect()
        titlePaint.getTextBounds("Ag", 0, 2, tb)
        canvas.drawText(clippedTitle, padX, topCy - (tb.top + tb.bottom) / 2f, titlePaint)
        if (hasTarget) {
            canvas.drawText(goalStr, padX + innerW, topCy - (tb.top + tb.bottom) / 2f, goalPaint)
        }

        // Middle row: [ - ]   COUNT   [ + ]
        val midTop = padY + topH + innerH * 0.05f
        val midH = if (hasTarget) innerH * 0.56f else innerH * 0.70f
        val midCy = midTop + midH * 0.5f

        val btnR = min(midH * 0.36f, innerW * 0.135f)
        val minusCx = padX + btnR
        val plusCx = padX + innerW - btnR

        // Minus circular button
        val minusBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(resolved.dateColor, 36) }
        canvas.drawCircle(minusCx, midCy, btnR, minusBg)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = resolved.digitColor
            strokeWidth = max(2.5f, btnR * 0.16f)
            strokeCap = Paint.Cap.ROUND
        }
        val symHalf = btnR * 0.36f
        canvas.drawLine(minusCx - symHalf, midCy, minusCx + symHalf, midCy, strokePaint)

        // Plus circular button (accent-tinted pill)
        val plusBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(resolved.digitColor, 56) }
        canvas.drawCircle(plusCx, midCy, btnR, plusBg)
        canvas.drawLine(plusCx - symHalf, midCy, plusCx + symHalf, midCy, strokePaint)
        canvas.drawLine(plusCx, midCy - symHalf, plusCx, midCy + symHalf, strokePaint)

        // Giant tabular Count in center
        val countStr = counter.count.toString()
        val countAvailW = max(24f, (plusCx - btnR) - (minusCx + btnR) - innerW * 0.08f)
        val countPaint = makeTextPaint(tfClock(context), midH * 0.85f, resolved.digitColor, Paint.Align.CENTER, shadow)
        val rawW = countPaint.measureText(countStr)
        if (rawW > countAvailW && rawW > 0f) {
            countPaint.textSize *= (countAvailW / rawW)
        }
        val cb = Rect()
        countPaint.getTextBounds(countStr, 0, countStr.length, cb)
        canvas.drawText(countStr, w / 2f, midCy - (cb.top + cb.bottom) / 2f, countPaint)

        // Bottom pill progress bar (when target > 0)
        if (hasTarget) {
            val barH = max(6f * scale * 0.55f, innerH * 0.095f)
            val barTop = padY + innerH - barH
            val barRect = RectF(padX, barTop, padX + innerW, barTop + barH)
            val barR = barH / 2f

            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(resolved.dateColor, 42) }
            canvas.drawRoundRect(barRect, barR, barR, track)

            val frac = (counter.count.toFloat() / counter.target.toFloat()).coerceIn(0f, 1f)
            if (frac > 0f) {
                val fillW = max(barH, barRect.width() * frac)
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = resolved.digitColor }
                canvas.drawRoundRect(RectF(barRect.left, barRect.top, barRect.left + fillW, barRect.bottom), barR, barR, fill)
            }
        }

        return bitmap
    }
}
