package com.ziegler.kighelper.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationPreferencesTest {

    @Test
    fun parseNavigationOrderUsesDefaultsWhenStorageIsMissingOrEmpty() {
        assertEquals(DEFAULT_NAVIGATION_ORDER, parseNavigationOrder(null))
        assertEquals(DEFAULT_NAVIGATION_ORDER, parseNavigationOrder(""))
    }

    @Test
    fun parseNavigationOrderRemovesUnknownAndDuplicateRoutes() {
        assertEquals(
            listOf(
                NAVIGATION_ROUTE_CAMERA,
                NAVIGATION_ROUTE_MAIN,
                NAVIGATION_ROUTE_INPUT,
                NAVIGATION_ROUTE_EDIT
            ), parseNavigationOrder("camera,unknown,camera, main")
        )
    }

    @Test
    fun normalizeNavigationOrderAppendsMissingRoutes() {
        assertEquals(
            listOf(
                NAVIGATION_ROUTE_CAMERA,
                NAVIGATION_ROUTE_MAIN,
                NAVIGATION_ROUTE_INPUT,
                NAVIGATION_ROUTE_EDIT
            ), normalizeNavigationOrder(
                listOf(NAVIGATION_ROUTE_CAMERA, NAVIGATION_ROUTE_MAIN)
            )
        )
    }

    @Test
    fun normalizeDisabledRoutesIgnoresUnknownAndLockedRoutes() {
        assertEquals(
            setOf(NAVIGATION_ROUTE_INPUT), normalizeDisabledNavigationRoutes(
                setOf(NAVIGATION_ROUTE_INPUT, "unknown", NAVIGATION_ROUTE_EDIT)
            )
        )
    }

    @Test
    fun resolvedNavigationRoutesSkipsDisabledPages() {
        assertEquals(
            listOf(
                NAVIGATION_ROUTE_MAIN, NAVIGATION_ROUTE_CAMERA, NAVIGATION_ROUTE_EDIT
            ), resolvedNavigationRoutes(
                DEFAULT_NAVIGATION_ORDER, setOf(NAVIGATION_ROUTE_INPUT)
            )
        )
    }

    @Test
    fun homeRouteUsesFirstEnabledPage() {
        assertEquals(
            NAVIGATION_ROUTE_CAMERA, navigationHomeRoute(
                listOf(
                    NAVIGATION_ROUTE_MAIN,
                    NAVIGATION_ROUTE_CAMERA,
                    NAVIGATION_ROUTE_INPUT,
                    NAVIGATION_ROUTE_EDIT
                ), setOf(NAVIGATION_ROUTE_MAIN)
            )
        )
    }

    @Test
    fun homeRouteFallsBackToToolboxWhenToggleablePagesAreDisabled() {
        assertEquals(
            NAVIGATION_ROUTE_EDIT, navigationHomeRoute(
                DEFAULT_NAVIGATION_ORDER, setOf(
                    NAVIGATION_ROUTE_MAIN, NAVIGATION_ROUTE_INPUT, NAVIGATION_ROUTE_CAMERA
                )
            )
        )
    }
}
