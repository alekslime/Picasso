package app.picasso.tracer.ui.trace

import app.picasso.tracer.camera.AnchorDrift
import app.picasso.tracer.domain.model.Project
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoSaveTest {
    private val project = Project(id = 1, imagePath = "/a.jpg", name = "P", createdAt = 1, updatedAt = 1)

    @Test
    fun `an edit is saved while compare flash and AR drift keep running`() = runTest {
        val state = MutableStateFlow(TraceUiState(project = project))
        val saved = mutableListOf<Float>()
        backgroundScope.launch { state.autoSaves().collect { saved += it.opacity } }
        backgroundScope.launch {
            var n = 0f
            while (true) {
                delay(100)
                n++
                state.update { it.copy(strobePhase = !it.strobePhase, anchorDrift = AnchorDrift(n, n)) }
            }
        }
        runCurrent()

        state.update { it.copy(opacity = 0.8f) }
        advanceTimeBy(1_000)

        assertEquals(listOf(0.8f), saved)
    }

    @Test
    fun `brightness and contrast are saved`() = runTest {
        val state = MutableStateFlow(TraceUiState(project = project))
        val saved = mutableListOf<Pair<Float, Float>>()
        backgroundScope.launch { state.autoSaves().collect { saved += it.brightness to it.contrast } }
        runCurrent()

        state.update { it.copy(brightness = 0.3f, contrast = 1.5f) }
        advanceTimeBy(1_000)

        assertEquals(listOf(0.3f to 1.5f), saved)
    }

    @Test
    fun `a burst of edits is saved once with the last value`() = runTest {
        val state = MutableStateFlow(TraceUiState(project = project))
        val saved = mutableListOf<Float>()
        backgroundScope.launch { state.autoSaves().collect { saved += it.opacity } }
        runCurrent()

        listOf(0.6f, 0.7f, 0.9f).forEach { value ->
            state.update { it.copy(opacity = value) }
            advanceTimeBy(100)
        }
        advanceTimeBy(1_000)

        assertEquals(listOf(0.9f), saved)
    }
}
