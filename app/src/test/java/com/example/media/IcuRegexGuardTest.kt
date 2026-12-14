package com.example.media

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * حارس ICU (كراش إقلاع v1.0.65 → إصلاح v1.0.66):
 * محرك Regex في Android هو ICU لا JVM، وقوس }
 * حرفي غير مهربّ يقبله JVM في الاختبارات ويرفضه
 * ICU عند إنشاء النمط على الهاتف — نمطان في
 * ExternalSubtitle أسقطا التطبيق عند الإقلاع ولم
 * تلتقطهما أي اختبارات. هذا الاختبار يمسح مصدر
 * الإنتاج نفسه ويفحص كل نمط Regex حرفي بقواعد
 * ICU التي تخالف JVM:
 * - { حرفي خارج فئة أحرف لا يبدأ محدِّد كمية
 *   صالحاً {n}/{n,}/{n,m}، و} حرفي غير مهربّ.
 * - إقحام $غير مهربّ داخل النمط (قيمته قد تحمل
 *   } أو أي ميتا) — Regex.escape وحده المسموح.
 * - مجموعات علم (?...) بأعلام JVM وحدها.
 * - \p{Is...}/\p{In...} صيغة JVM للخط/الكتلة.
 * - وسيط Regex غير حرفي (متغير/تجميع مجهول):
 *   لا يُفحص آلياً فيُرفض حتى يُدقَّق يدوياً
 *   ويُكتب حرفياً أو مهربّاً.
 * حدّ صادق: أنماط تُبنى وقت التشغيل من بيانات
 * خارجية لا يراها المسح؛ لا موضع كهذا اليوم
 * (كل الإقحامات مهربّة بـRegex.escape).
 */
class IcuRegexGuardTest {

    private fun mainSourceDir(): File {
        var dir: File? = File(
            System.getProperty("user.dir")
        ).absoluteFile
        repeat(5) {
            val base = dir ?: return@repeat
            for (candidate in listOf(
                File(base, "src/main/java"),
                File(base, "app/src/main/java")
            )) {
                if (candidate.isDirectory) return candidate
            }
            dir = base.parentFile
        }
        fail("لم يُعثر على مجلد مصدر الإنتاج للمسح")
        error("unreachable")
    }

    /** حرفية سلسلة عند [start]: نصها وفهرس ما بعدها. */
    private fun readLiteral(
        src: String,
        start: Int
    ): Pair<String, Int>? {
        if (src.startsWith("\"\"\"", start)) {
            val end = src.indexOf("\"\"\"", start + 3)
            if (end < 0) return null
            return src.substring(start + 3, end) to end + 3
        }
        if (start < src.length && src[start] == '"') {
            val out = StringBuilder()
            var i = start + 1
            while (i < src.length) {
                val c = src[i]
                if (c == '"') return out.toString() to i + 1
                if (c == '\\' && i + 1 < src.length) {
                    when (val n = src[i + 1]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        // \$ دولار حرفي في النمط لا إقحام:
                        // علامة مؤقتة حتى لا يُقرأ إقحاماً.
                        '$' -> out.append('\u0001')
                        'u' -> {
                            val hex = src.substring(
                                i + 2,
                                minOf(i + 6, src.length)
                            )
                            out.append(
                                hex.toIntOrNull(16)
                                    ?.toChar() ?: 'u'
                            )
                            i += 4
                        }
                        else -> out.append(n)
                    }
                    i += 2
                } else {
                    out.append(c)
                    i++
                }
            }
            return null
        }
        return null
    }

    private fun skipWhitespace(src: String, from: Int): Int {
        var i = from
        while (i < src.length && src[i].isWhitespace()) i++
        return i
    }

