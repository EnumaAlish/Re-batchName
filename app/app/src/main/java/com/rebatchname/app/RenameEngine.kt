package com.rebatchname.app

data class FileEntry(val name: String, val isDirectory: Boolean)

enum class ManualTemplate(val label: String) {
    XXX_N("XXX+n"),
    N_XXX("n+XXX"),
    XXX_N_YYY("XXX+n+YYY"),
    N_ONLY("仅 n")
}

/** 将文件名拆成 (basename, ext)，ext 含前导点；无扩展名时 ext 为空 */
fun splitName(name: String): Pair<String, String> {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
}

private fun digitCount(value: Int): Int {
    var d = 1
    var bound = 10
    while (value >= bound) {
        d++
        bound *= 10
    }
    return d
}

/** 手动批量改名：按顺序生成新名 */
fun buildManualNames(
    orderedNames: List<String>,
    template: ManualTemplate,
    prefix: String,
    suffix: String,
    start: Int,
    extraDigit: Boolean
): List<String> {
    if (orderedNames.isEmpty()) return emptyList()
    val maxNumber = start + orderedNames.size - 1
    val width = maxOf(1, digitCount(maxNumber) + if (extraDigit) 1 else 0)
    return orderedNames.mapIndexed { i, name ->
        val (base, ext) = splitName(name)
        val ns = (start + i).toString().padStart(width, '0')
        val newBase = when (template) {
            ManualTemplate.XXX_N -> prefix + ns
            ManualTemplate.N_XXX -> ns + prefix
            ManualTemplate.XXX_N_YYY -> prefix + ns + suffix
            ManualTemplate.N_ONLY -> ns
        }
        newBase + ext
    }
}

/** 前后缀追加：在原名前/后加字符，扩展名保持不变 */
fun buildAppendNames(names: List<String>, front: String, back: String): List<String> =
    names.map { name ->
        val (base, ext) = splitName(name)
        front + base + back + ext
    }

// ---------------- 自动识别补零 ----------------

sealed class AutoPadResult {
    data class Ready(val newNames: List<String>) : AutoPadResult()
    data class ChooseGroup(val groups: List<SeqGroup>) : AutoPadResult()
    data object NoSequence : AutoPadResult()
}

data class SeqGroup(val index: Int, val sample: String)

private fun isDigits(s: String) = s.isNotEmpty() && s.all { it.isDigit() }

/** 提取末尾连续数字段，返回 (core, tailDigits) */
private fun splitTrailingDigits(s: String): Pair<String, String> {
    var i = s.length
    while (i > 0 && s[i - 1].isDigit()) i--
    return s.substring(0, i) to s.substring(i)
}

private fun longestCommonPrefix(strings: List<String>): String {
    if (strings.isEmpty()) return ""
    val first = strings.first()
    var i = 0
    while (i < first.length && strings.all { it.length > i && it[i] == first[i] }) i++
    return first.substring(0, i)
}

private fun longestCommonSuffix(strings: List<String>): String {
    if (strings.isEmpty()) return ""
    val first = strings.first()
    var len = 0
    while (len < first.length && strings.all { it.length > len && it[it.length - 1 - len] == first[first.length - 1 - len] }) len++
    return first.substring(first.length - len)
}

private sealed class Tok {
    data class D(val s: String) : Tok()
    data class T(val s: String) : Tok()
}

private fun tokenize(s: String): List<Tok> {
    val out = mutableListOf<Tok>()
    var i = 0
    while (i < s.length) {
        val start = i
        val digit = s[i].isDigit()
        while (i < s.length && s[i].isDigit() == digit) i++
        val seg = s.substring(start, i)
        out += if (digit) Tok.D(seg) else Tok.T(seg)
    }
    return out
}

