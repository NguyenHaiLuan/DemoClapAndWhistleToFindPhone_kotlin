package com.example.demofindphonebyclap.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.example.demofindphonebyclap.R
import com.example.demofindphonebyclap.viewmodel.ClapViewModel
import org.jtransforms.fft.DoubleFFT_1D
import kotlin.math.abs

class ClapDetectionService : Service() {
    private var audioRecord: AudioRecord? = null
    private var isRecording = false
    private val sampleRate = 44100
    private val bufferSize = AudioRecord.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT
    ).coerceAtLeast(1024)
    private val clapThreshold = 0.5f
    private val whistleThreshold = 0.1
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private val viewModel = ClapViewModel()

    inner class ClapBinder : android.os.Binder() {
        fun getViewModel(): ClapViewModel = viewModel
    }

    override fun onBind(intent: Intent?): IBinder {
        return ClapBinder()
    }

    @SuppressLint("ForegroundServiceType")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        val notification: Notification = NotificationCompat.Builder(this, "ClapChannel")
            .setContentTitle("Clap to Find Phone")
            .setContentText("Đang lắng nghe tiếng vỗ tay hoặc huýt sáo...")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        startForeground(1, notification)

        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        startClapAndWhistleDetection()
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "ClapChannel",
                "Clap and Whistle Detection",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun startClapAndWhistleDetection() {
        if (ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.updateStatus("Lỗi: Thiếu quyền ghi âm")
            stopSelf()
            return
        }

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        try {
            audioRecord?.startRecording()
            isRecording = true
            viewModel.updateStatus("Đang lắng nghe...")
        } catch (e: SecurityException) {
            viewModel.updateStatus("Lỗi: Không thể ghi âm")
            stopSelf()
            return
        }

        val fft = DoubleFFT_1D(bufferSize.toLong())
        val fftInput = DoubleArray(bufferSize * 2)

        Thread {
            val buffer = ShortArray(bufferSize)
            try {
                while (isRecording) {
                    audioRecord?.read(buffer, 0, bufferSize)

                    for (i in buffer.indices) {
                        fftInput[2 * i] = buffer[i].toDouble() / 32768.0
                        fftInput[2 * i + 1] = 0.0
                    }

                    fft.complexForward(fftInput)
                    var highFreqPower = 0.0
                    val numBins = bufferSize / 2
                    for (i in 1000 until 3000 step 2) {
                        if (i < fftInput.size) {
                            val real = fftInput[i]
                            val imag = fftInput[i + 1]
                            highFreqPower += kotlin.math.sqrt(real * real + imag * imag)
                        }
                    }
                    highFreqPower /= (3000 - 1000) / 2

                    val amplitude = buffer.maxOfOrNull { abs(it.toFloat()) } ?: 0f
                    val normalizedAmplitude = amplitude / 32768f

                    if (normalizedAmplitude > clapThreshold) {
                        viewModel.updateStatus("Đã phát hiện tiếng vỗ tay!")
                        playSoundAndVibrate()
                    } else if (highFreqPower > whistleThreshold) {
                        viewModel.updateStatus("Đã phát hiện tiếng huýt sáo!")
                        playSoundAndVibrate()
                    }
                    Thread.sleep(100)
                }
            } catch (e: InterruptedException) {
                // Thread bị gián đoạn
            } finally {
                cleanup()
            }
        }.start()
    }

    private fun playSoundAndVibrate() {
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer.create(this, R.raw.alert)
        mediaPlayer?.start()
        mediaPlayer?.setOnCompletionListener { it.release() }

        vibrator?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                it.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                it.vibrate(500)
            }
        }
    }

    private fun cleanup() {
        isRecording = false
        audioRecord?.stop()
        audioRecord?.release()
        audioRecord = null
        mediaPlayer?.release()
        mediaPlayer = null
        vibrator = null
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }
}