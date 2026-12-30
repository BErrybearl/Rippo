package dev.rippo.app.core.text

/**
 * Classification for one contiguous segment produced by [MyersTextDiff.diff].
 */
enum class DiffKind {
    EQUAL,
    ADDED,
    REMOVED,
}

/**
 * A merged contiguous run of characters sharing the same [DiffKind].
 */
data class DiffSegment(
    val text: String,
    val kind: DiffKind,
)

/**
 * Summary of image additions, removals, and unchanged images between two post revisions.
 */
data class ImageDiffSummary(
    val addedUrls: List<String>,
    val removedUrls: List<String>,
    val keptCount: Int,
)

/**
 * Clean-room pure-Kotlin O(ND) Myers diff over Unicode code points, plus CDN-normalized image diffing.
 *
 * Designed for short-to-medium social post edit histories with bounded worst-case CPU and memory:
 * common prefix/suffix trimming runs first, and if the remaining middle exceeds [MAX_DIFF_TOKENS]
 * or requires more than [MAX_D] edits, the algorithm gracefully falls back to a single
 * REMOVED/ADDED replacement block surrounded by the common prefix and suffix.
 */
object MyersTextDiff {

    /** Combined middle token limit (old + new code points after prefix/suffix trim). */
    const val MAX_DIFF_TOKENS: Int = 2000

    /** Maximum Myers edit distance explored before falling back. */
    const val MAX_D: Int = 400

    /**
     * Computes a minimal (or safely bounded fallback) character-level diff from [oldText] to [newText].
     * Adjacent segments of the same [DiffKind] are always merged.
     *
     * Invariants:
     * - Concatenating all `EQUAL` and `REMOVED` segments equals [oldText].
     * - Concatenating all `EQUAL` and `ADDED` segments equals [newText].
     */
    fun diff(oldText: String, newText: String): List<DiffSegment> {
        if (oldText == newText) {
            return if (oldText.isEmpty()) emptyList() else listOf(DiffSegment(oldText, DiffKind.EQUAL))
        }
        if (oldText.isEmpty()) {
            return listOf(DiffSegment(newText, DiffKind.ADDED))
        }
        if (newText.isEmpty()) {
            return listOf(DiffSegment(oldText, DiffKind.REMOVED))
        }

        val oldCp = toCodePoints(oldText)
        val newCp = toCodePoints(newText)

        var prefixLen = 0
        val minLen = minOf(oldCp.size, newCp.size)
        while (prefixLen < minLen && oldCp[prefixLen] == newCp[prefixLen]) {
            prefixLen++
        }

        var suffixLen = 0
        val maxSuffix = minLen - prefixLen
        while (suffixLen < maxSuffix &&
            oldCp[oldCp.size - 1 - suffixLen] == newCp[newCp.size - 1 - suffixLen]
        ) {
            suffixLen++
        }

        val midOld = oldCp.copyOfRange(prefixLen, oldCp.size - suffixLen)
        val midNew = newCp.copyOfRange(prefixLen, newCp.size - suffixLen)

        val result = ArrayList<DiffSegment>()
        if (prefixLen > 0) {
            result.add(DiffSegment(fromCodePoints(oldCp, 0, prefixLen), DiffKind.EQUAL))
        }

        val middleSegments = when {
            midOld.isEmpty() && midNew.isEmpty() -> emptyList()
            midOld.isEmpty() -> listOf(DiffSegment(fromCodePoints(midNew, 0, midNew.size), DiffKind.ADDED))
            midNew.isEmpty() -> listOf(DiffSegment(fromCodePoints(midOld, 0, midOld.size), DiffKind.REMOVED))
            midOld.size + midNew.size > MAX_DIFF_TOKENS -> fallbackReplace(midOld, midNew)
            else -> runMyers(midOld, midNew) ?: fallbackReplace(midOld, midNew)
        }
        result.addAll(middleSegments)

        if (suffixLen > 0) {
            result.add(DiffSegment(fromCodePoints(oldCp, oldCp.size - suffixLen, oldCp.size), DiffKind.EQUAL))
        }

        return mergeAdjacent(result)
    }

    /**
     * Compares [olderUrls] and [newerUrls] by normalized image basename/filename so Sina CDN
     * host or size path variants (e.g. `wx1.sinaimg.cn/orj360/foo.jpg` vs `wx4.sinaimg.cn/large/foo.jpg`)
     * do not produce false additions or removals.
     */
    fun computeImageDiff(olderUrls: List<String>, newerUrls: List<String>): ImageDiffSummary {
        val olderClean = olderUrls.filter { it.isNotBlank() }
        val newerClean = newerUrls.filter { it.isNotBlank() }

        val olderCounts = HashMap<String, Int>(olderClean.size)
        for (url in olderClean) {
            val key = normalizeImageKey(url)
            olderCounts[key] = (olderCounts[key] ?: 0) + 1
        }

        val added = ArrayList<String>()
        var keptCount = 0
        for (url in newerClean) {
            val key = normalizeImageKey(url)
            val remaining = olderCounts[key] ?: 0
            if (remaining > 0) {
                olderCounts[key] = remaining - 1
                keptCount++
            } else {
                added.add(url)
            }
        }

        val newerCounts = HashMap<String, Int>(newerClean.size)
        for (url in newerClean) {
            val key = normalizeImageKey(url)
            newerCounts[key] = (newerCounts[key] ?: 0) + 1
        }

        val removed = ArrayList<String>()
        for (url in olderClean) {
            val key = normalizeImageKey(url)
            val remaining = newerCounts[key] ?: 0
            if (remaining > 0) {
                newerCounts[key] = remaining - 1
            } else {
                removed.add(url)
            }
        }

        return ImageDiffSummary(
            addedUrls = added,
            removedUrls = removed,
            keptCount = keptCount,
        )
    }

