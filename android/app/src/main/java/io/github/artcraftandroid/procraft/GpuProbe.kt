package io.github.artcraftandroid.procraft

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The first try of the graphics driver in each build, made in another process ([GpuProbeService]) while
 * the gallery shows: a driver that crashed took the app down in front of the person, and only the next
 * start knew better. Whoever wants the app's device waits meanwhile (see the core's `device/probe.rs`).
 */
internal object GpuProbe {
    /** The tries at most: the first backend, and the one after it if that crashed. */
    private const val MOST = 2

    /** How long one try may take: compiling the pipelines took 7 s on a slow tablet. The core waits for both. */
    private const val LIMIT_MS = 30_000L
    private const val WAIT_MS = 500L

    /** How long the ended process is waited for, to be gone and how it ended to be known. */
    private const val GONE_MS = 1_000L
    private const val LOOK_MS = 20L

    private const val TAG = "gpu probe"

    private val asked = AtomicBoolean()

    /** Whether [run] has a probe to make. */
    @Volatile private var begun = false

    /** How a try ended. */
    enum class End {
        /** It answered, whatever it found. */
        DONE,

        /** Its process ended first. */
        DIED,

        /** Nothing came of it in time. */
        STUCK,

        /** The system wouldn't run it. */
        REFUSED,
    }

    /**
     * Holds back the app's own device if the driver is to be tried apart first; once a process. Call it once
     * the core's GPU record is set up ([AppLog.toGpuStart]), before anything asks for the device; then [run].
     */
    fun begin() {
        if (!asked.compareAndSet(false, true)) return
        runCatching {
            if (io.github.artcraftandroid.procraft.core.gpuProbeNeeded()) {
                io.github.artcraftandroid.procraft.core.gpuProbeBegan()
                begun = true
            }
        }.onFailure { AppLog.w(TAG, "whether the GPU's driver is to be tried apart", it) }
    }

    /** The tries [begin] asked for, if it did; the app's device may be made once this returns. */
    suspend fun run(context: Context) {
        if (!begun) return
        begun = false
        val app = context.applicationContext
        // (the activity closed meanwhile: the try goes on to its end, for whoever comes back)
        withContext(NonCancellable) {
            tries(
                MOST,
                needed = { runCatching { io.github.artcraftandroid.procraft.core.gpuProbeNeeded() }.getOrDefault(false) },
                probe = { once(app) },
                over = { runCatching { io.github.artcraftandroid.procraft.core.gpuProbeEnded() } },
            )
        }
    }

    /**
     * Makes a [probe], and others up to [most] while one is [needed] after it died or stuck (the record then
     * starts the next from the next backend). An answer or a refusal ends it: the app goes on itself. [over]
     * is called once, whatever happens.
     */
    internal suspend fun tries(most: Int, needed: () -> Boolean, probe: suspend () -> End, over: () -> Unit) {
        try {
            repeat(most) {
                val end = probe()
                if (end == End.DONE || end == End.REFUSED || !needed()) return
            }
        } finally {
            over()
        }
    }

    /** One try, its process gone after it. */
    private suspend fun once(app: Context): End {
        val began = SystemClock.elapsedRealtime()
        val since = System.currentTimeMillis()
        val end = bound(
            LIMIT_MS,
            bind = { app.bindService(Intent(app, GpuProbeService::class.java), it, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT) },
            unbind = app::unbindService,
            ask = { service, answered ->
                val answers = Messenger(Handler(Looper.getMainLooper()) { answered(); true })
                val ask = Message.obtain().apply {
                    data = Bundle().apply { putString(GpuProbeService.BUILD, installedBuild(app)) }
                    replyTo = answers
                }
                Messenger(service).send(ask)
            },
        )
        val took = SystemClock.elapsedRealtime() - began
        // a driver that never came back is still in there: ended, or the next try would find it
        gone(app, kill = end == End.STUCK)
        if (end == End.DIED) AppLog.endsToGpu(app, since)
        // ended by the app, not by its driver: told, or slow OpenGL ES would read as one that crashes
        if (end == End.STUCK) runCatching { io.github.artcraftandroid.procraft.core.gpuProbeStuck() }
        AppLog.i(
            TAG,
            "the GPU's driver tried in a process of its own: " + when (end) {
                End.DONE -> "it answered"
                End.DIED -> "the process ended (a driver that crashes, most likely)"
                End.STUCK -> "no answer, ended"
                End.REFUSED -> "the system wouldn't run it"
            } + ", $took ms",
        )
        return end
    }

