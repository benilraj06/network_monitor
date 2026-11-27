package com.netsentinel.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netsentinel.app.ui.theme.LocalNs
import com.netsentinel.app.util.Fmt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Smooth two-series area chart (download/upload). [onTap] reports the tapped sample index. */
@Composable
fun SpeedChart(
    rx: List<Long>,
    tx: List<Long>,
    modifier: Modifier = Modifier,
    height: Dp = 160.dp,
    selected: Int? = null,
    onTap: ((Int) -> Unit)? = null,
    formatMax: (Long) -> String = { Fmt.speed(it) },
) {
    val ns = LocalNs.current
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val maxV = max(1L, max(rx.maxOrNull() ?: 0, tx.maxOrNull() ?: 0))
    val animMax by animateFloatAsState(maxV.toFloat(), tween(500), label = "max")
    Canvas(
        modifier.fillMaxWidth().height(height).then(
            if (onTap != null) Modifier.pointerInput(rx.size) {
                detectTapGestures { o ->
                    if (rx.size > 1) onTap(((o.x / size.width) * (rx.size - 1)).toInt().coerceIn(0, rx.size - 1))
                }
            } else Modifier
        )
    ) {
        val w = size.width; val h = size.height - 4.dp.toPx()
        // grid
        for (i in 0..3) {
            val y = h * i / 3f
            drawLine(ns.chartGrid, Offset(0f, y), Offset(w, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        }
        fun series(values: List<Long>, color: Color) {
            if (values.size < 2) return
            val step = w / (values.size - 1)
            val pts = values.mapIndexed { i, v -> Offset(i * step, h - (v / animMax) * h * 0.92f) }
            val line = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val p0 = pts[i - 1]; val p1 = pts[i]
                    val cx = (p0.x + p1.x) / 2
                    cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                }
            }
            val fill = Path().apply { addPath(line); lineTo(w, h); lineTo(0f, h); close() }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0.0f)), 0f, h))
            drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(color, 4.dp.toPx(), pts.last())
            drawCircle(color.copy(alpha = 0.25f), 9.dp.toPx(), pts.last())
        }
        series(tx, ns.upload)
        series(rx, ns.download)
        if (selected != null && rx.size > 1) {
            val x = w * selected / (rx.size - 1)
            drawLine(labelColor, Offset(x, 0f), Offset(x, h), 1.5.dp.toPx())
        }
        val label = measurer.measure(formatMax(maxV), TextStyle(fontSize = 10.sp, color = labelColor))
        drawText(label, topLeft = Offset(w - label.size.width - 4f, 2f))
    }
}

data class BarData(val label: String, val values: List<Float>)

/** Stacked bar chart; [colors] map to each value index. */
@Composable
fun StackedBarChart(
    bars: List<BarData>,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    height: Dp = 160.dp,
    selected: Int? = null,
    onTap: ((Int) -> Unit)? = null,
    showLabels: Boolean = true,
) {
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val maxV = max(1f, bars.maxOfOrNull { it.values.sum() } ?: 1f)
    val progress by animateFloatAsState(1f, tween(700), label = "bars")
    Canvas(
        modifier.fillMaxWidth().height(height).then(
            if (onTap != null) Modifier.pointerInput(bars.size) {
                detectTapGestures { o -> if (bars.isNotEmpty()) onTap((o.x / (size.width / bars.size)).toInt().coerceIn(0, bars.size - 1)) }
            } else Modifier
        )
    ) {
        if (bars.isEmpty()) return@Canvas
        val labelH = if (showLabels) 18.dp.toPx() else 0f
        val h = size.height - labelH
        val slot = size.width / bars.size
        val bw = (slot * 0.62f).coerceAtMost(28.dp.toPx())
        val r = CornerRadius(bw / 3, bw / 3)
        bars.forEachIndexed { i, b ->
            val x = i * slot + (slot - bw) / 2
            drawRoundRect(track, Offset(x, 0f), Size(bw, h), r)
            var y = h
            val total = b.values.sum()
            val alpha = if (selected == null || selected == i) 1f else 0.4f
            b.values.forEachIndexed { k, v ->
                if (v <= 0f) return@forEachIndexed
                val bh = (v / maxV) * h * progress
                y -= bh
                drawRoundRect(colors[k % colors.size].copy(alpha = alpha), Offset(x, y), Size(bw, bh), if (total == v || k == b.values.lastIndex) r else CornerRadius.Zero)
            }
            if (showLabels && (bars.size <= 12 || i % (bars.size / 7 + 1) == 0)) {
                val t = measurer.measure(b.label, TextStyle(fontSize = 10.sp, color = labelColor))
                drawText(t, topLeft = Offset(i * slot + (slot - t.size.width) / 2, h + 4.dp.toPx()))
            }
        }
    }
}

