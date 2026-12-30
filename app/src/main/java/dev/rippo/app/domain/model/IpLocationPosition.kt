package dev.rippo.app.domain.model

/**
 * V5 Wave 6C · IP 属地的三种显示位置（阶段 1 仅提供枚举与界面接线点，阶段 2 再接入偏好持久化）。
 *
 * - [HEADER_SUBLINE]：推荐默认。跟随头像/ID 下方元信息列（时间 · 属地 · 来自设备），彻底腾空底部操作栏。
 * - [FOOTER_ABOVE]：正文/配图下方、底部操作栏上方的独立 11sp 极轻元信息行（pin 图标 + 属地 · POI · 已编辑）。
 * - [HIDDEN]：隐藏 IP 属地。
 */
enum class IpLocationPosition(val key: String, val label: String) {
    HEADER_SUBLINE("HEADER_SUBLINE", "头栏元信息"),
    FOOTER_ABOVE("FOOTER_ABOVE", "底栏上方"),
    HIDDEN("HIDDEN", "隐藏属地"),
    ;

    companion object {
        /** 容错解析持久化 key：未知/空值回退推荐默认 [HEADER_SUBLINE]。 */
        fun fromKey(key: String?): IpLocationPosition =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: HEADER_SUBLINE
    }
}
