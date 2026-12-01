package com.ziegler.kighelper.ui.screens.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraLensResolverTest {

    @Test
    fun resolvesDetectedLensesAndMainCameraInAscendingOrder() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(2f, 0.6f), minRatio = 0.6f, maxRatio = 10f
        )

        assertEquals(listOf(0.6f, 1f, 2f), lenses.map { it.ratio })
        assertEquals(listOf("0.6×", "1×", "2×"), lenses.map { it.label })
        assertEquals(
            listOf(CameraLensKind.ULTRA_WIDE, CameraLensKind.MAIN, CameraLensKind.TELE),
            lenses.map { it.kind })
    }

    @Test
    fun deduplicatesNearlyEqualPhysicalRatios() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(1.01f, 1.98f, 2.02f), minRatio = 1f, maxRatio = 5f
        )

        assertEquals(listOf(1f, 1.98f), lenses.map { it.ratio })
    }

    @Test
    fun deduplicatesLensesThatWouldShowTheSameLabel() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.76f, 0.84f), minRatio = 0.5f, maxRatio = 5f
        )

        assertEquals(listOf("0.8×", "1×"), lenses.map { it.label })
    }

    @Test
    fun keepsStandardMainAnchorWhenPhysicalRatioIsNearlyOne() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.96f, 1.04f), minRatio = 0.5f, maxRatio = 5f
        )

        assertEquals(listOf(1f), lenses.map { it.ratio })
        assertEquals("1×", lenses.single().label)
    }

    @Test
    fun hidesPhysicalLensesOutsideLogicalZoomRange() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.5f, 2f, 10f), minRatio = 1f, maxRatio = 5f
        )

        assertEquals(listOf(1f, 2f), lenses.map { it.ratio })
    }

    @Test
    fun fallsBackToMainCameraWhenNoPhysicalLensIsExposed() {
        val lenses = resolveCameraLenses(
            physicalRatios = emptyList(), minRatio = 1f, maxRatio = 8f
        )

        assertEquals(listOf(CameraLens(1f, "1×", CameraLensKind.MAIN)), lenses)
    }

    @Test
    fun classifiesWideMainAndTeleLenses() {
        assertEquals(CameraLensKind.ULTRA_WIDE, cameraLensKind(0.6f))
        assertEquals(CameraLensKind.WIDE, cameraLensKind(0.8f))
        assertEquals(CameraLensKind.MAIN, cameraLensKind(1f))
        assertEquals(CameraLensKind.TELE, cameraLensKind(2f))
    }

    @Test
    fun formatsRatiosWithAtMostOneDecimal() {
        assertEquals("0.8×", formatZoomRatio(0.82f))
        assertEquals("1×", formatZoomRatio(1f))
        assertEquals("2×", formatZoomRatio(2f))
        assertEquals("2.5×", formatZoomRatio(2.46f))
    }

    @Test
    fun selectsNearestLensInLogSpace() {
        val lenses = resolveCameraLenses(
            physicalRatios = listOf(0.5f, 2f), minRatio = 0.5f, maxRatio = 10f
        )

        assertEquals(1f, activeCameraLens(lenses, 1.2f)?.ratio)
        assertEquals(2f, activeCameraLens(lenses, 1.8f)?.ratio)
        assertEquals(0.5f, activeCameraLens(lenses, 0.55f)?.ratio)
    }

    @Test
    fun zoomAvailabilityReflectsCameraRange() {
        assertTrue(CameraZoomState(minRatio = 0.5f, maxRatio = 8f).isAvailable)
        assertTrue(!CameraZoomState(minRatio = 1f, maxRatio = 1f).isAvailable)
    }
}
