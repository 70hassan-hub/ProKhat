package io.github.artcraftandroid.procraft

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log

/**
 * Tries the graphics driver in a process of its own (`:gpuprobe`): the app's device and its pipelines
 * made and a small canvas drawn, with the app's own record of its GPU starts (see the core's
 * `device/probe.rs`). A driver that crashes ends this process, not the app the person sees, whose
 * start then goes by the record. [GpuProbe] binds it and waits; nothing else of the app's runs here.
 */
class GpuProbeService : Service() {
    @Volatile private var asked = false
    @Volatile private var over = false
    @Volatile private var gone = false

    private val asks = Messenger(
        Handler(Looper.getMainLooper()) { ask ->
            if (!asked) probe(ask.data.getString(BUILD).orEmpty(), ask.replyTo)
            true
        },
    )

    override fun onBind(intent: Intent?): IBinder? = asks.binder

    private fun probe(build: String, answer: Messenger?) {
        asked = true
        kotlin.concurrent.thread(name = "gpu probe") {
            GpuProbe.crashIfAsked(this)
            runCatching { io.github.artcraftandroid.procraft.core.gpuProbeRun(filesDir.path, build) }
                .onFailure { Log.e("ProCraft", "the GPU's probe", it) }
            runCatching { answer?.send(Message.obtain()) }
            over = true
            if (gone) end()
        }
    }

    // the app has its answer, or is gone itself: a try under way is finished first (cut short, it would
    // read as a crash), and its memory on the GPU goes with the process
    override fun onDestroy() {
        super.onDestroy()
        gone = true
        if (over || !asked) end()
    }

    /** Ends the process at once: leaving by exit runs the driver's own endings, which can crash too. */
    private fun end() = Process.killProcess(Process.myPid())

    companion object {
        /** The app's build in an ask, as it gives it to its own record. */
        const val BUILD = "build"
    }
}
