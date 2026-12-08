package com.magcubic.hdmisync

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.SurfaceHolder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class VideoDelayEngine(private val outputHolder: SurfaceHolder) {

    private data class TimestampedFrame(
        val bitmap: Bitmap,
        val captureTimeMs: Long
    )

    private val queue = ConcurrentLinkedQueue<TimestampedFrame>()
    private val delayMs = AtomicLong(0L)
    private val running = AtomicBoolean(false)
    private var renderThread: Thread? = null

    fun setVideoDelayMs(ms: Long) {
        delayMs.set(ms.coerceIn(0L, 500L))
    }

    fun enqueueFrame(bitmap: Bitmap) {
        if (!running.get()) {
            bitmap.recycle()
            return
        }
        while (queue.size > 30) {
            queue.poll()?.bitmap?.recycle()
        }
        queue.offer(TimestampedFrame(bitmap, SystemClock.elapsedRealtime()))
    }

    fun start() {
        if (running.getAndSet(true)) return
        renderThread = Thread {
            while (running.get()) {
                val frame = queue.peek()
                if (frame != null) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - frame.captureTimeMs >= delayMs.get()) {
                        queue.poll()
                        drawFrame(frame.bitmap)
                        frame.bitmap.recycle()
                    } else {
                        SystemClock.sleep(2)
                    }
                } else {
                    SystemClock.sleep(4)
                }
            }
            while (queue.isNotEmpty()) {
                queue.poll()?.bitmap?.recycle()
            }
        }.apply { start() }
    }

    private fun drawFrame(bitmap: Bitmap) {
        var canvas: Canvas? = null
        try {
            canvas = outputHolder.lockCanvas()
            if (canvas != null) {
                val dest = Rect(0, 0, canvas.width, canvas.height)
                canvas.drawBitmap(bitmap, null, dest, null)
            }
        } catch (_: Exception) {
        } finally {
            if (canvas != null) {
                try { outputHolder.unlockCanvasAndPost(canvas) } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        running.set(false)
        renderThread?.join(500)
        renderThread = null
    }
}
