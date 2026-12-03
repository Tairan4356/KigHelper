package com.ziegler.kighelper.ui.navigation

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.data.NAVIGATION_ROUTE_CAMERA
import com.ziegler.kighelper.data.NAVIGATION_ROUTE_EDIT
import com.ziegler.kighelper.data.NAVIGATION_ROUTE_INPUT
import com.ziegler.kighelper.data.NAVIGATION_ROUTE_MAIN
import com.ziegler.kighelper.data.navigationHomeRoute
import com.ziegler.kighelper.data.resolvedNavigationRoutes

/**
 * 集中管理路由，避免页面中散落硬编码字符串。
 */
object AppRoutes {
    const val MAIN = NAVIGATION_ROUTE_MAIN
    const val INPUT = NAVIGATION_ROUTE_INPUT
    const val CAMERA = NAVIGATION_ROUTE_CAMERA
    const val EDIT = NAVIGATION_ROUTE_EDIT
    const val TIMELINE = "timeline"
    const val PHRASE_MANAGEMENT = "phrase_management"
    const val VOICE_SETTINGS = "voice_settings"
    const val ABOUT = "about"
    const val SETTINGS = "settings"

    /** 设置页的可选分区参数，取值见 SettingsSection.routeValue。 */
    const val SETTINGS_SECTION_ARG = "section"
    const val SETTINGS_PATTERN = "$SETTINGS?$SETTINGS_SECTION_ARG={$SETTINGS_SECTION_ARG}"
    const val SOCIAL_CARD_EDIT = "social_card_edit"
    const val ONBOARDING = "onboarding"

    const val ADD_EDIT = "add_edit"
    const val PHRASE_ID_ARG = "id"
    const val GROUP_ID_ARG = "groupId"
    const val ADD_EDIT_PATTERN =
        "$ADD_EDIT?$PHRASE_ID_ARG={$PHRASE_ID_ARG}&$GROUP_ID_ARG={$GROUP_ID_ARG}"

    fun addEditRoute(phraseId: String? = null, groupId: String? = null): String {
        val queryParams = buildList {
            phraseId?.let {
                add("$PHRASE_ID_ARG=${Uri.encode(it)}")
            }
            groupId?.let {
                add("$GROUP_ID_ARG=${Uri.encode(it)}")
            }
        }

        return if (queryParams.isEmpty()) ADD_EDIT else "$ADD_EDIT?${queryParams.joinToString("&")}"
    }

    /** 生成设置页路由；section 用于进入页面后定位到指定设置分区。 */
    fun settingsRoute(section: String? = null): String {
        return if (section == null) {
            SETTINGS
        } else {
            "$SETTINGS?$SETTINGS_SECTION_ARG=${Uri.encode(section)}"
        }
    }
}

data class TopLevelDestination(
    val route: String, @param:StringRes val labelRes: Int, val icon: ImageVector
)

val topLevelDestinations = listOf(
    TopLevelDestination(AppRoutes.MAIN, R.string.navigation_tab_main, Icons.Filled.Home),
    TopLevelDestination(AppRoutes.INPUT, R.string.navigation_tab_input, Icons.Filled.Keyboard),
    TopLevelDestination(AppRoutes.CAMERA, R.string.navigation_tab_camera, Icons.Filled.PhotoCamera),
    TopLevelDestination(AppRoutes.EDIT, R.string.navigation_tab_edit, Icons.Filled.Build)
)

val topLevelRoutes = topLevelDestinations.map { it.route }.toSet()

/** 按用户配置的顺序返回实际启用的导航页面。 */
fun AppSettings.enabledTopLevelDestinations(): List<TopLevelDestination> {
    val destinationsByRoute = topLevelDestinations.associateBy { it.route }
    return resolvedNavigationRoutes(
        navigationOrder, disabledNavigationRoutes
    ).mapNotNull { destinationsByRoute[it] }
}

/** 第一个启用的导航页面作为应用首页。 */
fun AppSettings.homeRoute(): String {
    return navigationHomeRoute(navigationOrder, disabledNavigationRoutes)
}

/**
 * 顶层页面导航统一保留状态，避免重复创建页面实例。
 */
fun NavController.navigateToTopLevelDestination(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}
