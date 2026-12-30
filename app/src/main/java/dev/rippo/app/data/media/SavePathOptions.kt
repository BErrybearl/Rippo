package dev.rippo.app.data.media

/**
 * 「图片保存路径 / 视频保存路径」候选（§W5E-3）。
 *
 * [relativePath] 是 Android MediaStore `RELATIVE_PATH` 的完整取值（相对外部存储根），
 * 形如 `Pictures/Rippo` / `Movies/Rippo`；Android Q+ 的 MediaStore 写入不需要任何外部存储权限。
 */
data class SavePathOption(
    val label: String,
    val relativePath: String,
)

/**
 * 纯 Kotlin 的保存路径校验与归一化 helper（不依赖 Android，可 JVM 单测）。
 *
 * 只接受落在对应根目录（图片 `Pictures/`、视频 `Movies/`）下的子目录：
 * 不接受 `..` / `.` 段、绝对路径注入与超长值；非法值一律回退默认目录。
 */
object SavePathOptions {
    const val DEFAULT_IMAGE_PATH = "Pictures/Rippo"
    const val DEFAULT_VIDEO_PATH = "Movies/Rippo"

    /** 设置页「图片保存路径」可选子目录（默认置顶）。 */
    val imageOptions: List<SavePathOption> = listOf(
        SavePathOption("Pictures/Rippo（默认）", DEFAULT_IMAGE_PATH),
        SavePathOption("Pictures/Weibo", "Pictures/Weibo"),
        SavePathOption("Pictures/Download", "Pictures/Download"),
    )

    /** 设置页「视频保存路径」可选子目录（默认置顶）。 */
    val videoOptions: List<SavePathOption> = listOf(
        SavePathOption("Movies/Rippo（默认）", DEFAULT_VIDEO_PATH),
        SavePathOption("Movies/Weibo", "Movies/Weibo"),
        SavePathOption("Movies/Download", "Movies/Download"),
    )

    /** 白名单外的自定义值最大长度（防止异常长路径写入 MediaStore）。 */
    const val MAX_PATH_LENGTH: Int = 128

    /**
     * 归一化：去空白、反斜杠转正斜杠、去首尾/重复斜杠、逐段去空白。
     * 不做合法性判断（用 [isValidImagePath] / [isValidVideoPath]）。
     */
    fun normalize(raw: String?): String {
        val text = raw.orEmpty().trim().replace('\\', '/')
        if (text.isEmpty()) return ""
        return text.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("/")
    }

    /** 图片路径必须是 `Pictures/` 下的合法子目录。 */
    fun isValidImagePath(raw: String?): Boolean = isValidPath(raw, "Pictures")

    /** 视频路径必须是 `Movies/` 下的合法子目录。 */
    fun isValidVideoPath(raw: String?): Boolean = isValidPath(raw, "Movies")

    /** 读取存储值 → 合法则归一化返回（根目录规范为 Pictures/Movies），否则回退默认。 */
    fun resolveImagePath(raw: String?): String =
        if (isValidImagePath(raw)) canonicalize(raw, "Pictures") else DEFAULT_IMAGE_PATH

    /** 读取存储值 → 合法则归一化返回（根目录规范为 Pictures/Movies），否则回退默认。 */
    fun resolveVideoPath(raw: String?): String =
        if (isValidVideoPath(raw)) canonicalize(raw, "Movies") else DEFAULT_VIDEO_PATH

    /** 从完整 RELATIVE_PATH 取根目录下的子目录（给旧版 `File(Environment.getExternalStoragePublicDirectory(...), subDir)` 用）。 */
    fun subDirectory(relativePath: String?): String {
        val segments = normalize(relativePath).split('/').filter { it.isNotEmpty() }
        return if (segments.size <= 1) "" else segments.drop(1).joinToString("/")
    }

    private fun isValidPath(raw: String?, root: String): Boolean {
        val normalized = normalize(raw)
        if (normalized.isEmpty() || normalized.length > MAX_PATH_LENGTH) return false
        val segments = normalized.split('/')
        if (segments.size < 2) return false
        if (!segments[0].equals(root, ignoreCase = true)) return false
        return segments.all { segment ->
            segment.isNotEmpty() && segment != "." && segment != ".." &&
                segment.none { it == ':' || it == '\u0000' }
        }
    }

    private fun canonicalize(raw: String?, root: String): String {
        val rest = normalize(raw).split('/').drop(1).joinToString("/")
        return "$root/$rest"
    }
}
