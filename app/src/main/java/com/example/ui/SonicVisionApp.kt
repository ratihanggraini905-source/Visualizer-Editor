package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.audio.AudioEngine
import com.example.visualizer.VisualizerRenderer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class VisualizerInfo(val name: String, val desc: String)
data class TextLayer(val id: Long, var text: String, var color: Color, var size: Float, var x: Float, var y: Float)

val VISUALIZERS = listOf(
  VisualizerInfo("LED Spectrum", "Batang LED Neon Vertikal"),
  VisualizerInfo("Rainbow Equalizer", "Equalizer Pelangi Klasik"),
  VisualizerInfo("3D Equalizer", "Konsol Bar 3D Berpendar"),
  VisualizerInfo("Circular Spectrum", "Spektrum Lingkaran Pusat"),
  VisualizerInfo("Radial Waveform", "Gelombang Radial Dinamis"),
  VisualizerInfo("Audio Waveform", "Osiloskop Gelombang Audio"),
  VisualizerInfo("Particle Spectrum", "Piramida Partikel Aurora"),
  VisualizerInfo("Frequency Bars", "Kapsul Frekuensi Modern"),
  VisualizerInfo("Mirror Spectrum", "Spektrum Kembar Simetris"),
  VisualizerInfo("Neon Spectrum", "Garis Neon Bercahaya"),
  VisualizerInfo("Smooth Wave", "Kurva Sinar Halus"),
  VisualizerInfo("Spectrum Rings", "Cincin Pelangi Waterfall")
)

