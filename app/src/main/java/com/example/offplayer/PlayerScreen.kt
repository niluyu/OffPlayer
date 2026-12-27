// Caminho: app/src/main/java/com/example/offplayer/PlayerScreen.kt
package com.example.offplayer

import android.graphics.BitmapFactory
import android.media.audiofx.Visualizer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin

private const val BARS = 32

@Composable
fun PlayerScreen(player: Player, canVisualize: Boolean) {
    var playing by remember { mutableStateOf(player.isPlaying) }
    var meta by remember { mutableStateOf(player.mediaMetadata) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var drag by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                playing = p.isPlaying
                meta = p.mediaMetadata
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            delay(250)
        }
    }

    val cover = remember(meta.artworkData) {
        meta.artworkData?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Bars(playing, canVisualize)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(120.dp).clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (cover != null) Image(cover, "Capa", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Default.Album, null, Modifier.size(80.dp), tint = colors.secondary)
            }
            Column(Modifier.padding(start = 16.dp)) {
                Text(
                    (meta.title ?: meta.displayTitle ?: "Sem título").toString(),
                    style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis
                )
                Text((meta.artist ?: "Artista desconhecido").toString(), color = colors.secondary, maxLines = 2)
            }
        }
        Spacer(Modifier.weight(1f))
        val max = duration.coerceAtLeast(1).toFloat()
        val shown = drag?.toLong() ?: position
        Slider(
            value = (drag ?: position.toFloat()).coerceIn(0f, max),
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { player.seekTo(it.toLong()); position = it.toLong() }
                drag = null
            },
            valueRange = 0f..max
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(time(shown))
            Text("-" + time(duration - shown))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBtn(Icons.Default.SkipPrevious, "Anterior") { player.seekToPrevious() }
            FilledIconButton({
                if (player.isPlaying) player.pause() else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                    player.prepare()
                    player.play()
                }
            }, Modifier.size(72.dp)) {
                Icon(
                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    "Tocar ou pausar", Modifier.size(40.dp)
                )
            }
            IconBtn(Icons.Default.SkipNext, "Próxima") { player.seekToNext() }
        }
    }
}

private fun time(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "%02d:%02d".format(s / 60, s % 60)
}

@Composable
private fun Bars(playing: Boolean, canVisualize: Boolean) {
    val color = MaterialTheme.colorScheme.primary
    val data = remember { FloatArray(BARS) }
    val lastReal = remember { longArrayOf(0L) }
    var levels by remember { mutableStateOf(FloatArray(BARS)) }
    val horsesOn = LocalHorses.current
    val horses = remember { HorseShow() }

    DisposableEffect(canVisualize, playing) {
        var vis: Visualizer? = null
        if (canVisualize && playing && PlaybackService.audioSessionId != 0) try {
            vis = Visualizer(PlaybackService.audioSessionId)
            vis.captureSize = Visualizer.getCaptureSizeRange()[1]
            vis.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer?, wave: ByteArray?, rate: Int) {}
                override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                    if (fft == null) return
                    for (i in 0 until BARS) {
                        val k = (2 * (1 + i * 3)).coerceAtMost(fft.size - 2)
                        val mag = hypot(fft[k].toFloat(), fft[k + 1].toFloat())
                        data[i] = (ln(1f + mag) / ln(128f)).coerceIn(0f, 1f)
                        if (mag > 1f) lastReal[0] = System.currentTimeMillis()
                    }
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)
            vis.enabled = true
        } catch (e: Exception) {
            // Aparelho bloqueou: usa a animação de fallback
        }
        onDispose { vis?.release() }
    }

    LaunchedEffect(playing) {
        var last = 0L
        var lastBeat = 0L
        var average = 0f
        while (true) withFrameMillis { t ->
            val real = System.currentTimeMillis() - lastReal[0] < 500
            val dt = if (last == 0L) 0f else ((t - last) / 1000f).coerceAtMost(0.05f)
            last = t
            // batida: pico nos graves; sem dados reais, ritmo fixo de 120 BPM
            val bass = (data[0] + data[1] + data[2] + data[3]) / 4f
            val since = t - lastBeat
            val beat = playing && if (real) {
                (since > 280 && bass > average * 1.12f + 0.02f) || since > 900
            } else since > 500
            average = average * 0.9f + bass * 0.1f
            if (beat) lastBeat = t
            horses.update(dt, beat, playing)
            levels = FloatArray(BARS) { i ->
                val target = when {
                    !playing -> 0.03f
                    real -> data[i]
                    else -> 0.15f + 0.6f * abs(sin(t / 260f + i * 0.55f) * sin(t / 610f + i * 0.21f))
                }
                levels[i] + (target - levels[i]) * 0.25f
            }
        }
    }

    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        val current = levels // lido sempre, para redesenhar a cada quadro
        if (horsesOn) {
            horses.draw(this)
            return@Canvas
        }
        val step = size.width / BARS
        current.forEachIndexed { i, level ->
            val h = (size.height * level).coerceAtLeast(4f)
            drawRoundRect(
                color, Offset(i * step, size.height - h), Size(step * 0.65f, h),
                CornerRadius(step / 3)
            )
        }
    }
}
