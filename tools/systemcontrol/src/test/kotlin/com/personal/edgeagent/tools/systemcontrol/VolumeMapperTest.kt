package com.personal.edgeagent.tools.systemcontrol

import com.personal.edgeagent.domain.tools.VolumeRange
import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeMapperTest {
    private val music = VolumeRange(0, 15)
    private val alarm = VolumeRange(1, 7)

    @Test
    fun endpointsMapToMinAndMax() {
        assertEquals(0, VolumeMapper.toIndex(0, music))
        assertEquals(15, VolumeMapper.toIndex(100, music))
        assertEquals(1, VolumeMapper.toIndex(0, alarm))
        assertEquals(7, VolumeMapper.toIndex(100, alarm))
    }

    @Test
    fun midpointsRoundToNearestIndex() {
        assertEquals(8, VolumeMapper.toIndex(50, music))
        assertEquals(4, VolumeMapper.toIndex(50, alarm))
        assertEquals(1, VolumeMapper.toIndex(7, music))
    }

    @Test
    fun outOfRangePercentIsClamped() {
        assertEquals(0, VolumeMapper.toIndex(-20, music))
        assertEquals(15, VolumeMapper.toIndex(250, music))
    }

    @Test
    fun indexToPercentRoundTrips() {
        (music.min..music.max).forEach { index ->
            assertEquals(index, VolumeMapper.toIndex(VolumeMapper.toPercent(index, music), music))
        }
        (alarm.min..alarm.max).forEach { index ->
            assertEquals(index, VolumeMapper.toIndex(VolumeMapper.toPercent(index, alarm), alarm))
        }
    }

    @Test
    fun percentOfOutOfRangeIndexIsClampedAndDegenerateRangeIsZero() {
        assertEquals(100, VolumeMapper.toPercent(99, music))
        assertEquals(0, VolumeMapper.toPercent(-5, music))
        assertEquals(0, VolumeMapper.toPercent(3, VolumeRange(3, 3)))
    }
}
