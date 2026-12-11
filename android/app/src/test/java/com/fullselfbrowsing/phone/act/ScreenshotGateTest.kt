package com.fullselfbrowsing.phone.act

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotGateTest {
    private var time = 10_000L
    private val slept = ArrayList<Long>()
    private fun gate(interval: Long = 383L) = ScreenshotGate(interval, { time }) { slept.add(it); time += it }

    @Test fun theRecorderGivesWayInsideTheInterval() {
        val gate = gate()
        assertTrue(gate.tryAcquire())
        time += 382
        assertFalse(gate.tryAcquire())
        time += 1
        assertTrue(gate.tryAcquire())
    }

    @Test fun theAgentWaitsOutTheRecordersStill() {
        val gate = gate()
        assertTrue(gate.tryAcquire())
        time += 100
        gate.acquire()
        assertEquals(listOf(283L), slept)
        assertEquals(10_383L, time)
    }

    @Test fun theAgentDoesNotWaitWhenNothingWasTaken() {
        val gate = gate()
        gate.acquire()
        assertTrue(slept.isEmpty())
        time += 400
        gate.acquire()
        assertTrue(slept.isEmpty())
    }

    @Test fun theRecorderCannotTakeTheSlotTheAgentIsWaitingFor() {
        var gate: ScreenshotGate? = null
        var duringWait: Boolean? = null
        gate = ScreenshotGate(383L, { time }) { wait ->
            duringWait = gate!!.tryAcquire()
            time += wait
        }
        assertTrue(gate.tryAcquire())
        gate.acquire()
        assertEquals(false, duringWait)
        assertFalse(gate.tryAcquire())
    }

    @Test fun twoAgentCapturesQueueOneIntervalApart() {
        val gate = gate()
        gate.acquire()
        gate.acquire()
        gate.acquire()
        assertEquals(listOf(383L, 383L), slept)
    }

    @Test fun aRefusalWidensTheIntervalToAndroidElevens() {
        val gate = gate()
        assertTrue(gate.tryAcquire())
        gate.widen()
        assertEquals(1050L, gate.intervalMs)
        time += 400
        assertFalse(gate.tryAcquire())
        time += 650
        assertTrue(gate.tryAcquire())
        gate.widen()
        assertEquals(1050L, gate.intervalMs)
    }

    @Test fun stampMovesTheWindowToWhenTheRequestWasSent() {
        val gate = gate()
        assertTrue(gate.tryAcquire())
        time += 120
        gate.stamp()
        time += 300
        assertFalse(gate.tryAcquire())
        gate.acquire()
        assertEquals(listOf(83L), slept)
    }

    @Test fun stampNeverPullsAReservedSlotEarlier() {
        val gate = ScreenshotGate(383L, { time }) { }
        assertTrue(gate.tryAcquire())
        gate.acquire()
        gate.stamp()
        time += 383
        assertFalse(gate.tryAcquire())
        time += 383
        assertTrue(gate.tryAcquire())
    }

    @Test fun androidElevenAllowsOneScreenshotASecond() {
        assertEquals(1050L, ScreenshotGate.intervalFor(30))
        assertEquals(383L, ScreenshotGate.intervalFor(31))
        assertEquals(383L, ScreenshotGate.intervalFor(36))
    }
}
