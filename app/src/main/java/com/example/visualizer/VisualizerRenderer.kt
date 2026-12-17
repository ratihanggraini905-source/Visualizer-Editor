package com.example.visualizer

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.audio.AudioEngine
import kotlin.math.*

class VisualizerRenderer {

  fun render(
    scope: DrawScope,
    engine: AudioEngine,
    visualizerIndex: Int,
    palette: String,
    glow: Float,
    barCount: Int,
    sensitivity: Float,
    opacity: Float
  ) {
    val w = scope.size.width
    val h = scope.size.height

    val colorList = getPaletteColors(palette)

    when (visualizerIndex) {
      0 -> renderLed(scope, engine, w, h, colorList, barCount, sensitivity, glow, opacity)
      1 -> renderRainbow(scope, engine, w, h, colorList, barCount, sensitivity, opacity)
      2 -> renderEq3D(scope, engine, w, h, colorList, sensitivity, glow, opacity)
      3 -> renderCircular(scope, engine, w, h, colorList, barCount, sensitivity, glow, opacity)
      4 -> renderRadial(scope, engine, w, h, colorList, sensitivity, glow, opacity)
      5 -> renderWaveform(scope, engine, w, h, colorList, sensitivity, glow, opacity)
      6 -> renderParticle(scope, engine, w, h, colorList, sensitivity, glow, opacity)
      7 -> renderBars(scope, engine, w, h, colorList, sensitivity, opacity)
      8 -> renderMirror(scope, engine, w, h, colorList, barCount, sensitivity, opacity)
      9 -> renderNeon(scope, engine, w, h, colorList, sensitivity, glow, opacity)
      10 -> renderSmooth(scope, engine, w, h, colorList, sensitivity, glow, opacity)
      11 -> renderRings(scope, engine, w, h, colorList, sensitivity, glow, opacity)
    }
  }

  private fun getPaletteColors(palette: String): List<Color> {
    return when (palette) {
      "cyberpunk" -> listOf(Color(0xFF00F5FF), Color(0xFF7000FF), Color(0xFFFF00AA))
      "sunset" -> listOf(Color(0xFFFFE57F), Color(0xFFFF6D00), Color(0xFFD500F9))
      "ocean" -> listOf(Color(0xFFA5F3FC), Color(0xFF0EA5E9), Color(0xFF1E3A8A))
      "emerald" -> listOf(Color(0xFFD9F99D), Color(0xFF22C55E), Color(0xFF065F46))
      "mono" -> listOf(Color(0xFFFFFFFF), Color(0xFFA1A1AA), Color(0xFF52525B))
      else -> listOf(Color(0xFFEF4444), Color(0xFFFACC15), Color(0xFF22C55E), Color(0xFF06B6D4), Color(0xFFA855F7))
    }
  }

  private fun bandValue(engine: AudioEngine, index: Int, count: Int): Float {
    val last = engine.bins.lastIndex
    if (last <= 0 || count <= 1) return engine.bins[0]
    val sourceIndex = (index.toFloat() / (count - 1) * last).roundToInt().coerceIn(0, last)
    return engine.bins[sourceIndex]
  }

  private fun sampleColor(colors: List<Color>, t: Float): Color {
    val clamped = t.coerceIn(0f, 1f)
    val idx = clamped * (colors.size - 1)
    val i = idx.toInt()
    val f = idx - i
    if (i >= colors.size - 1) return colors.last()
    val c1 = colors[i]
    val c2 = colors[i + 1]
    return Color(
      red = c1.red + (c2.red - c1.red) * f,
      green = c1.green + (c2.green - c1.green) * f,
      blue = c1.blue + (c2.blue - c1.blue) * f,
      alpha = c1.alpha + (c2.alpha - c1.alpha) * f
    )
  }

