package com.magcubic.hdmisync

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class AudioDelayEngine(private val context: Context) {

    companion object {
        private const val SAMPLE_RATE = 48000
        private const val CHANNELS = 2
        private const val BYTES_PER_SAMPLE = 2 // PCM 16-bit
        private const val BYTES_PER_MS = (SAMPLE_RATE * CHANNELS * BYTES_PER_SAMPLE) / 1000 // 192 B/ms
        private const val MAX_DELAY_MS = 1200
        private const val RING_BUFFER_SIZE = MAX_DELAY_MS * BYTES_PER_MS
    }

    private val isRunning = AtomicBoolean(false)
    private val targetDelayMs = AtomicInteger(0)
    private var workerThread: Thread? = null

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null

    fun setDelayMs(delayMs: Int) {
        targetDelayMs.set(delayMs.coerceIn(0, MAX_DELAY_MS - 100))
    }

    fun getDelayMs(): Int = targetDelayMs.get()

    fun getInputDevicesSummary(): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return inputs.joinToString("\n") { dev ->
            "IN [${dev.id}]: ${dev.productName} (type=${deviceTypeToName(dev.type)})"
        }.ifEmpty { "Brak wykrytych wejść audio" }
    }

    private fun findHdmiAudioInput(): AudioDeviceInfo? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val priority = listOf(
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_AUX_LINE,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BUS
        )
        for (type in priority) {
            inputs.firstOrNull { it.type == type }?.let { return it }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    fun start(onStatus: (String) -> Unit) {
        if (isRunning.getAndSet(true)) return

        val chunkBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3840)

        val inputFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()

        val outputFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        val record = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.UNPROCESSED)
            .setAudioFormat(inputFormat)
            .setBufferSizeInBytes(chunkBytes * 2)
            .build()

        val hdmiDevice = findHdmiAudioInput()
        if (hdmiDevice != null) {
            record.preferredDevice = hdmiDevice
            onStatus("Audio IN: ${deviceTypeToName(hdmiDevice.type)} (${hdmiDevice.productName})")
        } else {
            onStatus("Audio IN: Domyślne (brak jawnego portu HDMI w AudioManager)")
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setAudioFormat(outputFormat)
            .setBufferSizeInBytes(chunkBytes * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        audioRecord = record
        audioTrack = track

        workerThread = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val ringBuffer = ByteArray(RING_BUFFER_SIZE)
            val tempRead = ByteArray(chunkBytes)
            val tempWrite = ByteArray(chunkBytes)
            var writePos = 0

            try {
                record.startRecording()
                track.play()

                while (isRunning.get()) {
                    val read = record.read(tempRead, 0, tempRead.size)
                    if (read <= 0) continue

                    for (i in 0 until read) {
                        ringBuffer[writePos] = tempRead[i]
                        writePos = (writePos + 1) % RING_BUFFER_SIZE
                    }

                    val delayBytes = (targetDelayMs.get() * BYTES_PER_MS)
                        .let { it - (it % (CHANNELS * BYTES_PER_SAMPLE)) }

                    var readPos = writePos - read - delayBytes
                    while (readPos < 0) readPos += RING_BUFFER_SIZE
                    readPos %= RING_BUFFER_SIZE

                    for (i in 0 until read) {
                        tempWrite[i] = ringBuffer[readPos]
                        readPos = (readPos + 1) % RING_BUFFER_SIZE
                    }

                    track.write(tempWrite, 0, read)
                }
            } catch (e: Exception) {
                onStatus("Błąd silnika audio: ${e.message}")
            } finally {
                try { record.stop() } catch (_: Exception) {}
                try { track.stop() } catch (_: Exception) {}
                record.release()
                track.release()
            }
        }.apply { start() }
    }

    fun stop() {
        isRunning.set(false)
        workerThread?.join(500)
        workerThread = null
    }

    private fun deviceTypeToName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "LINE_ANALOG"
        AudioDeviceInfo.TYPE_AUX_LINE -> "AUX_LINE"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB_DEVICE"
        AudioDeviceInfo.TYPE_BUS -> "BUS"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "BUILTIN_MIC"
        else -> "TYPE_$type"
    }
}
