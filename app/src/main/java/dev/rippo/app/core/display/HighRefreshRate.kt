package dev.rippo.app.core.display

/**
 * 单个显示模式的最小描述（对应 Android `Display.Mode` 的 modeId / 宽度 / 高度 / 刷新率），
 * 纯 Kotlin 数据类，便于在 JVM 单测里验证高刷新率选择策略。
 */
data class DisplayRefreshMode(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

/** 最高刷新率至少要达到 90Hz 才视为高刷屏，普通 60Hz 屏绝不改动。 */
internal const val HIGH_REFRESH_MIN_HZ = 90f

/** 目标刷新率需比当前至少高 5Hz，避免在同档刷新率之间无意义切换。 */
internal const val HIGH_REFRESH_MIN_GAIN_HZ = 5f

private fun DisplayRefreshMode.isValid(): Boolean =
    modeId >= 0 &&
        width > 0 &&
        height > 0 &&
        refreshRate.isFinite() &&
        refreshRate > 0f

/**
 * 从设备支持的显示模式中选出应应用的高刷新率 modeId；不该切换时返回 null。
 *
 * 约束：
 * - 只在**与当前模式宽高完全一致**的既有模式里挑最高刷新率，绝不改变分辨率或宽高比，
 *   避免部分机型切到高刷模式时出现画面比例/清晰度跳变；
 * - 当前模式必须存在于有效模式列表中，否则不冒险切换；
 * - 候选最高刷新率需 ≥ 90Hz、且比当前刷新率高至少 5Hz；
 * - 已是最高刷新率、普通屏、空列表、异常值（NaN/Infinity/零或负尺寸）一律返回 null。
 */
fun selectHighRefreshModeId(
    modes: List<DisplayRefreshMode>,
    currentModeId: Int,
): Int? {
    val validModes = modes.filter { it.isValid() }
    val current = validModes.firstOrNull { it.modeId == currentModeId } ?: return null
    val sameResolutionModes = validModes.filter {
        it.width == current.width && it.height == current.height
    }
    val best = sameResolutionModes.maxByOrNull { it.refreshRate } ?: return null
    if (best.refreshRate < HIGH_REFRESH_MIN_HZ) return null
    if (best.refreshRate - current.refreshRate < HIGH_REFRESH_MIN_GAIN_HZ) return null
    if (best.modeId == current.modeId) return null
    return best.modeId
}