  private fun renderLed(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, count: Int, sens: Float, glow: Float, opacity: Float) {
    val c = count.coerceAtMost(engine.bins.size)
    val slotW = w / c
    val barW = slotW * 0.75f
    for (i in 0 until c) {
      val val_ = (bandValue(engine, i, c) * sens).coerceIn(0f, 1f)
      val barH = val_ * h * 0.75f
      val x = i * slotW + (slotW - barW) * 0.5f
      val y = h - barH - 20f
      val col = sampleColor(colors, i.toFloat() / c).copy(alpha = opacity)
      scope.drawRoundRect(color = col, topLeft = Offset(x, y), size = Size(barW, barH), cornerRadius = CornerRadius(4f))
    }
  }

  private fun renderRainbow(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, count: Int, sens: Float, opacity: Float) {
    val c = count.coerceAtMost(engine.bins.size)
    val slotW = w / c
    for (i in 0 until c) {
      val val_ = (bandValue(engine, i, c) * sens).coerceIn(0f, 1f)
      val barH = val_ * h * 0.7f
      val x = i * slotW
      val y = h - barH - 10f
      val col = sampleColor(colors, i.toFloat() / c).copy(alpha = opacity)
      scope.drawRect(color = col, topLeft = Offset(x + 1f, y), size = Size(slotW - 2f, barH))
    }
  }

  private fun renderEq3D(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, glow: Float, opacity: Float) {
    val count = 31.coerceAtMost(engine.bins.size)
    val slotW = w / count
    val barW = slotW * 0.65f
    for (i in 0 until count) {
      val val_ = (bandValue(engine, i, count) * sens).coerceIn(0f, 1f)
      val barH = val_ * h * 0.65f
      val x = i * slotW + (slotW - barW) * 0.5f
      val y = h * 0.85f - barH
      val col = sampleColor(colors, i.toFloat() / count).copy(alpha = opacity)
      scope.drawRect(color = col, topLeft = Offset(x, y), size = Size(barW, barH))
      if (barH > 0.8f) scope.drawRect(color = Color.White.copy(alpha = opacity), topLeft = Offset(x, y), size = Size(barW, 3f))
    }
  }

