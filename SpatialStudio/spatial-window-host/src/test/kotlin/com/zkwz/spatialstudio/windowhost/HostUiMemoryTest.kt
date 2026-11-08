package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Lifecycle regression for [HostContentSessions.UiMemory].
 *
 * A presentation teardown disposes the composition but keeps the business window alive, so the
 * values below must survive on the memory alone. Only one live composition owns a memory's
 * registry; a replacement takes over the still-live previous values and a late disposal of an
 * older composition must never clobber the current one. These are plain JVM composition tests:
 * a real [Recomposer] with an applier that keeps no UI nodes, so no Android Application,
 * Activity, View or Robolectric environment is constructed.
 */
class HostUiMemoryTest {
    private val session = CompositionSession()

    @After fun closeSession() { session.close() }

    @Test
    fun valuesSurviveCompositionReplacement() {
        val memory = HostContentSessions.UiMemory()

        var first: RememberedValues? = null
        val disposed = session.composeMemory(memory) { first = it }
        val values = requireNotNull(first)
        values.filter.value = "videos"
        values.paused.value = true
        values.selected.value = 7
        values.speed.value = 2f
        disposed.dispose()

        var replacement: RememberedValues? = null
        val next = session.composeMemory(memory) { replacement = it }
        val restored = requireNotNull(replacement)
        assertEquals("videos", restored.filter.value)
        assertTrue(restored.paused.value)
        assertEquals(7, restored.selected.value)
        assertEquals(2f, restored.speed.value, 0f)
        next.dispose()
    }


    @Test
    fun overlappingCompositionsHandOffValuesAndLateDisposalCannotOverwrite() {
        val memory = HostContentSessions.UiMemory()

        var first: RememberedValues? = null
        val superseded = session.composeMemory(memory) { first = it }
        requireNotNull(first).filter.value = "images"

        // The replacement starts while the previous composition is still live and adopts its values.
        var second: RememberedValues? = null
        val current = session.composeMemory(memory) { second = it }
        val handedOver = requireNotNull(second)
        assertEquals("images", handedOver.filter.value)
        handedOver.filter.value = "videos"
        handedOver.speed.value = 1.5f

        current.dispose()
        // A late disposal of the superseded composition must not write its stale snapshot back.
        superseded.dispose()

        var third: RememberedValues? = null
        val next = session.composeMemory(memory) { third = it }
        val restored = requireNotNull(third)
        assertEquals("videos", restored.filter.value)
        assertEquals(1.5f, restored.speed.value, 0f)
        next.dispose()
    }

    @Test
    fun separateMemoriesDoNotShareValues() {
        val firstMemory = HostContentSessions.UiMemory()
        val secondMemory = HostContentSessions.UiMemory()

        var first: RememberedValues? = null
        val firstComposition = session.composeMemory(firstMemory) { first = it }
        requireNotNull(first).filter.value = "videos"
        firstComposition.dispose()

        var second: RememberedValues? = null
        val secondComposition = session.composeMemory(secondMemory) { second = it }
        assertEquals("all", requireNotNull(second).filter.value)
        secondComposition.dispose()

        var restoredFirst: RememberedValues? = null
        val again = session.composeMemory(firstMemory) { restoredFirst = it }
        assertEquals("videos", requireNotNull(restoredFirst).filter.value)
        again.dispose()
    }
}

/**
 * One plain JVM composition session: a shared recomposer and the platform-policy fixture local.
 * Every binding of one memory goes through a single host composable so positional saveable keys
 * stay identical between the disposed and the replacement composition.
 */
private class CompositionSession : AutoCloseable {
    private val recomposer = Recomposer(EmptyCoroutineContext)
    private val compositions = mutableListOf<Composition>()
    /** Permissive policy fixture: this test covers composition lifetime, not Bundle encoding. */
    private val parentRegistry: SaveableStateRegistry = SaveableStateRegistry(emptyMap<String, List<Any?>>(), { _: Any -> true })

    override fun close() {
        compositions.forEach(Composition::dispose)
        recomposer.close()
    }

    fun composeMemory(memory: HostContentSessions.UiMemory, report: (RememberedValues) -> Unit): Composition =
        compose { MemoryHost(memory, report) }


    private fun compose(content: @Composable () -> Unit): Composition {
        val composition = Composition(RecordingApplier(), recomposer)
        compositions += composition
        composition.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides parentRegistry) {
                content()
            }
        }
        return composition
    }
}

@Composable
private fun MemoryHost(memory: HostContentSessions.UiMemory, report: (RememberedValues) -> Unit) {
    memory.Content { RememberedValuesContent(report) }
}


/** Applier for a composition with no UI nodes; the tests only need runtime slot/effect behavior. */
private class RecordingApplier : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) { error("No UI nodes expected") }
    override fun insertBottomUp(index: Int, instance: Unit) { error("No UI nodes expected") }
    override fun remove(index: Int, count: Int) { error("No UI nodes expected") }
    override fun move(from: Int, to: Int, count: Int) { error("No UI nodes expected") }
    protected override fun onClear() {}
}

/** Consumer state owned by the child content, created with the real saveable MutableState path. */
private class RememberedValues(
    val filter: MutableState<String>,
    val paused: MutableState<Boolean>,
    val selected: MutableState<Int>,
    val speed: MutableState<Float>,
)


@Composable
private fun RememberedValuesContent(report: (RememberedValues) -> Unit) {
    val filter = rememberSaveable { mutableStateOf("all") }
    val paused = rememberSaveable { mutableStateOf(false) }
    val selected = rememberSaveable { mutableStateOf(0) }
    val speed = rememberSaveable { mutableStateOf(1f) }
    report(RememberedValues(filter, paused, selected, speed))
}