/** Donut chart with an optional center slot. */
@Composable
fun DonutChart(slices: List<Pair<Float, Color>>, modifier: Modifier = Modifier, size: Dp = 120.dp, thickness: Dp = 14.dp, center: @Composable () -> Unit = {}) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val progress by animateFloatAsState(1f, tween(800), label = "donut")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = thickness.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            val total = slices.sumOf { it.first.toDouble() }.toFloat()
            if (total <= 0f) return@Canvas
            var start = -90f
            for ((v, c) in slices) {
                val sweep = v / total * 360f * progress
                if (sweep > 0.5f) drawArc(c, start, (sweep - 2f).coerceAtLeast(0.5f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                start += sweep
            }
        }
        center()
    }
}

/** Circular score indicator (0..100). */
@Composable
fun ScoreRing(score: Int, color: Color, modifier: Modifier = Modifier, size: Dp = 72.dp, center: @Composable () -> Unit = {}) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val anim by animateFloatAsState(score / 100f, tween(900), label = "score")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val s = 7.dp.toPx()
            drawArc(track, 135f, 270f, false, Offset(s / 2, s / 2), Size(this.size.width - s, this.size.height - s), style = Stroke(s, cap = StrokeCap.Round))
            drawArc(color, 135f, 270f * anim, false, Offset(s / 2, s / 2), Size(this.size.width - s, this.size.height - s), style = Stroke(s, cap = StrokeCap.Round))
        }
        center()
    }
}

/** Horizontal progress bar with rounded ends; turns warning/blocked color past thresholds. */
@Composable
fun UsageBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val anim by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(700), label = "bar")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (anim > 0f) drawRoundRect(color, size = Size(size.width * anim, size.height), cornerRadius = r)
    }
}

/** Semi-circular speed gauge. */
@Composable
fun SpeedGauge(fraction: Float, color: Color, modifier: Modifier = Modifier, size: Dp = 200.dp, center: @Composable () -> Unit = {}) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val anim by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "gauge")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val s = 16.dp.toPx()
            val tl = Offset(s / 2, s / 2)
            val sz = Size(this.size.width - s, this.size.height - s)
            drawArc(track, 150f, 240f, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round))
            drawArc(Brush.sweepGradient(listOf(color.copy(alpha = 0.4f), color, color.copy(alpha = 0.4f))), 150f, 240f * anim, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round))
            val angle = Math.toRadians((150 + 240 * anim).toDouble())
            val r = sz.width / 2
            val c = Offset(this.size.width / 2, this.size.height / 2)
            drawCircle(color, s / 1.6f, Offset(c.x + (r * cos(angle)).toFloat(), c.y + (r * sin(angle)).toFloat()))
        }
        center()
    }
}

data class MapPoint(val lat: Double, val lon: Double, val weight: Float, val color: Color)

/** Dot-matrix world map with glowing connection points and arcs from [home]. */
@Composable
fun DotWorldMap(points: List<MapPoint>, modifier: Modifier = Modifier, home: Pair<Double, Double>? = null) {
    val land = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val arcColor = LocalNs.current.download
    val mask = remember { WorldMapData.ROWS.map { r -> BooleanArray(r.length) { r[it] == '1' } } }
    Canvas(modifier.fillMaxWidth().height(200.dp)) {
        val cols = WorldMapData.WIDTH; val rows = WorldMapData.HEIGHT
        val cell = minOf(size.width / cols, size.height / rows)
        val ox = (size.width - cell * cols) / 2; val oy = (size.height - cell * rows) / 2
        val dot = cell * 0.32f
        for (r in 0 until rows) for (c in 0 until cols) if (mask[r][c]) drawCircle(land, dot, Offset(ox + (c + 0.5f) * cell, oy + (r + 0.5f) * cell))
        fun project(lat: Double, lon: Double): Offset {
            val x = ((lon + 180) / 360 * cols).toFloat()
            val y = ((WorldMapData.LAT_TOP - lat) / (WorldMapData.LAT_TOP - WorldMapData.LAT_BOTTOM) * rows).toFloat()
            return Offset(ox + x * cell, oy + y.coerceIn(0f, rows.toFloat()) * cell)
        }
        val h = home?.let { project(it.first, it.second) }
        val maxW = points.maxOfOrNull { it.weight } ?: 1f
        for (p in points) {
            val o = project(p.lat, p.lon)
            if (h != null) drawArcLine(h, o, arcColor.copy(alpha = 0.35f))
        }
        for (p in points) {
            val o = project(p.lat, p.lon)
            val rad = cell * (0.8f + 1.6f * (p.weight / maxW))
            drawCircle(p.color.copy(alpha = 0.18f), rad * 2.2f, o)
            drawCircle(p.color.copy(alpha = 0.35f), rad * 1.4f, o)
            drawCircle(p.color, rad * 0.7f, o)
        }
        if (h != null) {
            drawCircle(Color.White, cell * 1.1f, h)
            drawCircle(arcColor, cell * 0.8f, h)
        }
    }
}

private fun DrawScope.drawArcLine(a: Offset, b: Offset, color: Color) {
    val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2 - (kotlin.math.abs(a.x - b.x) * 0.25f).coerceAtLeast(10f))
    val p = Path().apply { moveTo(a.x, a.y); quadraticTo(mid.x, mid.y, b.x, b.y) }
    drawPath(p, color, style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
}