  private fun renderCircular(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, count: Int, sens: Float, glow: Float, opacity: Float) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    val r = min(w, h) * 0.22f
    val c = count.coerceAtMost(engine.bins.size)
    for (i in 0 until c) {
      val angle = (i.toFloat() / c) * PI.toFloat() * 2f
      val val_ = (bandValue(engine, i, c) * sens).coerceIn(0f, 1f)
      val len = val_ * (min(w, h) * 0.25f)
      val col = sampleColor(colors, i.toFloat() / c).copy(alpha = opacity)
      val x1 = cx + cos(angle) * r
      val y1 = cy + sin(angle) * r
      val x2 = cx + cos(angle) * (r + len)
      val y2 = cy + sin(angle) * (r + len)
      scope.drawLine(color = col, start = Offset(x1, y1), end = Offset(x2, y2), strokeWidth = 3f)
    }
  }

  private fun renderRadial(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, glow: Float, opacity: Float) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    val baseR = min(w, h) * 0.25f
    val path = Path()
    val data = engine.bins
    for (i in data.indices) {
      val angle = (i.toFloat() / data.size) * PI.toFloat() * 2f
      val r = baseR + data[i] * 80f * sens
      val x = cx + cos(angle) * r
      val y = cy + sin(angle) * r
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    scope.drawPath(path, color = sampleColor(colors, 0.3f).copy(alpha = opacity), style = Stroke(width = 2.5f))
  }

  private fun renderWaveform(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, glow: Float, opacity: Float) {
    val midY = h * 0.5f
    val path = Path()
    val data = engine.wave
    val sliceW = w / (data.size - 1).coerceAtLeast(1)
    for (i in data.indices) {
      val y = midY - data[i].coerceIn(-1f, 1f) * (h * 0.42f) * sens
      val x = i * sliceW
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    val waveColor = sampleColor(colors, 0.7f).copy(alpha = opacity)
    scope.drawPath(path, color = waveColor.copy(alpha = opacity * 0.28f), style = Stroke(width = 8f))
    scope.drawPath(path, color = waveColor, style = Stroke(width = 2.8f))
  }

  private fun renderParticle(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, glow: Float, opacity: Float) {
    val count = 40
    val slotW = w / count
    for (i in 0 until count) {
      val val_ = (bandValue(engine, i, count) * sens).coerceIn(0f, 1f)
      val x = i * slotW + slotW * 0.5f
      val y = h - (val_ * (h * 0.7f)) - 30f
      val radius = val_ * 10f
      if (radius <= 0.8f) continue
      val col = sampleColor(colors, i.toFloat() / count).copy(alpha = opacity)
      scope.drawCircle(color = col, radius = radius, center = Offset(x, y))
    }
  }

  private fun renderBars(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, opacity: Float) {
    val count = 36.coerceAtMost(engine.bins.size)
    val slotW = w / count
    val barW = slotW * 0.6f
    for (i in 0 until count) {
      val val_ = (bandValue(engine, i, count) * sens).coerceIn(0f, 1f)
      val barH = val_ * h * 0.7f
      val x = i * slotW + (slotW - barW) * 0.5f
      val y = h - barH - 20f
      val col = sampleColor(colors, i.toFloat() / count).copy(alpha = opacity)
      scope.drawRoundRect(color = col, topLeft = Offset(x, y), size = Size(barW, barH), cornerRadius = CornerRadius(barW * 0.5f))
    }
  }

  private fun renderMirror(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, count: Int, sens: Float, opacity: Float) {
    val midY = h * 0.5f
    val c = count.coerceAtMost(engine.bins.size)
    val slotW = w / c
    val barW = slotW * 0.7f
    for (i in 0 until c) {
      val val_ = (bandValue(engine, i, c) * sens).coerceIn(0f, 1f)
      val barH = val_ * h * 0.35f
      val x = i * slotW
      val col = sampleColor(colors, i.toFloat() / c).copy(alpha = opacity)
      scope.drawRect(color = col, topLeft = Offset(x + 1f, midY - barH), size = Size(barW - 2f, barH))
      scope.drawRect(color = col, topLeft = Offset(x + 1f, midY), size = Size(barW - 2f, barH))
    }
  }

  private fun renderNeon(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, glow: Float, opacity: Float) {
    val path = Path()
    val data = engine.bins
    val sliceW = w / data.size
    for (i in data.indices) {
      val val_ = (data[i] * sens).coerceIn(0f, 1f)
      val y = h - (val_ * (h * 0.7f)) - 20f
      val x = i * sliceW
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    scope.drawPath(path, color = sampleColor(colors, 0.2f).copy(alpha = opacity), style = Stroke(width = 4f))
  }

  private fun renderSmooth(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, glow: Float, opacity: Float) {
    val path = Path()
    val data = engine.bins
    val sliceW = w / (data.size - 1).coerceAtLeast(1)
    val points = data.indices.map { i ->
      val amplitude = data[i].coerceIn(0f, 1f) * sens
      Offset(i * sliceW, h * 0.78f - amplitude * h * 0.62f)
    }
    if (points.isNotEmpty()) {
      path.moveTo(points.first().x, points.first().y)
      for (i in 1 until points.size) {
        val previous = points[i - 1]
        val current = points[i]
        val midX = (previous.x + current.x) * 0.5f
        val midY = (previous.y + current.y) * 0.5f
        path.quadraticTo(previous.x, previous.y, midX, midY)
      }
      path.lineTo(points.last().x, points.last().y)
    }
    val smoothColor = sampleColor(colors, 0.8f).copy(alpha = opacity)
    scope.drawPath(path, color = smoothColor.copy(alpha = opacity * 0.22f), style = Stroke(width = 9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    scope.drawPath(path, color = smoothColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
  }
  private fun renderRings(scope: DrawScope, engine: AudioEngine, w: Float, h: Float, colors: List<Color>, sens: Float, glow: Float, opacity: Float) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    val maxR = min(w, h) * 0.4f
    for (r in 1..5) {
      val radius = (r / 5f) * maxR
      val val_ = (bandValue(engine, r - 1, 5) * sens).coerceIn(0f, 1f)
      val col = sampleColor(colors, r / 5f).copy(alpha = opacity)
      scope.drawCircle(color = col, radius = radius + val_ * 20f, center = Offset(cx, cy), style = Stroke(width = 2f + val_ * 6f))
    }
  }
}