/** 自动识别文件名中的序号并补零（保留值，不重编号） */
fun buildAutoPad(names: List<String>): AutoPadResult {
    if (names.size < 2) return AutoPadResult.NoSequence
    val bases = names.map { splitName(it).first }
    val exts = names.map { splitName(it).second }

    // 1) 末尾数字法：覆盖 IMG_1 / IMG_10 / IMG_100 等最常见情形
    val cores = bases.map { splitTrailingDigits(it).first }
    val tails = bases.map { splitTrailingDigits(it).second }
    val allCoresSame = cores.first().isNotEmpty() && cores.all { it == cores.first() }
    val tailsNumeric = tails.all { isDigits(it) }
    if (allCoresSame && tailsNumeric) {
        val identical = tails.all { it == tails.first() }
        if (!identical) {
            val width = tails.maxOf { it.length }
            val newNames = bases.indices.map { i -> cores[i] + tails[i].padStart(width, '0') + exts[i] }
            return AutoPadResult.Ready(newNames)
        }
        return AutoPadResult.Ready(names)
    }

    // 2) 中间法：LCP/LCS 取出差异段
    val lcp = longestCommonPrefix(bases)
    val lcs = longestCommonSuffix(bases)
    val middles = bases.map { b ->
        val end = b.length - lcs.length
        if (end < lcp.length) "" else b.substring(lcp.length, end)
    }
    if (middles.any { it.isEmpty() }) return AutoPadResult.NoSequence

    val tokenized = middles.map { tokenize(it) }
    val first = tokenized.first()
    val consistent = tokenized.all { toks ->
        toks.size == first.size &&
            toks.indices.all { j ->
                val a = toks[j]
                val b = first[j]
                when {
                    a is Tok.D && b is Tok.D -> true
                    a is Tok.T && b is Tok.T -> a.s == b.s
                    else -> false
                }
            }
    }
    if (!consistent) return AutoPadResult.NoSequence

    val digitPositions = first.indices.filter { first[it] is Tok.D }
    return when (digitPositions.size) {
        0 -> AutoPadResult.NoSequence
        1 -> {
            val pos = digitPositions[0]
            val width = tokenized.maxOf { (it[pos] as Tok.D).s.length }
            val newBases = tokenized.map { toks ->
                val sb = StringBuilder()
                for (j in toks.indices) {
                    sb.append(if (j == pos) (toks[j] as Tok.D).s.padStart(width, '0') else (toks[j] as Tok.T).s)
                }
                sb.toString()
            }
            val newNames = bases.indices.map { i -> lcp + newBases[i] + lcs + exts[i] }
            AutoPadResult.Ready(newNames)
        }
        else -> {
            val groups = digitPositions.mapIndexed { ord, pos -> SeqGroup(ord, (first[pos] as Tok.D).s) }
            AutoPadResult.ChooseGroup(groups)
        }
    }
}

/** 多数字段时，按用户选定的字段补零 */
fun buildAutoPadForGroup(names: List<String>, groupIndex: Int): List<String> {
    val bases = names.map { splitName(it).first }
    val exts = names.map { splitName(it).second }
    val lcp = longestCommonPrefix(bases)
    val lcs = longestCommonSuffix(bases)
    val middles = bases.map { b ->
        val end = b.length - lcs.length
        if (end < lcp.length) "" else b.substring(lcp.length, end)
    }
    val tokenized = middles.map { tokenize(it) }
    val first = tokenized.first()
    val digitPositions = first.indices.filter { first[it] is Tok.D }
    val pos = digitPositions[groupIndex]
    val width = tokenized.maxOf { (it[pos] as Tok.D).s.length }
    val newBases = tokenized.map { toks ->
        val sb = StringBuilder()
        for (j in toks.indices) {
            sb.append(if (j == pos) (toks[j] as Tok.D).s.padStart(width, '0') else (toks[j] as Tok.T).s)
        }
        sb.toString()
    }
    return bases.indices.map { i -> lcp + newBases[i] + lcs + exts[i] }
}

/** 冲突检测 + 执行重命名（在给定目录内） */
data class RenameResult(
    val success: Int,
    val skippedConflict: List<String>,
    val skippedNoop: Int,
    val failed: List<String>
)
