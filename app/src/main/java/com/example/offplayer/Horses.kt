// Caminho: app/src/main/java/com/example/offplayer/Horses.kt
package com.example.offplayer

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.*
import kotlin.random.Random

val LocalHorses = compositionLocalOf { false }

private val horseColors = listOf(
    Color(0xFF00B7FF), // azul neon
    Color(0xFFFF1F3D), // vermelho intenso
    Color(0xFFFFC400), // amarelo ouro
    Color(0xFF00C97B), // verde esmeralda
    Color(0xFFA63CFF), // roxo elétrico
    Color(0xFFFF6A00), // laranja fogo
    Color(0xFF00F0FF)  // ciano
)

private class Horse(index: Int) {
    var x = index / 4f               // posição horizontal de 0 a 1
    var dir = if (index % 2 == 0) 1f else -1f
    var jump = 1f                    // 0 = saiu do chão, 1 = pousou
    var color = index
    var power = 1f                   // altura do pulo
    val speed = 0.12f + Random.nextFloat() * 0.14f
}

class HorseShow {
    private val horses = List(5) { Horse(it) }

    fun update(dt: Float, beat: Boolean, playing: Boolean) {
        horses.forEach { h ->
            if (playing) {
                if (beat) {
                    h.jump = 0f
                    h.color = (h.color + 1) % horseColors.size
                    h.power = 0.6f + Random.nextFloat() * 0.4f
                }
                h.x += h.dir * h.speed * dt
                if (h.x >= 1f) { h.x = 1f; h.dir = -1f }
                if (h.x <= 0f) { h.x = 0f; h.dir = 1f }
            }
            // ao pausar, termina o pulo no ar e fica parado no chão
            h.jump = (h.jump + dt / 0.38f).coerceAtMost(1f)
        }
    }

    fun draw(scope: DrawScope) = with(scope) {
        val s = min(size.width / 5.5f, size.height * 0.6f) / 100f
        horses.forEach { h ->
            val air = sin(PI.toFloat() * h.jump).coerceAtLeast(0f)
            val tilt = if (h.jump < 1f) -14f * cos(PI.toFloat() * h.jump) else 0f
            val left = h.x * (size.width - 100f * s)
            val top = size.height - 82f * s - air * h.power * (size.height - 96f * s)
            withTransform({
                translate(left, top)
                scale(s, s, Offset.Zero)
                scale(h.dir, 1f, Offset(50f, 40f))
                rotate(tilt, Offset(50f, 40f))
            }) { horse(horseColors[h.color], air) }
        }
    }
}

// Cavalo vetorial num espaço de 100 x 80, olhando para a direita
private fun DrawScope.horse(color: Color, air: Float) {
    fun leg(hip: Float, side: Float, c: Color) {
        val knee = Offset(hip + side * 7f * air, 64f - 3f * air)
        val foot = Offset(hip + side * 14f * air, 77f - 11f * air)
        drawLine(c, Offset(hip, 49f), knee, 6f, StrokeCap.Round)
        drawLine(c, knee, foot, 4.5f, StrokeCap.Round)
        drawCircle(Color.White, 2.8f, foot)
    }
    val shade = color.copy(alpha = 0.6f)
    leg(32f, -1f, shade)
    leg(66f, 1f, shade)

    val tail = Path().apply { moveTo(22f, 36f); quadraticTo(0f, 30f, 6f, 62f - 20f * air) }
    drawPath(tail, color, style = Stroke(7f, cap = StrokeCap.Round))
    drawOval(color, Offset(18f, 30f), Size(56f, 27f))

    val neckAndHead = Path().apply {
        moveTo(56f, 36f); lineTo(72f, 10f); lineTo(75f, 0f); lineTo(80f, 9f)
        lineTo(91f, 16f); lineTo(98f, 27f); lineTo(92f, 32f); lineTo(81f, 25f)
        lineTo(73f, 47f); close()
    }
    drawPath(neckAndHead, color)

    val mane = Path().apply { moveTo(73f, 8f); quadraticTo(57f, 14f, 54f, 35f) }
    drawPath(mane, Color.White.copy(alpha = 0.75f), style = Stroke(5f, cap = StrokeCap.Round))
    drawCircle(Color.Black, 2f, Offset(83f, 17f))

    leg(26f, -1f, color)
    leg(61f, 1f, color)
}