    internal fun normalizeImageKey(url: String): String {
        val trimmed = url.trim()
        val noFragment = trimmed.substringBefore('#')
        val noQuery = noFragment.substringBefore('?')
        val normalizedSlashes = noQuery.replace('\\', '/').trimEnd('/')
        val basename = normalizedSlashes.substringAfterLast('/')
        return (if (basename.isNotBlank()) basename else normalizedSlashes).lowercase()
    }

    private fun fallbackReplace(oldMid: IntArray, newMid: IntArray): List<DiffSegment> = listOf(
        DiffSegment(fromCodePoints(oldMid, 0, oldMid.size), DiffKind.REMOVED),
        DiffSegment(fromCodePoints(newMid, 0, newMid.size), DiffKind.ADDED),
    )

    private fun runMyers(a: IntArray, b: IntArray): List<DiffSegment>? {
        val n = a.size
        val m = b.size
        val maxD = minOf(MAX_D, n + m).coerceAtLeast(1)
        val offset = maxD
        val v = IntArray(2 * maxD + 1)
        val trace = ArrayList<IntArray>(minOf(maxD + 1, 64))

        for (d in 0..maxD) {
            trace.add(v.copyOf())
            for (k in -d..d step 2) {
                val idx = k + offset
                var x = if (k == -d || (k != d && v[idx - 1] < v[idx + 1])) {
                    v[idx + 1]
                } else {
                    v[idx - 1] + 1
                }
                var y = x - k
                while (x < n && y < m && a[x] == b[y]) {
                    x++
                    y++
                }
                v[idx] = x
                if (x >= n && y >= m) {
                    return backtrack(trace, offset, a, b, n, m)
                }
            }
        }
        return null
    }

    private fun backtrack(
        trace: List<IntArray>,
        offset: Int,
        a: IntArray,
        b: IntArray,
        endX: Int,
        endY: Int,
    ): List<DiffSegment> {
        var x = endX
        var y = endY
        val revKinds = ArrayList<DiffKind>(endX + endY)
        val revCodePoints = ArrayList<Int>(endX + endY)

        for (d in trace.lastIndex downTo 0) {
            val prevV = trace[d]
            if (d == 0) {
                while (x > 0 && y > 0) {
                    x--
                    y--
                    revKinds.add(DiffKind.EQUAL)
                    revCodePoints.add(a[x])
                }
                break
            }
            val k = x - y
            val prevK = if (k == -d || (k != d && prevV[k - 1 + offset] < prevV[k + 1 + offset])) {
                k + 1
            } else {
                k - 1
            }
            val prevX = prevV[prevK + offset]
            val prevY = prevX - prevK

            while (x > prevX && y > prevY) {
                x--
                y--
                revKinds.add(DiffKind.EQUAL)
                revCodePoints.add(a[x])
            }
            if (x == prevX) {
                y--
                revKinds.add(DiffKind.ADDED)
                revCodePoints.add(b[y])
            } else {
                x--
                revKinds.add(DiffKind.REMOVED)
                revCodePoints.add(a[x])
            }
        }

        val segments = ArrayList<DiffSegment>()
        var i = revKinds.lastIndex
        while (i >= 0) {
            val kind = revKinds[i]
            val sb = StringBuilder()
            while (i >= 0 && revKinds[i] == kind) {
                sb.appendCodePoint(revCodePoints[i])
                i--
            }
            if (sb.isNotEmpty()) {
                segments.add(DiffSegment(sb.toString(), kind))
            }
        }
        return segments
    }

    private fun mergeAdjacent(segments: List<DiffSegment>): List<DiffSegment> {
        if (segments.size <= 1) return segments
        val merged = ArrayList<DiffSegment>(segments.size)
        for (segment in segments) {
            if (segment.text.isEmpty()) continue
            val last = merged.lastOrNull()
            if (last != null && last.kind == segment.kind) {
                merged[merged.lastIndex] = last.copy(text = last.text + segment.text)
            } else {
                merged.add(segment)
            }
        }
        return merged
    }

    private fun toCodePoints(text: String): IntArray {
        val count = text.codePointCount(0, text.length)
        val result = IntArray(count)
        var offset = 0
        var i = 0
        while (offset < text.length) {
            val cp = text.codePointAt(offset)
            result[i++] = cp
            offset += Character.charCount(cp)
        }
        return result
    }

    private fun fromCodePoints(codePoints: IntArray, start: Int, endExclusive: Int): String {
        val sb = StringBuilder(endExclusive - start)
        for (i in start until endExclusive) {
            sb.appendCodePoint(codePoints[i])
        }
        return sb.toString()
    }
}
