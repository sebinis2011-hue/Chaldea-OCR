package dev.chaldea.ocr.demo.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameChangeGateTest {
    @Test fun firstFrameIsAlwaysProcessed() {
        val gate = FrameChangeGate()
        assertTrue(gate.shouldProcess(100, 80, IntArray(96) { 40 }))
    }

    @Test fun identicalFrameIsSkipped() {
        val gate = FrameChangeGate()
        val frame = IntArray(96) { 80 }
        assertTrue(gate.shouldProcess(100, 80, frame))
        assertFalse(gate.shouldProcess(100, 80, frame.copyOf()))
    }

    @Test fun smallPixelNoiseDoesNotTriggerOcr() {
        val gate = FrameChangeGate(luminanceThreshold = 12)
        gate.shouldProcess(100, 80, IntArray(96) { 80 })
        assertFalse(gate.shouldProcess(100, 80, IntArray(96) { 85 }))
    }

    @Test fun meaningfulDialogueChangeTriggersOcr() {
        val gate = FrameChangeGate(minimumChangedSamples = 3, luminanceThreshold = 12)
        gate.shouldProcess(100, 80, IntArray(96) { 80 })
        val changed = IntArray(96) { 80 }
        changed[30] = 130
        changed[31] = 130
        changed[32] = 130
        assertTrue(gate.shouldProcess(100, 80, changed))
    }

    @Test fun gradualChangeAccumulatesAgainstLastProcessedFrame() {
        val gate = FrameChangeGate(minimumChangedSamples = 3, luminanceThreshold = 12)
        gate.shouldProcess(100, 80, IntArray(96) { 80 })
        assertFalse(gate.shouldProcess(100, 80, IntArray(96) { 85 }))
        assertFalse(gate.shouldProcess(100, 80, IntArray(96) { 90 }))
        assertTrue(gate.shouldProcess(100, 80, IntArray(96) { 95 }))
    }

    @Test fun resolutionChangeResetsTheComparison() {
        val gate = FrameChangeGate()
        gate.shouldProcess(100, 80, IntArray(96) { 80 })
        assertTrue(gate.shouldProcess(120, 80, IntArray(96) { 80 }))
    }

    @Test fun resetMakesNextFrameFresh() {
        val gate = FrameChangeGate()
        val frame = IntArray(96) { 80 }
        gate.shouldProcess(100, 80, frame)
        gate.reset()
        assertTrue(gate.shouldProcess(100, 80, frame))
    }
}
