package com.example.bitcoinvoicealert

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

class SimplePriceChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    init {
        isClickable = true
        isFocusable = true
    }

    private var points: List<ChartPoint> = emptyList()
    private var titleLabel: String = "1시간"
    private var timeframePrefix: String = ""
    /** KRW | USD | PTS */
    private var unit: String = "KRW"
    private val isKrwCurrency: Boolean get() = unit == "KRW"
    var candleMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                hasUserSelected = false
                lockedSelectedText = null
                selectedIndex = if (points.isNotEmpty()) points.lastIndex else null
                notifyPriceHeader()
                invalidate()
            }
        }
    private var upColor: Int = Color.parseColor("#16A34A")
    private var downColor: Int = Color.parseColor("#E11D48")
    private var lineColor: Int = Color.parseColor("#E06B9F")
    private var fillStartColor: Int = Color.parseColor("#66F472B6")
    private var textColor: Int = Color.parseColor("#4A2545")
    private var selectedIndex: Int? = null
    private var hasUserSelected: Boolean = false
    private var lockedSelectedText: String? = null
    var onSelectionChanged: ((currentText: String, selectedText: String) -> Unit)? = null
    var onSummaryChanged: ((summaryText: String) -> Unit)? = null
    var lang: String = "KO"
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private fun notifyPriceHeader() {
        if (points.isEmpty()) {
            onSelectionChanged?.invoke("-", lockedSelectedText ?: "-")
            return
        }
        val latestPt = points.last()
        val selectedDisplay = if (hasUserSelected && lockedSelectedText != null) {
            lockedSelectedText!!
        } else {
            "-"
        }
        onSelectionChanged?.invoke(
            formatExactValue(latestPt.value),
            selectedDisplay
        )
    }

    fun appendLivePoint(livePoint: ChartPoint, maxPoints: Int = 40) {
        val updated = points.toMutableList()
        if (updated.isNotEmpty() && updated.last().axisLabel == livePoint.axisLabel) {
            updated[updated.lastIndex] = livePoint
        } else {
            updated.add(livePoint)
            while (updated.size > maxPoints) {
                updated.removeAt(0)
            }
        }
        points = updated
        if (points.isNotEmpty()) {
            selectedIndex = if (hasUserSelected && selectedIndex != null) {
                selectedIndex!!.coerceIn(0, points.lastIndex)
            } else {
                points.lastIndex
            }
        } else {
            selectedIndex = null
        }
        notifyPriceHeader()
        invalidate()
    }

    fun applyCandleColors(up: Int, down: Int) {
        upColor = up
        downColor = down
        invalidate()
    }

    /** replaces the data while keeping title, unit and the user's selection (live updates) */
    fun replaceLive(newPoints: List<ChartPoint>) {
        points = newPoints
        if (points.isNotEmpty()) {
            selectedIndex = if (hasUserSelected && selectedIndex != null) {
                selectedIndex!!.coerceIn(0, points.lastIndex)
            } else {
                points.lastIndex
            }
        } else {
            selectedIndex = null
        }
        notifyPriceHeader()
        invalidate()
    }

    fun currentPoints(): List<ChartPoint> = points

    fun applyPalette(line: Int, fillStart: Int, label: Int) {
        lineColor = line
        fillStartColor = fillStart
        textColor = label
        invalidate()
    }

    fun updateSeries(newPoints: List<ChartPoint>, title: String, isKrw: Boolean, tfPrefix: String = "") {
        updateSeries(newPoints, title, if (isKrw) "KRW" else "USD", tfPrefix)
    }

    fun updateSeries(newPoints: List<ChartPoint>, title: String, unitKey: String, tfPrefix: String = "") {
        points = newPoints
        titleLabel = title
        timeframePrefix = tfPrefix
        unit = unitKey
        if (!hasUserSelected || lockedSelectedText == null) {
            hasUserSelected = false
            selectedIndex = if (newPoints.isNotEmpty()) newPoints.lastIndex else null
        } else if (newPoints.isNotEmpty()) {
            selectedIndex = (selectedIndex ?: newPoints.lastIndex).coerceIn(0, newPoints.lastIndex)
        }
        notifyPriceHeader()
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (points.isNotEmpty()) {
            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    var p = parent
                    while (p != null) {
                        p.requestDisallowInterceptTouchEvent(true)
                        p = p.parent
                    }
                    hasUserSelected = true
                    val pickedIdx = if (points.size >= 2) {
                        val leftPad = 24f
                        val rightPad = 124f
                        val plotW = (width - leftPad - rightPad).coerceAtLeast(1f)
                        val ratio = ((event.x - leftPad) / plotW).coerceIn(0f, 1f)
                        if (candleMode) {
                            (ratio * points.size).toInt().coerceIn(0, points.lastIndex)
                        } else {
                            (ratio * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
                        }
                    } else {
                        0
                    }
                    selectedIndex = pickedIdx
                    val pickedPt = points[pickedIdx]
                    val prefix = if (pickedPt.axisLabel.isNotBlank()) "${pickedPt.axisLabel} " else ""
                    lockedSelectedText = if (candleMode) {
                        "${prefix}O ${formatExactValue(pickedPt.open)}  H ${formatExactValue(pickedPt.high)}  " +
                            "L ${formatExactValue(pickedPt.low)}  C ${formatExactValue(pickedPt.value)}"
                    } else {
                        "$prefix${formatExactValue(pickedPt.value)}"
                    }
                    notifyPriceHeader()
                    invalidate()
                    if (event.action == MotionEvent.ACTION_UP) {
                        performClick()
                        var p2 = parent
                        while (p2 != null) {
                            p2.requestDisallowInterceptTouchEvent(false)
                            p2 = p2.parent
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    private fun formatValue(value: Float): String {
        if (unit == "PTS") {
            return if (value >= 1000f) NumberFormat.getNumberInstance(Locale.US).format(value.roundToInt())
            else String.format(Locale.US, "%.2f", value)
        }
        val krwFmt = NumberFormat.getNumberInstance(Locale.KOREA)
        val usdFmt = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
        return if (isKrwCurrency) {
            if (lang == "EN") {
                if (value >= 1_000_000f) "₩${String.format(Locale.US, "%.1f", value / 1_000_000f)}M"
                else "₩${krwFmt.format(value.roundToInt())}"
            } else {
                if (value >= 10000f) "${(value / 10000f).roundToInt()}만"
                else "${krwFmt.format(value.roundToInt())}원"
            }
        } else {
            if (value >= 1000f) "$${NumberFormat.getNumberInstance(Locale.US).format(value.roundToInt())}"
            else "$${usdFmt.format(value)}"
        }
    }

    private fun formatExactValue(value: Float): String {
        if (unit == "PTS") {
            return NumberFormat.getNumberInstance(Locale.US).apply {
                minimumFractionDigits = 2
                maximumFractionDigits = 2
            }.format(value)
        }
        val krwFmt = NumberFormat.getNumberInstance(Locale.KOREA)
        val usdFmt = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
        return if (isKrwCurrency) {
            if (lang == "EN") "₩${krwFmt.format(value.roundToInt())}" else "${krwFmt.format(value.roundToInt())}원"
        } else {
            "$${usdFmt.format(value)}"
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val leftPad = 24f
        val rightPad = 124f
        val topPad = 22f
        val bottomPad = 52f

        val plotLeft = leftPad
        val plotRight = (w - rightPad).coerceAtLeast(plotLeft + 1f)
        val plotTop = topPad
        val plotBottom = (h - bottomPad).coerceAtLeast(plotTop + 1f)
        val plotW = plotRight - plotLeft
        val plotH = plotBottom - plotTop

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#339CA3AF")
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        val axisLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#669CA3AF")
            strokeWidth = 2.5f
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 32f
            isFakeBoldText = true
        }
        val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 22f
            isFakeBoldText = true
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 22f
            isFakeBoldText = true
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            strokeWidth = 5.5f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val prefixPart = if (timeframePrefix.isNotBlank()) "$timeframePrefix " else ""
        if (points.size < 2) {
            canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, axisLinePaint)
            onSummaryChanged?.invoke(if (lang == "EN") "${prefixPart}High - | Low -" else "${prefixPart}최고 - | 최저 -")
            return
        }

        val minVal = (if (candleMode) points.minOfOrNull { it.low } else points.minOfOrNull { it.value }) ?: return
        val maxVal = (if (candleMode) points.maxOfOrNull { it.high } else points.maxOfOrNull { it.value }) ?: return
        val range = if (maxVal - minVal == 0f) 1f else (maxVal - minVal)

        val summaryText = if (lang == "EN") "${prefixPart}High ${formatExactValue(maxVal)} | Low ${formatExactValue(minVal)}" else "${prefixPart}최고 ${formatExactValue(maxVal)} | 최저 ${formatExactValue(minVal)}"
        onSummaryChanged?.invoke(summaryText)

        val ySteps = 3
        for (i in 0..ySteps) {
            val ratio = i.toFloat() / ySteps
            val y = plotBottom - ratio * plotH
            val yValue = minVal + ratio * range
            canvas.drawLine(plotLeft, y, plotRight, y, gridPaint)
            val yText = formatValue(yValue)
            val maxYTextRight = (w - 20f).coerceAtLeast(plotRight + 8f)
            val yTextW = axisLabelPaint.measureText(yText)
            val yDrawX = (plotRight + 8f).coerceAtMost((maxYTextRight - yTextW).coerceAtLeast(plotRight + 4f))
            val yDrawY = (y + 7f).coerceIn(plotTop + 14f, (plotBottom + 10f).coerceAtMost(h - 22f))
            canvas.drawText(yText, yDrawX, yDrawY, axisLabelPaint)
        }

        canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, axisLinePaint)
        canvas.drawLine(plotRight, plotTop, plotRight, plotBottom, axisLinePaint)

        val coords = mutableListOf<Pair<Float, Float>>()
        val n = points.size
        val stepX = if (candleMode) plotW / n else plotW / (n - 1)
        fun xOf(i: Int): Float = if (candleMode) plotLeft + (i + 0.5f) * stepX else plotLeft + i * stepX
        fun yOf(v: Float): Float = plotBottom - ((v - minVal) / range) * plotH

        if (candleMode) {
            val half = (stepX * 0.32f).coerceIn(1.5f, 18f)
            val wickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 3f
                style = Paint.Style.STROKE
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            points.forEachIndexed { index, pt ->
                val x = xOf(index)
                val yClose = yOf(pt.value)
                coords.add(Pair(x, yClose))
                val color = if (pt.value >= pt.open) upColor else downColor
                wickPaint.color = color
                bodyPaint.color = color
                canvas.drawLine(x, yOf(pt.high), x, yOf(pt.low), wickPaint)
                val top = minOf(yOf(pt.open), yClose)
                val bottom = maxOf(yOf(pt.open), yClose).coerceAtLeast(top + 2f)
                canvas.drawRect(x - half, top, x + half, bottom, bodyPaint)
            }
        } else {
            val linePath = Path()
            val fillPath = Path()
            points.forEachIndexed { index, pt ->
                val x = xOf(index)
                val y = yOf(pt.value)
                coords.add(Pair(x, y))
                if (index == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, plotBottom)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(plotLeft + (points.size - 1) * stepX, plotBottom)
            fillPath.close()

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, plotTop, 0f, plotBottom,
                    fillStartColor,
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                style = Paint.Style.FILL
            }
            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(linePath, linePaint)
        }

        val xIndices = listOf(0, points.lastIndex / 2, points.lastIndex).distinct()
        xIndices.forEach { idx ->
            val x = coords[idx].first
            canvas.drawLine(x, plotTop, x, plotBottom, gridPaint)
            val labelText = points[idx].axisLabel
            val textW = axisLabelPaint.measureText(labelText)
            val minSafeX = leftPad + 6f
            val maxSafeX = (w - rightPad - textW - 6f).coerceAtLeast(minSafeX)
            val drawX = when (idx) {
                0 -> minSafeX
                points.lastIndex -> maxSafeX
                else -> (x - textW / 2f).coerceIn(minSafeX, maxSafeX)
            }
            canvas.drawText(labelText, drawX, h - 18f, axisLabelPaint)
        }

        val activeIdx = selectedIndex ?: points.lastIndex
        val (ax, ay) = coords[activeIdx]
        val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
        }
        canvas.drawLine(ax, plotTop, ax, plotBottom, crossPaint)
        canvas.drawLine(plotLeft, ay, plotRight, ay, crossPaint)

        val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.FILL
        }
        val dotBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 4f
            style = Paint.Style.STROKE
        }
        canvas.drawCircle(ax, ay, 8f, dotFill)
        canvas.drawCircle(ax, ay, 8f, dotBorder)

        val activeStr = "${points[activeIdx].axisLabel} ${formatExactValue(points[activeIdx].value)}"
        val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 23f
            isFakeBoldText = true
        }
        val badgeW = pillTextPaint.measureText(activeStr)
        val badgeX = (ax - badgeW / 2f).coerceIn(plotLeft + 8f, (plotRight - badgeW - 8f).coerceAtLeast(plotLeft + 8f))
        val badgeY = if (ay - 24f > plotTop + 20f) ay - 16f else (ay + 32f).coerceAtMost(plotBottom - 10f)
        val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F2FFFFFF")
            style = Paint.Style.FILL
        }
        val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            strokeWidth = 2.5f
            style = Paint.Style.STROKE
        }
        val padH = 10f
        val padV = 6f
        val rectLeft = badgeX - padH
        val rectTop = badgeY - 22f - padV
        val rectRight = badgeX + badgeW + padH
        val rectBottom = badgeY + padV
        canvas.drawRoundRect(rectLeft, rectTop, rectRight, rectBottom, 12f, 12f, pillBgPaint)
        canvas.drawRoundRect(rectLeft, rectTop, rectRight, rectBottom, 12f, 12f, pillBorderPaint)
        canvas.drawText(activeStr, badgeX, badgeY, pillTextPaint)
    }
}