    /**
     * نمط Regex( عند [openParenEnd]: حرفيات مجمّعة
     * بـ+ وRegex.escape(...) وحدها، أو null إن كان
     * الوسيط غير حرفي.
     */
    private fun readPatternArgument(
        src: String,
        openParenEnd: Int
    ): String? {
        val parts = StringBuilder()
        var i = openParenEnd
        while (true) {
            i = skipWhitespace(src, i)
            val literal = readLiteral(src, i)
            if (literal != null) {
                parts.append(literal.first)
                i = literal.second
            } else if (src.startsWith("Regex.escape(", i)) {
                // قيمة مهربّة: حرف عادي في النمط.
                var depth = 0
                var j = i + "Regex.escape".length
                while (j < src.length) {
                    if (src[j] == '(') depth++
                    if (src[j] == ')') {
                        depth--
                        if (depth == 0) {
                            j++
                            break
                        }
                    }
                    j++
                }
                parts.append('Q')
                i = j
            } else {
                return null
            }
            val next = skipWhitespace(src, i)
            if (next < src.length && src[next] == '+') {
                i = next + 1
            } else {
                return parts.toString()
            }
        }
    }

    /** إقحامات غير مهربّة تُستبدل بحرف وتُبلَّغ. */
    private fun stripInterpolations(
        pattern: String,
        violations: MutableList<String>,
        where: String
    ): String {
        val out = StringBuilder()
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '$' && i + 1 < pattern.length &&
                pattern[i + 1] == '{'
            ) {
                var depth = 1
                var j = i + 2
                while (j < pattern.length && depth > 0) {
                    if (pattern[j] == '{') depth++
                    if (pattern[j] == '}') depth--
                    j++
                }
                val expr = pattern.substring(i + 2, j - 1)
                if (!expr.startsWith("Regex.escape(")) {
                    violations.add(
                        "$where: إقحام غير مهربّ \${$expr}"
                    )
                }
                out.append('Q')
                i = j
            } else if (c == '$' && i + 1 < pattern.length &&
                (pattern[i + 1].isLetter() ||
                    pattern[i + 1] == '_')
            ) {
                var j = i + 1
                while (j < pattern.length &&
                    (pattern[j].isLetterOrDigit() ||
                        pattern[j] == '_')
                ) {
                    j++
                }
                violations.add(
                    "$where: إقحام غير مهربّ " +
                        pattern.substring(i, j)
                )
                out.append('Q')
                i = j
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** طول محدِّد كمية {n}/{n,}/{n,m} عند [i] أو 0. */
    private fun quantifierLength(
        pattern: String,
        i: Int
    ): Int {
        var j = i + 1
        val digitsStart = j
        while (j < pattern.length &&
            pattern[j].isDigit()
        ) {
            j++
        }
        if (j == digitsStart) return 0
        if (j < pattern.length && pattern[j] == ',') {
            j++
            while (j < pattern.length &&
                pattern[j].isDigit()
            ) {
                j++
            }
        }
        return if (j < pattern.length &&
            pattern[j] == '}'
        ) {
            j - i + 1
        } else {
            0
        }
    }

    private fun analyzePattern(
        pattern: String,
        violations: MutableList<String>,
        where: String
    ) {
        var i = 0
        var classDepth = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '\\' && i + 1 < pattern.length) {
                val next = pattern[i + 1]
                if (next == 'Q') {
                    val end = pattern.indexOf("\\E", i + 2)
                    i = if (end >= 0) end + 2
                    else pattern.length
                    continue
                }
                if ((next == 'p' || next == 'P') &&
                    i + 2 < pattern.length &&
                    pattern[i + 2] == '{'
                ) {
                    val end = pattern.indexOf('}', i + 3)
                    if (end > i) {
                        val prop = pattern.substring(
                            i + 3, end
                        )
                        if (Regex("^(Is|In)[A-Z]")
                                .containsMatchIn(prop)
                        ) {
                            violations.add(
                                "$where: \\p{$prop} صيغة " +
                                    "JVM قد يرفضها ICU"
                            )
                        }
                        i = end + 1
                        continue
                    }
                }
                i += 2
                continue
            }
            if (classDepth > 0) {
                if (c == '[') classDepth++
                if (c == ']') classDepth--
                i++
                continue
            }
            when (c) {
                '[' -> {
                    classDepth = 1
                    i++
                    if (i < pattern.length &&
                        pattern[i] == '^'
                    ) {
                        i++
                    }
                    // ] أول الفئة حرفي.
                    if (i < pattern.length &&
                        pattern[i] == ']'
                    ) {
                        i++
                    }
                }
                '{' -> {
                    val len = quantifierLength(pattern, i)
                    if (len == 0) {
                        violations.add(
                            "$where: { حرفي غير مهربّ " +
                                "يرفضه ICU في: $pattern"
                        )
                        i++
                    } else {
                        i += len
                    }
                }
                '}' -> {
                    violations.add(
                        "$where: } حرفي غير مهربّ " +
                            "يرفضه ICU في: $pattern"
                    )
                    i++
                }
                '(' -> {
                    if (pattern.startsWith("(?", i)) {
                        var j = i + 2
                        while (j < pattern.length &&
                            (pattern[j].isLetter() ||
                                pattern[j] == '-')
                        ) {
                            j++
                        }
                        if (j > i + 2 &&
                            j < pattern.length &&
                            (pattern[j] == ':' ||
                                pattern[j] == ')')
                        ) {
                            val flags = pattern.substring(
                                i + 2, j
                            ).replace("-", "")
                            val bad = flags.filter {
                                it !in "imsx"
                            }
                            if (bad.isNotEmpty()) {
                                violations.add(
                                    "$where: أعلام (?$flags) " +
                                        "فيها $bad قد تكون " +
                                        "JVM وحدها"
                                )
                            }
                            i = j + 1
                            continue
                        }
                    }
                    i++
                }
                else -> i++
            }
        }
    }

    @Test
    fun `every production regex is ICU safe`() {
        val root = mainSourceDir()
        val violations = mutableListOf<String>()
        var scanned = 0
        val constructors = Regex(
            "\\bRegex\\s*\\(|\\bPattern\\.compile\\s*\\("
        )
        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val src = file.readText()
                val rel = file.relativeTo(root).path
                for (match in constructors.findAll(src)) {
                    scanned++
                    val line = src.substring(
                        0, match.range.first
                    ).count { it == '\n' } + 1
                    val where = "$rel:$line"
                    val pattern = readPatternArgument(
                        src, match.range.last + 1
                    )
                    if (pattern == null) {
                        violations.add(
                            "$where: وسيط Regex غير حرفي " +
                                "لا يُفحص آلياً — اكتبه " +
                                "حرفياً أو هرّب قيمه"
                        )
                    } else {
                        val clean = stripInterpolations(
                            pattern, violations, where
                        )
                        analyzePattern(
                            clean, violations, where
                        )
                    }
                }
                if (src.contains(".toRegex(")) {
                    violations.add(
                        "$rel: toRegex() خارج مسح الحارس" +
                            " — استعمل Regex(...) حرفياً"
                    )
                }
            }
        // مسح فارغ نجاح كاذب: الأنماط اليوم بالمئات.
        assertTrue(
            "مسح الحارس وجد $scanned نمطاً فقط",
            scanned > 100
        )
        assertTrue(
            "أنماط يرفضها ICU أو غير مفحوصة:\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    @Test
    fun `guard analyzer catches the v1065 crash shape`() {
        // شكل الكراش نفسه يجب أن يُلتقط، وإصلاحه يمرّ.
        val bad = mutableListOf<String>()
        analyzePattern(
            "^[ \\t]*(\\{[^}]*})+", bad, "test"
        )
        assertTrue(bad.isNotEmpty())
        val good = mutableListOf<String>()
        analyzePattern(
            "^[ \\t]*(\\{[^}]*\\})+", good, "test"
        )
        assertTrue(good.isEmpty())
        // محدِّدات الكمية وفئات الأحرف ليست مخالفة.
        val quantifiers = mutableListOf<String>()
        analyzePattern(
            "\\d{3,4}[^{}]*{2,}", quantifiers, "test"
        )
        assertTrue(quantifiers.isEmpty())
    }
}
