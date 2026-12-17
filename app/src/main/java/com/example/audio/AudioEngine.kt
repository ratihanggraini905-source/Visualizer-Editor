package com.example.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.media.MediaRecorder
import android.media.audiofx.Visualizer
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.*
import kotlin.math.*

enum class AudioSourceType {
  LOCAL_VIDEO, LOCAL_AUDIO, MICROPHONE
}

/**
 * Audio analysis engine.
 * MediaPlayer output is analyzed with Android's playback Visualizer effect.
 * Microphone input is analyzed with a 1024-point radix-2 FFT.
 */
class AudioEngine(private val context: Context) {
  @Volatile var currentSource = AudioSourceType.LOCAL_AUDIO
    private set
  @Volatile var isPlaying = false
    private set

  var volume = 0.8f
    private set
  var sensitivity = 1.25f
  var smoothing = 0.72f

  val bins = FloatArray(128)
  val wave = FloatArray(128)

  @Volatile var hasImportedAudio = false
    private set
  @Volatile var hasImportedVideo = false
    private set
  @Volatile var trackTitle = "Belum ada media"
  @Volatile var trackDurationMs = 0
  @Volatile var trackCurrentPosMs = 0

  private var audioPlayer: MediaPlayer? = null
  private var videoPlayer: MediaPlayer? = null
  @Volatile private var videoSurfaceHolder: SurfaceHolder? = null
  private var playbackVisualizer: Visualizer? = null
  private var audioRecord: AudioRecord? = null
  private var recordingJob: Job? = null
  @Volatile private var micCapturing = false
  private val coroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
  private val dataLock = Any()

  fun update(dt: Float) {
    if (!isPlaying) {
      val decay = exp(-dt.coerceAtLeast(0f) * 8f)
      synchronized(dataLock) {
        for (i in bins.indices) {
          bins[i] *= decay
          wave[i] *= decay
        }
      }
      return
    }

    (audioPlayer ?: videoPlayer)?.let { player ->
      try {
        trackCurrentPosMs = player.currentPosition
        trackDurationMs = player.duration.coerceAtLeast(1)
      } catch (_: IllegalStateException) {
        // Player may be preparing or already released.
      }
    }
  }

  fun startLocalAudio(uri: Uri, title: String) {
    stopMicrophoneOnly()
    releasePlaybackVisualizer()
    releaseAudioPlayer()
    currentSource = AudioSourceType.LOCAL_AUDIO
    hasImportedAudio = true
    trackTitle = title
    trackCurrentPosMs = 0
    trackDurationMs = 0
    try {
      val player = MediaPlayer()
      player.setDataSource(context, uri)
      player.setOnPreparedListener { mp ->
        mp.isLooping = true
        mp.setVolume(volume, volume)
        // Only this imported audio track drives the spectrum; video stays muted.
        videoPlayer?.let { video ->
          try { video.setVolume(0f, 0f); if (!video.isPlaying) video.start() } catch (_: Exception) {}
        }
        mp.start()
        isPlaying = true
        trackDurationMs = mp.duration.coerceAtLeast(1)
        attachPlaybackVisualizer(mp.audioSessionId)
      }
      audioPlayer = player
      player.prepareAsync()
    } catch (e: Exception) {
      Log.e("AudioEngine", "Unable to play local audio", e)
      releaseAudioPlayer()
      hasImportedAudio = false
      isPlaying = videoPlayer?.isPlaying == true
    }
  }
  /**
   * The same MediaPlayer instance renders the video to the UI Surface and
   * provides its audio session to Android's Visualizer effect.
   */
  fun setVideoSurface(holder: SurfaceHolder?) {
    videoSurfaceHolder = holder
    try {
      videoPlayer?.setDisplay(holder)
    } catch (e: Exception) {
      Log.e("AudioEngine", "Unable to attach video surface", e)
    }
  }

