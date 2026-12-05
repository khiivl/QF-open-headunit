package com.andrerinas.openheadunit.input

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Sends the moves of the fingers that are down on a steady grid through [TouchMoveResampler], for a link that takes
 * the state of each finger (CarPlay's): [emit] gets every finger's position and the ids of those lifting. A rate of 0
 * passes every sample straight on. Main thread only; times are on the uptime clock, as MotionEvent's are.
 */
class PacedTouchSender(private val emit: (List<RemoteTouchPolicy.Pointer>, Set<Int>) -> Unit) {

    /** False sends the newest position on each grid time as it is: sooner than interpolating, less even. */
    private var interpolate = true

    private val handler = Handler(Looper.getMainLooper())
    private val resampler = TouchMoveResampler()
    private var rate = 0
    private var gridAt = 0.0
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            val next = if (interpolate) resampler.tick(gridAt) else resampler.flush()
            next?.let { emit(it.pointers, emptySet()) }
            if (resampler.isSettled()) {
                running = false
                return
            }
            // Grid times stay one period apart however late the handler runs; missed ones are skipped.
            val now = SystemClock.uptimeMillis().toDouble()
            do { gridAt += 1000.0 / rate } while (gridAt <= now)
            handler.postDelayed(this, Math.round(gridAt - now))
        }
    }

    fun press(at: Long, pointer: RemoteTouchPolicy.Pointer, sendRate: Int, interpolated: Boolean) {
        stop()
        interpolate = interpolated
        rate = sendRate
        emit(listOf(pointer), emptySet())
        resampler.anchor(at, listOf(pointer))
    }

    /** A further finger has landed: [pointers] are all that are down now. */
    fun join(at: Long, pointers: List<RemoteTouchPolicy.Pointer>) {
        settle()
        emit(pointers, emptySet())
        resampler.anchor(at, pointers)
    }

    fun move(at: Long, pointers: List<RemoteTouchPolicy.Pointer>) {
        if (rate <= 0) {
            emit(pointers, emptySet())
            return
        }
        resampler.add(at, pointers)
        if (!running) {
            running = true
            gridAt = SystemClock.uptimeMillis().toDouble()
            handler.post(tick)
        }
    }

    /** Lifts the fingers in [lifted], after any position still waiting for its grid time. [pointers] includes them. */
    fun lift(at: Long, pointers: List<RemoteTouchPolicy.Pointer>, lifted: Set<Int>) {
        settle()
        emit(pointers, lifted)
        resampler.anchor(at, pointers.filter { it.id !in lifted })
    }

    private fun settle() {
        stop()
        if (rate > 0) resampler.flush()?.let { emit(it.pointers, emptySet()) }
    }

    fun stop() {
        handler.removeCallbacks(tick)
        running = false
    }
}
