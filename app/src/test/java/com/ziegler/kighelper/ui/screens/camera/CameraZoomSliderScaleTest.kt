package com.ziegler.kighelper.ui.screens.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraZoomSliderScaleTest {

    @Test
    fun evenlySpacesMinLensesAndMax() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(1f, 0.57f, 2f), minRatio = 0.5267f, maxRatio = 10f
        )
        val scale = resolveZoomSliderScale(lenses, 0.5267f, 10f)

        assertEquals(listOf(0.5267f, 0.57f, 1f, 2f, 10f), scale.stops)
        assertEquals(0f, scale.positionOfStop(0.5267f)!!, 0.0001f)
        assertEquals(0.25f, scale.positionOfStop(0.57f)!!, 0.0001f)
        assertEquals(0.5f, scale.positionOfStop(1f)!!, 0.0001f)
        assertEquals(0.75f, scale.positionOfStop(2f)!!, 0.0001f)
        assertEquals(1f, scale.positionOfStop(10f)!!, 0.0001f)
    }

    @Test
    fun keepsMainLensCenteredWhenWideLensIsSeparate() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.63f, 1f, 4.75f), minRatio = 0.5f, maxRatio = 10f
        )
        val scale = resolveZoomSliderScale(lenses, 0.5f, 10f)

        assertEquals(listOf(0.5f, 0.63f, 1f, 4.75f, 10f), scale.stops)
        assertEquals(0.5f, scale.positionOfStop(1f)!!, 0.0001f)
    }

    @Test
    fun roundTripsRatiosThroughSliderPositions() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.57f, 1f, 2f), minRatio = 0.5267f, maxRatio = 10f
        )
        val scale = resolveZoomSliderScale(lenses, 0.5267f, 10f)

        listOf(0.5267f, 0.57f, 0.8f, 1f, 1.5f, 2f, 5f, 10f).forEach { ratio ->
            val position = scale.positionFor(ratio)
            assertTrue(position in 0f..1f)
            assertEquals(ratio, scale.ratioFor(position), ratio * 0.001f)
        }
    }

    @Test
    fun mergesNearlyIdenticalStops() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.53f, 1f, 2f), minRatio = 0.5267f, maxRatio = 10f
        )
        val scale = resolveZoomSliderScale(lenses, 0.5267f, 10f)

        assertEquals(listOf(0.5267f, 1f, 2f, 10f), scale.stops)
        assertEquals(1f / 3f, scale.positionOfStop(1f)!!, 0.0001f)
    }

    @Test
    fun keepsMaxWhenItIsCloseToLastLens() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.6f, 1f, 2f), minRatio = 0.6f, maxRatio = 2.02f
        )
        val scale = resolveZoomSliderScale(lenses, 0.6f, 2.02f)

        assertEquals(listOf(0.6f, 1f, 2.02f), scale.stops)
    }

    @Test
    fun reportsMissingStopAndUnavailableFixedZoom() {
        val scale = resolveZoomSliderScale(
            lenses = listOf(CameraLens(1f, "1×", CameraLensKind.MAIN)), minRatio = 1f, maxRatio = 8f
        )
        assertNull(scale.positionOfStop(2f))

        val fixed = resolveZoomSliderScale(
            lenses = listOf(CameraLens(1f, "1×", CameraLensKind.MAIN)), minRatio = 1f, maxRatio = 1f
        )
        assertFalse(fixed.isAvailable)
    }
}