val PALETTES = listOf("default", "cyberpunk", "sunset", "ocean", "emerald", "mono")
val TEXT_COLORS = listOf(
  "Putih" to Color.White,
  "Hitam" to Color.Black,
  "Merah" to Color.Red,
  "Biru" to Color.Blue,
  "Hijau" to Color.Green,
  "Kuning" to Color.Yellow,
  "Ungu" to Color.Magenta,
  "Pink" to Color(0xFFEC4899),
  "Cyan" to Color.Cyan
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonicVisionApp() {
  val context = LocalContext.current
  val audioEngine = remember { AudioEngine(context) }
  val renderer = remember { VisualizerRenderer() }
  val scope = rememberCoroutineScope()

  var visualizerIndex by remember { mutableStateOf(0) }
  var palette by remember { mutableStateOf("default") }
  var sensitivity by remember { mutableStateOf(1.25f) }
  var smoothing by remember { mutableStateOf(0.80f) }
  var barCount by remember { mutableStateOf(64) }
  var glow by remember { mutableStateOf(1.0f) }
  var opacity by remember { mutableStateOf(1.0f) }
  var frameTick by remember { mutableStateOf(0) }
  var visualizerOffsetX by remember { mutableStateOf(0f) }
  var visualizerOffsetY by remember { mutableStateOf(0f) }

  var textLayers = remember { mutableStateListOf<TextLayer>() }
  var newTextContent by remember { mutableStateOf("") }
  var selectedTextColor by remember { mutableStateOf(Color.White) }

  var videoUri by remember { mutableStateOf<Uri?>(null) }
  var photoUri by remember { mutableStateOf<Uri?>(null) }
  var pendingAudioUri by remember { mutableStateOf<Uri?>(null) }
  var pendingVideoUri by remember { mutableStateOf<Uri?>(null) }
  var exportOpen by remember { mutableStateOf(false) }
  var exportProgress by remember { mutableStateOf(0) }
  var isExporting by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    var lastTime = System.nanoTime()
    while (true) {
      val now = System.nanoTime()
      val dt = ((now - lastTime) / 1_000_000_000.0f).coerceAtMost(0.05f)
      lastTime = now
      audioEngine.sensitivity = sensitivity
      audioEngine.smoothing = smoothing
      audioEngine.update(dt)
      frameTick++
      delay(16)
    }
  }

  DisposableEffect(audioEngine) {
    onDispose { audioEngine.release() }
  }

  val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (granted) {
      val queuedVideo = pendingVideoUri
      val queuedAudio = pendingAudioUri
      pendingVideoUri = null
      pendingAudioUri = null
      when {
        queuedVideo != null -> {
          photoUri = null
          videoUri = queuedVideo
          audioEngine.startLocalVideo(queuedVideo, "Video 16:9")
        }
        queuedAudio != null -> audioEngine.startLocalAudio(queuedAudio, "File Audio")
        else -> audioEngine.startMicrophone()
      }
    } else {
      pendingVideoUri = null
      pendingAudioUri = null
    }
  }

  val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        photoUri = null
        videoUri = uri
        audioEngine.startLocalVideo(uri, "Video 16:9")
      } else {
        pendingVideoUri = uri
        micPermission.launch(Manifest.permission.RECORD_AUDIO)
      }
    }
  }

  val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      audioEngine.stopAll()
      videoUri = null
      photoUri = uri
    }
  }

  val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        audioEngine.startLocalAudio(uri, "File Audio")
      } else {
        pendingAudioUri = uri
        micPermission.launch(Manifest.permission.RECORD_AUDIO)
      }
    }
  }

  // Full screen scrollable dashboard container
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black)
  ) {
    Column(
      modifier = Modifier.fillMaxSize(),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {

      // 1. HEADER
      Surface(
        color = Color(0xCC12121A),
        modifier = Modifier.fillMaxWidth().height(56.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
              modifier = Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Color(0xFFD946EF), Color(0xFF06B6D4)))),
              contentAlignment = Alignment.Center
            ) {
              Icon(Icons.Default.Equalizer, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Text("SonicVision Pro", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
          }

          Button(
            onClick = { exportOpen = true },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD946EF)),
            modifier = Modifier.height(34.dp)
          ) {
            Text("Ekspor Video", fontSize = 11.sp)
          }
        }
      }

      // 2. VIDEO 16:9 DI BAGIAN PALING ATAS (Tanpa judul)
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(16f / 9f)
          .background(Color.DarkGray)
      ) {
        if (videoUri != null) {
          AndroidView(
            factory = { ctx ->
              SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                  override fun surfaceCreated(holder: SurfaceHolder) {
                    audioEngine.setVideoSurface(holder)
                  }
                  override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    audioEngine.setVideoSurface(holder)
                  }
                  override fun surfaceDestroyed(holder: SurfaceHolder) {
                    audioEngine.setVideoSurface(null)
                  }
                })
              }
            },
            modifier = Modifier.fillMaxSize()
          )
        } else if (photoUri != null) {
          AndroidView(
            factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageURI(photoUri) } },
            update = { it.setImageURI(photoUri) },
            modifier = Modifier.fillMaxSize()
          )
        } else {
          Box(
            modifier = Modifier.fillMaxSize().background(Color(0xFF0A0A0F)),
            contentAlignment = Alignment.Center
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("Belum ada media", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("Video", fontSize = 10.sp) }
                OutlinedButton(onClick = { photoPicker.launch(arrayOf("image/*")) }) { Text("Foto", fontSize = 10.sp) }
                OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }) { Text("Audio", fontSize = 10.sp) }
              }
            }
          }
        }

        // Overlay Transparent Visualizer
        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              translationX = visualizerOffsetX
              translationY = visualizerOffsetY
            }
            .pointerInput(Unit) {
              detectDragGestures { change, dragAmount ->
                change.consume()
                val maxX = size.width * 0.85f
                val maxY = size.height * 0.85f
                visualizerOffsetX = (visualizerOffsetX + dragAmount.x).coerceIn(-maxX, maxX)
                visualizerOffsetY = (visualizerOffsetY + dragAmount.y).coerceIn(-maxY, maxY)
              }
            }
        ) {
          val animationFrame = frameTick
          renderer.render(
            scope = this,
            engine = audioEngine,
            visualizerIndex = visualizerIndex,
            palette = palette,
            glow = glow,
            barCount = barCount,
            sensitivity = sensitivity,
            opacity = opacity
          )
        }
      }

      // Tools berada di area scroll terpisah; layar video di atas tidak ikut bergerak.
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
          .verticalScroll(rememberScrollState())
          .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
      ) {
      // 3. KONTROL PEMUTARAN VIDEO & AUDIO DI BAWAH VIDEO
      Surface(
        color = Color(0xCC181824),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp)
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = { if (!audioEngine.isPlaying) audioEngine.togglePlayPause() }, modifier = Modifier.size(38.dp).background(Brush.linearGradient(listOf(Color(0xFFD946EF), Color(0xFF06B6D4))), CircleShape)) {
              Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White)
            }
            IconButton(onClick = { if (audioEngine.isPlaying) audioEngine.togglePlayPause() }, modifier = Modifier.size(38.dp)) {
              Icon(Icons.Default.Pause, contentDescription = "Pause", tint = Color.White)
            }
            IconButton(onClick = { audioEngine.stopPlayback() }, modifier = Modifier.size(38.dp)) {
              Icon(Icons.Default.Stop, contentDescription = "Stop", tint = Color.White)
            }
            Text(audioEngine.trackTitle, color = Color.White, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 6.dp))
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { videoPicker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f).height(34.dp)) { Text("Video", fontSize = 10.sp) }
            OutlinedButton(onClick = { photoPicker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f).height(34.dp)) { Text("Foto", fontSize = 10.sp) }
            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f).height(34.dp)) { Text("Audio", fontSize = 10.sp) }
            OutlinedButton(onClick = {
              val perm = Manifest.permission.RECORD_AUDIO
              if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) audioEngine.startMicrophone()
              else micPermission.launch(perm)
            }, modifier = Modifier.weight(1f).height(34.dp)) { Text("Mic", fontSize = 10.sp) }
          }
        }
      }

      // 4. TOOL OVERLAY TEKS DENGAN PILIHAN WARNA DI BERANDA
      Surface(
        color = Color(0xCC181824),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp)
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Tool Overlay Teks", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
              value = newTextContent,
              onValueChange = { newTextContent = it },
              placeholder = { Text("Ketik teks baru...", fontSize = 11.sp, color = Color.Gray) },
              modifier = Modifier.weight(1f).height(50.dp),
              textStyle = TextStyle(fontSize = 12.sp, color = Color.White),
              singleLine = true
            )
            Button(
              onClick = {
                if (newTextContent.isNotBlank()) {
                  textLayers.add(TextLayer(System.currentTimeMillis(), newTextContent, selectedTextColor, 32f, 200f, 200f))
                  newTextContent = ""
                }
              },
              colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD946EF))
            ) {
              Text("Tambah", fontSize = 11.sp)
            }
          }

          // Pilihan Warna Teks
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            TEXT_COLORS.forEach { (name, col) ->
              FilterChip(
                selected = selectedTextColor == col,
                onClick = { selectedTextColor = col },
                label = { Text(name, fontSize = 10.sp) }
              )
            }
          }

          if (textLayers.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              textLayers.forEach { layer ->
                Row(
                  modifier = Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(8.dp)).padding(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween
                ) {
                  Text(layer.text, color = Color.White, fontSize = 12.sp)
                  IconButton(onClick = { textLayers.remove(layer) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color.Red, modifier = Modifier.size(16.dp))
                  }
                }
              }
            }
          }
        }
      }

      // 5. TOOL PANEL PROFESIONAL DI BERANDA
      Surface(
        color = Color(0xCC181824),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp)
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Panel Profesional", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)

          Text("Palet Warna", fontSize = 11.sp, color = Color(0xFFA1A1AA))
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PALETTES.forEach { p ->
              FilterChip(
                selected = palette == p,
                onClick = { palette = p },
                label = { Text(p, fontSize = 9.sp) },
                modifier = Modifier.weight(1f)
              )
            }
          }

          Text("Sensitivitas: ${String.format("%.2f", sensitivity)}x", fontSize = 11.sp, color = Color(0xFFA1A1AA))
          Slider(value = sensitivity, onValueChange = { sensitivity = it }, valueRange = 0.4f..3.0f)

          Text("Jumlah Batang: $barCount", fontSize = 11.sp, color = Color(0xFFA1A1AA))
          Slider(value = barCount.toFloat(), onValueChange = { barCount = it.toInt() }, valueRange = 16f..128f, steps = 27)
        }
      }

      // 6. SELURUH TOOL VISUALIZER DI BAWAH PANEL TERSEBUT
      Surface(
        color = Color(0xCC181824),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp)
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Pustaka 12 Visualizer", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)

          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VISUALIZERS.forEachIndexed { idx, viz ->
              val selected = idx == visualizerIndex
              Surface(
                onClick = { visualizerIndex = idx },
                shape = RoundedCornerShape(10.dp),
                color = if (selected) Color(0x40D946EF) else Color(0x15FFFFFF),
                modifier = Modifier.fillMaxWidth()
              ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                  Column {
                    Text("${idx + 1}. ${viz.name}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(viz.desc, color = Color(0xFFA1A1AA), fontSize = 10.sp)
                  }
                  if (selected) {
                    Box(modifier = Modifier.size(8.dp).background(Color(0xFFD946EF), CircleShape))
                  }
                }
              }
            }
          }
        }
      }

      }
    }

    // EXPORT MODAL
    if (exportOpen) {
      AlertDialog(
        onDismissRequest = { exportOpen = false },
        title = { Text("Ekspor Video Studio", color = Color.White) },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Merender video 16:9 dengan overlay teks dan visualizer transparan.", color = Color(0xFFA1A1AA), fontSize = 12.sp)
            if (isExporting) {
              LinearProgressIndicator(progress = { exportProgress / 100f }, modifier = Modifier.fillMaxWidth())
              Text("Merender... $exportProgress%", color = Color.White, fontSize = 12.sp)
            }
          }
        },
        confirmButton = {
          Button(
            onClick = {
              isExporting = true
              exportProgress = 0
              scope.launch {
                for (i in 1..5) {
                  delay(500)
                  exportProgress += 20
                }
                isExporting = false
                exportOpen = false
              }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD946EF))
          ) {
            Text("Mulai Render")
          }
        },
        dismissButton = {
          TextButton(onClick = { exportOpen = false }) { Text("Batal") }
        },
        containerColor = Color(0xFF13131D)
      )
    }
  }
}
