package com.andrerinas.openheadunit.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * CoD OS measuring aid (polling audit 28.11): says which of this app's coroutines keep its `DefaultDispatch` workers busy at idle.
 *
 * Idle and off by default: it only listens. A shell on the unit starts one run, for example
 *
 *     am broadcast -a com.andrerinas.openheadunit.PROFILE --ei seconds 10
 *
 * (the receiver wants the DUMP permission, which the shell has and an ordinary app does not). The run takes a stack sample of every
 * running coroutine-pool thread every few milliseconds, counts the first frame in `com.andrerinas` code, and writes the counts to the
 * log, tag `OhuProfile`, most frequent first. It writes nothing else and changes nothing.
 */
object IdleProfiler {
    const val ACTION = "com.andrerinas.openheadunit.PROFILE"
    private const val TAG = "OhuProfile"
    private const val PERIOD_MS = 4L

    @Volatile private var running = false

    fun register(context: Context) {
        if (!com.andrerinas.openheadunit.BuildConfig.CODOS) return
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    val seconds = (intent?.getIntExtra("seconds", 10) ?: 10).coerceIn(1, 60)
                    start(seconds)
                }
            }
            context.registerReceiver(receiver, IntentFilter(ACTION), "android.permission.DUMP", null, ContextCompat.RECEIVER_EXPORTED)
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    private fun start(seconds: Int) {
        if (running) return
        running = true
        Thread({
            val counts = HashMap<String, Int>()
            var samples = 0
            var busy = 0
            val end = System.nanoTime() + seconds * 1_000_000_000L
            try {
                while (System.nanoTime() < end) {
                    for ((thread, frames) in Thread.getAllStackTraces()) {
                        val name = thread.name
                        if (!(name.startsWith("DefaultDispatch") || name.startsWith("DefaultExecutor"))) continue
                        samples++
                        if (thread.state != Thread.State.RUNNABLE || frames.isEmpty()) continue
                        // A parked worker sits in park/wait; a running one has our code or the library's on top.
                        if (frames[0].methodName == "park" || frames[0].methodName == "nativePoll") continue
                        // Blocked in native I/O is RUNNABLE to the VM but costs no CPU: counted apart.
                        val top = frames[0].methodName
                        val blocked = top == "poll" || top == "socketRead0" || top == "epollWait" || top == "accept" || top == "read" || top == "recvfrom"
                        if (!blocked) busy++
                        val shown = frames.take(5).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                        val key = "${name.substringBefore('-')} ${if (blocked) "BLOCKED " else ""}$shown"
                        counts[key] = (counts[key] ?: 0) + 1
                    }
                    Thread.sleep(PERIOD_MS)
                }
            } catch (_: Throwable) {
            } finally {
                android.util.Log.i(TAG, "profile $seconds s: $samples pool-thread samples, $busy running")
                counts.entries.sortedByDescending { it.value }.take(25).forEach {
                    android.util.Log.i(TAG, "${it.value} ${it.key}")
                }
                running = false
            }
        }, "ohu-idle-profiler").start()
    }
}
