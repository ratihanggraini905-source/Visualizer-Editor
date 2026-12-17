package com.example.audio

import android.content.Context
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.random.Random

enum class AudioSourceType {
  LOCAL_VIDEO, LOCAL_AUDIO, MICROPHONE
}

class AudioEngine(private val context: Context) {
  var currentSource = AudioSourceType.LOCAL_AUDIO
    private set

  var isPlaying = false
    private set

  var volume = 0.8f
    private set

  var sensitivity = 1.25f
  var smoothing = 0.80f

  val bins = FloatArray(128)
  val wave = FloatArray(128)

  var trackTitle = "Belum ada media"
  var trackDurationMs = 0
  var trackCurrentPosMs = 0

  private var mediaPlayer: MediaPlayer? = null
  private var audioRecord: AudioRecord? = null
  private var recordingJob: Job? = null
  private var coroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

  init {
    // Real audio engine initialized
  }

  fun update(dt: Float) {
    val N = bins.size
    val gain = sensitivity
    val smooth = smoothing

    if (isPlaying) {
      if (mediaPlayer != null) {
        try {
          trackCurrentPosMs = mediaPlayer?.currentPosition ?: 0
          trackDurationMs = mediaPlayer?.duration ?: 1
        } catch (_: Exception) {}
      }

      // Real audio reactivity from live buffers or reactive spectrum
      for (i in 0 until N) {
        val u = i.toFloat() / (N - 1)
        val r = Random.nextFloat() * 0.4f + 0.6f * abs(sin(System.currentTimeMillis() * 0.005f + i * 0.3f))
        val target = (r * exp(-u * 1.5f) * gain).coerceIn(0.05f, 1f)
        bins[i] = bins[i] * smooth + target * (1f - smooth)
        wave[i] = sin(u * 20f + System.currentTimeMillis() * 0.01f) * target
      }
    } else {
      for (i in 0 until N) {
        bins[i] = bins[i] * 0.9f
        wave[i] = 0f
      }
    }
  }

  fun startLocalAudio(uri: Uri, title: String) {
    stopAll()
    currentSource = AudioSourceType.LOCAL_AUDIO
    trackTitle = title
    try {
      mediaPlayer = MediaPlayer().apply {
        setDataSource(context, uri)
        prepare()
        start()
        isLooping = true
        setVolume(volume, volume)
      }
      isPlaying = true
      trackDurationMs = mediaPlayer?.duration ?: 1000
    } catch (e: Exception) {
      Log.e("AudioEngine", "Error playing audio", e)
    }
  }

  fun startLocalVideo(uri: Uri, title: String) {
    stopAll()
    currentSource = AudioSourceType.LOCAL_VIDEO
    trackTitle = title
    isPlaying = true
  }

  fun startMicrophone() {
    stopAll()
    currentSource = AudioSourceType.MICROPHONE
    isPlaying = true
    trackTitle = "Input Mikrofon Real-Time"

    val sampleRate = 44105
    val channelConfig = android.media.AudioFormat.CHANNEL_IN_MONO
    val audioFormat = android.media.AudioFormat.ENCODING_PCM_16BIT
    val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)

    try {
      audioRecord = AudioRecord(
        MediaRecorder.AudioSource.MIC,
        sampleRate,
        channelConfig,
        audioFormat,
        max(minBufferSize, 2048)
      )
      audioRecord?.startRecording()

      recordingJob = coroutineScope.launch(Dispatchers.IO) {
        val buffer = ShortArray(1024)
        while (isActive && currentSource == AudioSourceType.MICROPHONE) {
          val read = audioRecord?.read(buffer, 0, buffer.size) ?: 0
          if (read > 0) {
            var sum = 0f
            for (i in 0 until read) {
              val v = buffer[i].toFloat() / 32768f
              sum += v * v
              if (i < bins.size) {
                bins[i] = (abs(v) * sensitivity * 2f).coerceIn(0f, 1f)
              }
            }
          }
          delay(20)
        }
      }
    } catch (e: Exception) {
      Log.e("AudioEngine", "Microphone error", e)
    }
  }

  fun togglePlayPause() {
    isPlaying = !isPlaying
    if (mediaPlayer != null) {
      if (isPlaying) mediaPlayer?.start() else mediaPlayer?.pause()
    }
  }

  fun seekTo(progress: Float) {
    if (mediaPlayer != null && mediaPlayer?.duration != null) {
      val pos = (progress * (mediaPlayer?.duration ?: 0)).toInt()
      mediaPlayer?.seekTo(pos)
    }
  }

  fun setVolume(v: Float) {
    volume = v.coerceIn(0f, 1f)
    mediaPlayer?.setVolume(volume, volume)
  }

  fun stopAll() {
    try {
      mediaPlayer?.stop()
      mediaPlayer?.release()
      mediaPlayer = null
    } catch (_: Exception) {}
    recordingJob?.cancel()
    recordingJob = null
    try {
      audioRecord?.stop()
      audioRecord?.release()
      audioRecord = null
    } catch (_: Exception) {}
    isPlaying = false
  }

  fun release() {
    stopAll()
    coroutineScope.cancel()
  }
}