    /**
     * Binds the service, asks it ([ask], given what to call when it answers) and waits up to [limitMs]; unbound
     * once, whatever happens: a service still bound to is started again after a crash.
     */
    internal suspend fun bound(
        limitMs: Long,
        bind: (ServiceConnection) -> Boolean,
        unbind: (ServiceConnection) -> Unit,
        ask: (IBinder, () -> Unit) -> Unit,
    ): End {
        val end = CompletableDeferred<End>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder) {
                runCatching { ask(service) { end.complete(End.DONE) } }.onFailure { end.complete(End.DIED) }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                end.complete(End.DIED)
            }

            override fun onBindingDied(name: ComponentName?) {
                end.complete(End.DIED)
            }

            override fun onNullBinding(name: ComponentName?) {
                end.complete(End.REFUSED)
            }
        }
        return try {
            if (!runCatching { bind(connection) }.getOrDefault(false)) {
                End.REFUSED
            } else {
                // in short waits: an app left for another is frozen with its probe, which costs one of them
                repeat((limitMs / WAIT_MS).toInt().coerceAtLeast(1)) {
                    withTimeoutOrNull(minOf(WAIT_MS, limitMs)) { end.await() }?.let { return it }
                }
                End.STUCK
            }
        } finally {
            runCatching { unbind(connection) }
        }
    }

    /** Waits a little for the probe's process to be gone (its memory on the GPU with it), ending it first if [kill]. */
    private suspend fun gone(app: Context, kill: Boolean) {
        val manager = app.getSystemService(ActivityManager::class.java) ?: return
        fun pid() = runCatching { manager.runningAppProcesses?.firstOrNull { it.processName.endsWith(PROBE_PROCESS) }?.pid }.getOrNull()
        if (kill) pid()?.let(Process::killProcess)
        withTimeoutOrNull(GONE_MS) { while (pid() != null) delay(LOOK_MS) }
    }

    /**
     * For proving on an emulator that a driver's crash stays in the probe: with the system property
     * debug.prokhat.gpucrash at 1, Vulkan crashes the process that tries it. Looked at only in a debug build of
     * the app, or on a developer's emulator.
     */
    fun crashIfAsked(context: Context) {
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val emulator = Build.HARDWARE == "ranchu" && Build.TYPE == "userdebug"
        if (!debuggable && !emulator) return
        runCatching {
            val set = Runtime.getRuntime().exec(arrayOf("getprop", "debug.prokhat.gpucrash")).inputStream.bufferedReader().use { it.readText() }
            if (set.trim() == "1") io.github.artcraftandroid.procraft.core.gpuCrashOnVulkan()
        }
    }
}

/** What the probe's process is named after the app's (the manifest's `android:process`). */
internal const val PROBE_PROCESS = ":gpuprobe"

/** Whether this process is the probe's, which does nothing else of the app's. */
internal fun inGpuProbe(): Boolean {
    val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Application.getProcessName()
    } else {
        runCatching { java.io.File("/proc/self/cmdline").readText().substringBefore('\u0000') }.getOrNull()
    }
    return name?.endsWith(PROBE_PROCESS) == true
}

/** The app as installed and the system it runs on, as one text: it differs once either is updated. */
internal fun installedBuild(context: Context): String {
    val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
    return "$installed ${Build.FINGERPRINT}"
}
