package io.github.artcraftandroid.procraft

import android.app.Application
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.Binder
import io.github.artcraftandroid.procraft.GpuProbe.End
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The graphics driver tried in a process of its own before the app's: however it goes, the app goes on once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GpuProbeTest {
    private val name = ComponentName("a", "b")

    /** How a try ends whose binding goes as [bind] says (given the connection), and how often it was unbound. */
    private fun bound(limitMs: Long = 5_000L, answers: Boolean = true, bind: (ServiceConnection) -> Boolean): Pair<End, Int> {
        var unbound = 0
        val end = runBlocking {
            GpuProbe.bound(limitMs, bind, unbind = { unbound++ }, ask = { _, answered -> if (answers) answered() })
        }
        return end to unbound
    }

    @Test
    fun a_try_ends_one_way_and_is_unbound_once() {
        assertEquals(End.DONE to 1, bound { it.onServiceConnected(name, Binder()); true })
        // the driver crashed its process: told as gone, or as a binding that died
        assertEquals(End.DIED to 1, bound(answers = false) { it.onServiceConnected(name, Binder()); it.onServiceDisconnected(name); true })
        assertEquals(End.DIED to 1, bound(answers = false) { it.onBindingDied(name); true })
        // gone just as it was asked
        val dead = runBlocking {
            GpuProbe.bound(5_000L, { it.onServiceConnected(name, Binder()); true }, {}, { _, _ -> throw android.os.DeadObjectException() })
        }
        assertEquals(End.DIED, dead)
        // nothing to talk to, not run, not allowed
        assertEquals(End.REFUSED to 1, bound { it.onNullBinding(name); true })
        assertEquals(End.REFUSED to 1, bound { false })
        assertEquals(End.REFUSED to 1, bound { throw SecurityException("no") })
        // a driver that never comes back
        assertEquals(End.STUCK to 1, bound(limitMs = 50L, answers = false) { it.onServiceConnected(name, Binder()); true })
    }

    /** The tries made when each ends as [ends] say, one still needed or not after it, and how often they were told over. */
    private fun tries(vararg ends: End, needed: Boolean = true): Pair<Int, Int> {
        var made = 0
        var over = 0
        runBlocking { GpuProbe.tries(2, { needed }, { ends[made++] }, { over++ }) }
        return made to over
    }

    @Test
    fun a_try_that_died_is_made_once_more_and_the_app_goes_on_once() {
        assertEquals(1 to 1, tries(End.DONE))
        assertEquals(1 to 1, tries(End.REFUSED))
        assertEquals(1 to 1, tries(End.DIED, needed = false))
        // Vulkan's driver crashed: OpenGL ES is tried apart too
        assertEquals(2 to 1, tries(End.DIED, End.DONE))
        assertEquals(2 to 1, tries(End.STUCK, End.DONE))
        // never more than two
        assertEquals(2 to 1, tries(End.DIED, End.DIED, End.DIED))
        // told over even as something goes wrong
        var over = 0
        runCatching { runBlocking { GpuProbe.tries(2, { true }, { error("lost") }, { over++ }) } }
        assertEquals(1, over)
    }

    @Test
    fun the_service_has_a_process_of_its_own_and_is_the_apps_alone() {
        val context = RuntimeEnvironment.getApplication()
        val service = context.packageManager.getServiceInfo(ComponentName(context, GpuProbeService::class.java), 0)
        assertEquals(context.packageName + PROBE_PROCESS, service.processName)
        assertFalse(service.exported)
        assertFalse("the app's own process isn't the probe's", inGpuProbe())
    }

    @Test
    fun the_probes_ends_are_no_runs_of_the_apps() {
        val ends = listOf("app:gpuprobe" to 9, "app" to 8, "app:gpuprobe" to 7, "app:gpuprobe" to 6, "app" to 5, "app" to 4, "app" to 3)
        assertEquals(listOf(8, 5, 4), runsOf(ends, "app", 3) { it.first }.map { it.second })
    }

    @Test
    fun a_process_ended_for_memory_is_told_so_where_the_system_cant_say() {
        assertEquals(3, endReason(2, 9, memoryTold = false))
        assertEquals(2, endReason(2, 9, memoryTold = true))
        assertEquals("a signal of a crash", 2, endReason(2, 11, memoryTold = false))
        assertEquals(5, endReason(5, 11, memoryTold = false))
    }
}
