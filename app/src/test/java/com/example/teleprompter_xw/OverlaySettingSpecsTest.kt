package com.example.teleprompter_xw

import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.ui.OverlaySettingSpecs
import com.example.teleprompter_xw.ui.SettingCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlaySettingSpecsTest {

    @Test
    fun allSpecs_partitionedCleanlyIntoDisplayAndControl() {
        assertEquals(
            OverlaySettingSpecs.all.size,
            OverlaySettingSpecs.displaySpecs.size + OverlaySettingSpecs.controlSpecs.size
        )
        assertTrue(OverlaySettingSpecs.displaySpecs.all { it.category == SettingCategory.DISPLAY })
        assertTrue(OverlaySettingSpecs.controlSpecs.all { it.category == SettingCategory.CONTROL })
    }

    @Test
    fun progressAndValueRoundTrip_staysWithinRange() {
        val defaultConfig = OverlayConfig()
        OverlaySettingSpecs.all.forEach { spec ->
            val initial = spec.valueOf(defaultConfig)
            val progress = spec.progressOf(initial)
            val roundTrip = spec.valueOfProgress(progress)
            assertTrue(
                "Spec ${spec.labelRes} round-trip $roundTrip out of range ${spec.range}",
                roundTrip in spec.range
            )
            assertEquals(initial, roundTrip, (spec.range.endInclusive - spec.range.start) / spec.steps)
        }
    }

    @Test
    fun update_modifiesTargetFieldOnly() {
        val base = OverlayConfig()
        OverlaySettingSpecs.all.forEach { spec ->
            val target = spec.range.endInclusive
            val updated = spec.update(base, target)
            assertEquals(target, spec.valueOf(updated), 0.001f)
        }
    }
}