  fun startLocalVideo(uri: Uri, title: String) {
    stopMicrophoneOnly()
    releaseVideoPlayer()
    hasImportedVideo = true
    if (!hasImportedAudio) {
      releasePlaybackVisualizer()
      currentSource = AudioSourceType.LOCAL_VIDEO
      trackTitle = title
    }
    try {
      val player = MediaPlayer()
      player.setDataSource(context, uri)
      player.setDisplay(videoSurfaceHolder)
      player.setOnPreparedListener { mp ->
        mp.isLooping = true
        mp.setVolume(0f, 0f)
        mp.start()
        isPlaying = if (hasImportedAudio) audioPlayer?.isPlaying == true else true
        if (!hasImportedAudio) {
          trackDurationMs = mp.duration.coerceAtLeast(1)
          synchronized(dataLock) { bins.fill(0f); wave.fill(0f) }
        }
      }
      videoPlayer = player
      player.prepareAsync()
    } catch (e: Exception) {
      Log.e("AudioEngine", "Unable to play local video", e)
      releaseVideoPlayer()
      hasImportedVideo = false
      isPlaying = audioPlayer?.isPlaying == true
    }
  }
  private fun attachPlaybackVisualizer(sessionId: Int) {
    releasePlaybackVisualizer()
    try {
      val effect = Visualizer(sessionId)
      val captureRange = Visualizer.getCaptureSizeRange()
      val captureSize = min(captureRange[1], 1024)
      effect.captureSize = captureSize
      val rate = min(Visualizer.getMaxCaptureRate(), 20000)
      effect.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
        override fun onWaveFormDataCapture(
          visualizer: Visualizer,
          waveform: ByteArray,
          samplingRate: Int
        ) {
          synchronized(dataLock) {
            val step = waveform.size.toFloat() / wave.size
            for (i in wave.indices) {
              val index = (i * step).toInt().coerceIn(0, waveform.lastIndex)
              wave[i] = ((waveform[index].toInt() and 0xFF) - 128) / 128f
            }
          }
        }

        override fun onFftDataCapture(
          visualizer: Visualizer,
          fft: ByteArray,
          samplingRate: Int
        ) {
          updateSpectrumFromFft(fft)
        }
      }, rate, true, true)
      effect.enabled = true
      playbackVisualizer = effect
    } catch (e: Exception) {
      Log.e("AudioEngine", "Playback Visualizer unavailable", e)
    }
  }

  fun startMicrophone() {
    // Never stop or replace media already imported by the user.
    stopMicrophoneOnly()
    if (!hasImportedAudio) {
      currentSource = AudioSourceType.MICROPHONE
      trackTitle = "Input Mikrofon Real-Time"
    }

    val sampleRate = 44100
    val channelConfig = AudioFormat.CHANNEL_IN_MONO
    val audioFormat = AudioFormat.ENCODING_PCM_16BIT
    val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
    if (minBuffer <= 0) {
      Log.e("AudioEngine", "Unsupported microphone recording configuration")
      return
    }

    try {
      val record = AudioRecord(
        MediaRecorder.AudioSource.MIC,
        sampleRate,
        channelConfig,
        audioFormat,
        max(minBuffer, 4096)
      )
      if (record.state != AudioRecord.STATE_INITIALIZED) {
        record.release()
        Log.e("AudioEngine", "AudioRecord failed to initialize")
        return
      }
      audioRecord = record
      record.startRecording()
      micCapturing = true
      if (!hasImportedAudio) isPlaying = true

      recordingJob = coroutineScope.launch(Dispatchers.IO) {
        val buffer = ShortArray(1024)
        while (isActive && micCapturing) {
          val read = record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
          if (read > 0) {
            analyzePcm(buffer, read)
          } else if (read < 0) {
            Log.e("AudioEngine", "Microphone read error: $read")
            break
          }
        }
      }
    } catch (e: SecurityException) {
      Log.e("AudioEngine", "Microphone permission missing", e)
      isPlaying = false
    } catch (e: Exception) {
      Log.e("AudioEngine", "Microphone start failed", e)
      isPlaying = false
    }
  }

  fun toggleMicrophone() {
    if (micCapturing) {
      stopMicrophoneOnly()
      if (!hasImportedAudio && audioPlayer == null && videoPlayer == null) isPlaying = false
    } else {
      startMicrophone()
    }
  }

  private fun analyzePcm(samples: ShortArray, count: Int) {
    val real = DoubleArray(FFT_SIZE)
    val imag = DoubleArray(FFT_SIZE)
    val n = min(count, FFT_SIZE)
    for (i in 0 until n) {
      val window = 0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))
      real[i] = (samples[i].toDouble() / 32768.0) * window
    }
    fft(real, imag)
    val spectrum = FloatArray(FFT_SIZE / 2)
    for (i in spectrum.indices) {
      spectrum[i] = (hypot(real[i], imag[i]) / (FFT_SIZE / 2.0)).toFloat().coerceIn(0f, 1f)
    }
    if (!hasImportedAudio) updateBands(spectrum)
    synchronized(dataLock) {
      if (!hasImportedAudio) for (i in wave.indices) {
        val index = (i * (n - 1).coerceAtLeast(1) / (wave.size - 1)).coerceIn(0, n - 1)
        wave[i] = samples[index].toFloat() / 32768f
      }
    }
  }

  private fun updateSpectrumFromFft(fftBytes: ByteArray) {
    if (fftBytes.size < 4) return
    val half = fftBytes.size / 2
    val spectrum = FloatArray(half)
    for (i in 1 until half) {
      val real = fftBytes[2 * i].toInt()
      val imag = fftBytes[2 * i + 1].toInt()
      spectrum[i] = (hypot(real.toDouble(), imag.toDouble()).toFloat() / 128f).coerceIn(0f, 1f)
    }
    updateBands(spectrum)
  }

  private fun updateBands(spectrum: FloatArray) {
    if (spectrum.isEmpty()) return
    val maxBin = spectrum.lastIndex
    val minBin = 1
    val smoothingFactor = smoothing.coerceIn(0f, 0.98f)
    synchronized(dataLock) {
      for (band in bins.indices) {
        val low = (minBin * (maxBin.toDouble() / minBin).pow(band.toDouble() / bins.size)).toInt().coerceIn(minBin, maxBin)
        val high = (minBin * (maxBin.toDouble() / minBin).pow((band + 1).toDouble() / bins.size)).toInt().coerceIn(low + 1, maxBin + 1)
        var energy = 0f
        var peak = 0f
        for (bin in low until high) {
          val value = spectrum[bin].coerceAtLeast(0f)
          energy += value * value
          peak = max(peak, value)
        }
        val rms = sqrt(energy / (high - low).coerceAtLeast(1))
        // Keep each logarithmic frequency band independent; avoid clipping
        // almost every column to full height on ordinary music.
        val target = ((rms * 8.0f) + (peak * 0.8f)).coerceIn(0f, 1f)
        val current = bins[band]
        val response = if (target > current) 0.72f else (1f - smoothingFactor).coerceIn(0.12f, 0.32f)
        bins[band] = current + (target - current) * response
      }
    }
  }

  private fun fft(real: DoubleArray, imag: DoubleArray) {
    val n = real.size
    var j = 0
    for (i in 1 until n) {
      var bit = n shr 1
      while ((j and bit) != 0) {
        j = j xor bit
        bit = bit shr 1
      }
      j = j xor bit
      if (i < j) {
        val tr = real[i]; real[i] = real[j]; real[j] = tr
        val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
      }
    }
    var length = 2
    while (length <= n) {
      val angle = -2.0 * PI / length
      val wLenR = cos(angle)
      val wLenI = sin(angle)
      var start = 0
      while (start < n) {
        var wr = 1.0
        var wi = 0.0
        for (k in 0 until length / 2) {
          val even = start + k
          val odd = even + length / 2
          val tr = wr * real[odd] - wi * imag[odd]
          val ti = wr * imag[odd] + wi * real[odd]
          real[odd] = real[even] - tr
          imag[odd] = imag[even] - ti
          real[even] += tr
          imag[even] += ti
          val nextWr = wr * wLenR - wi * wLenI
          wi = wr * wLenI + wi * wLenR
          wr = nextWr
        }
        start += length
      }
      length = length shl 1
    }
  }

  fun togglePlayPause() {
    if (currentSource == AudioSourceType.MICROPHONE && !hasImportedAudio) {
      toggleMicrophone()
      return
    }

    val next = !isPlaying
    try {
      if (next) {
        audioPlayer?.start()
        videoPlayer?.start()
      } else {
        audioPlayer?.pause()
        videoPlayer?.pause()
      }
      isPlaying = next
    } catch (e: Exception) {
      Log.e("AudioEngine", "Playback toggle failed", e)
    }
  }

  fun seekTo(progress: Float) {
    val player = (if (currentSource == AudioSourceType.LOCAL_VIDEO) videoPlayer else audioPlayer) ?: return
    try {
      player.seekTo((progress.coerceIn(0f, 1f) * player.duration).toInt())
    } catch (e: Exception) {
      Log.e("AudioEngine", "Seek failed", e)
    }
  }

  fun setVolume(v: Float) {
    volume = v.coerceIn(0f, 1f)
    try { audioPlayer?.setVolume(volume, volume); videoPlayer?.setVolume(0f, 0f) } catch (_: Exception) {}
  }

  private fun releasePlaybackVisualizer() {
    try {
      playbackVisualizer?.enabled = false
      playbackVisualizer?.release()
    } catch (_: Exception) {}
    playbackVisualizer = null
  }

  fun stopPlayback() {
    isPlaying = false
    try { audioPlayer?.pause(); audioPlayer?.seekTo(0) } catch (_: Exception) {}
    try { videoPlayer?.pause(); videoPlayer?.seekTo(0) } catch (_: Exception) {}
    trackCurrentPosMs = 0
    synchronized(dataLock) { bins.fill(0f); wave.fill(0f) }
  }

  private fun stopMicrophoneOnly() {
    micCapturing = false
    recordingJob?.cancel(); recordingJob = null
    try { audioRecord?.stop() } catch (_: Exception) {}
    try { audioRecord?.release() } catch (_: Exception) {}
    audioRecord = null
  }

  private fun releaseAudioPlayer() {
    try { audioPlayer?.setOnPreparedListener(null); audioPlayer?.stop() } catch (_: Exception) {}
    try { audioPlayer?.release() } catch (_: Exception) {}
    audioPlayer = null
  }

  private fun releaseVideoPlayer() {
    try { videoPlayer?.setOnPreparedListener(null); videoPlayer?.stop() } catch (_: Exception) {}
    try { videoPlayer?.release() } catch (_: Exception) {}
    videoPlayer = null
  }

  fun stopAll() {
    isPlaying = false
    stopMicrophoneOnly()
    releasePlaybackVisualizer()
    releaseAudioPlayer()
    releaseVideoPlayer()
    hasImportedAudio = false
    hasImportedVideo = false
    currentSource = AudioSourceType.LOCAL_AUDIO
    trackTitle = "Belum ada media"
    synchronized(dataLock) { bins.fill(0f); wave.fill(0f) }
  }

  fun release() {
    stopAll()
    coroutineScope.cancel()
  }

  companion object {
    private const val FFT_SIZE = 1024
  }
}
