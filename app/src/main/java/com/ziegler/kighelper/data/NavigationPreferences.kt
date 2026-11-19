package com.ziegler.kighelper.data

/** 顶级导航页的路由值；与 AppRoutes 保持一致，集中在此避免持久化层依赖 UI。 */
const val NAVIGATION_ROUTE_MAIN = "main"
const val NAVIGATION_ROUTE_INPUT = "input"
const val NAVIGATION_ROUTE_CAMERA = "camera"
const val NAVIGATION_ROUTE_EDIT = "edit"

val DEFAULT_NAVIGATION_ORDER: List<String> = listOf(
    NAVIGATION_ROUTE_MAIN, NAVIGATION_ROUTE_INPUT, NAVIGATION_ROUTE_CAMERA, NAVIGATION_ROUTE_EDIT
)

val NAVIGATION_ROUTES: Set<String> = DEFAULT_NAVIGATION_ORDER.toSet()

/** 工具页承载设置入口，必须保持可用，避免用户无法重新打开导航配置。 */
internal val LOCKED_NAVIGATION_ROUTES: Set<String> = setOf(NAVIGATION_ROUTE_EDIT)

/** 把逗号分隔的存储值解析为完整、去重且顺序稳定的导航列表。 */
fun parseNavigationOrder(raw: String?): List<String> {
    return normalizeNavigationOrder(raw?.split(',') ?: emptyList())
}

/** 清理未知和重复路由，并把缺失的页面按默认顺序追加到末尾。 */
fun normalizeNavigationOrder(order: List<String>): List<String> {
    val sanitized = order.map { it.trim() }.filter { it in NAVIGATION_ROUTES }.distinct()
    return sanitized + DEFAULT_NAVIGATION_ORDER.filter { it !in sanitized }
}

/** 清理未知路由和不可关闭页面；null 视为没有禁用任何页面。 */
fun normalizeDisabledNavigationRoutes(routes: Set<String>?): Set<String> {
    return routes.orEmpty().filter { it in NAVIGATION_ROUTES && it !in LOCKED_NAVIGATION_ROUTES }
        .toSet()
}

/** 按用户排序返回实际启用的导航路由。 */
fun resolvedNavigationRoutes(
    order: List<String>, disabledRoutes: Set<String>
): List<String> {
    val normalizedOrder = normalizeNavigationOrder(order)
    val disabled = normalizeDisabledNavigationRoutes(disabledRoutes)
    return normalizedOrder.filterNot { it in disabled }
}

/** 第一个启用的页面作为首页；工具页不可关闭，因此兜底始终有效。 */
fun navigationHomeRoute(order: List<String>, disabledRoutes: Set<String>): String {
    return resolvedNavigationRoutes(order, disabledRoutes).firstOrNull() ?: NAVIGATION_ROUTE_EDIT
}
