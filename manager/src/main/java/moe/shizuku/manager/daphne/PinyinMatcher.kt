package moe.shizuku.manager.daphne

import android.util.LruCache
import net.sourceforge.pinyin4j.PinyinHelper
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType

/**
 * App search for Daphne's 冻结 tab and authorization lists.
 *
 * Fixes the Hail (aistra0528/Hail) search bug: with "T9 搜索" on, Hail set the SearchView's
 * EditText to InputType.TYPE_CLASS_PHONE, which brings up a dial pad, so letters, pinyin and
 * Chinese could not be typed at all; and its matcher only tried pinyin while the system locale was
 * Chinese. Here the search field is always a normal text field, and a query matches when it is
 * found in any of: the label, the package name, the full pinyin of the label, the pinyin initials
 * (e.g. "wx" → 微信), or – only when the query is all digits – the T9 keys of the pinyin.
 */
object PinyinMatcher {
    private class Index(val label: String, val full: String, val initials: String, val t9Full: String, val t9Initials: String)

    private val cache = LruCache<String, Index>(2048)

    private val format = HanyuPinyinOutputFormat().apply {
        caseType = HanyuPinyinCaseType.LOWERCASE
        toneType = HanyuPinyinToneType.WITHOUT_TONE
        vCharType = HanyuPinyinVCharType.WITH_V
    }

    private fun t9(c: Char): Char = when (c.lowercaseChar()) {
        in 'a'..'c' -> '2'; in 'd'..'f' -> '3'; in 'g'..'i' -> '4'; in 'j'..'l' -> '5'
        in 'm'..'o' -> '6'; in 'p'..'s' -> '7'; in 't'..'v' -> '8'; in 'w'..'z' -> '9'
        else -> c
    }

    private fun index(label: String): Index {
        cache.get(label)?.let { return it }
        val full = StringBuilder()
        val initials = StringBuilder()
        var prevLatin = false
        for (ch in label) {
            val py = if (ch.code in 0x3400..0x9FFF) {
                runCatching { PinyinHelper.toHanyuPinyinStringArray(ch, format) }.getOrNull()?.firstOrNull()
            } else null
            if (py != null && py.isNotEmpty()) {
                full.append(py); initials.append(py[0]); prevLatin = false
            } else if (ch.isLetterOrDigit()) {
                val l = ch.lowercaseChar()
                full.append(l)
                // A Latin word contributes its first letter to the initials ("Google 相机" -> "gxj").
                if (!prevLatin) initials.append(l)
                prevLatin = true
            } else {
                prevLatin = false
            }
        }
        val idx = Index(label.lowercase(), full.toString(), initials.toString(),
            full.map(::t9).joinToString(""), initials.map(::t9).joinToString(""))
        cache.put(label, idx)
        return idx
    }

    fun matches(label: String?, query: String?, packageName: String? = null): Boolean {
        val q = query?.trim()?.lowercase().orEmpty()
        if (q.isEmpty()) return true
        if (packageName != null && packageName.lowercase().contains(q)) return true
        if (label.isNullOrEmpty()) return false
        val i = index(label)
        if (i.label.contains(q)) return true
        val compact = q.replace(" ", "")
        if (i.full.contains(compact) || i.initials.contains(compact)) return true
        if (compact.all { it.isDigit() } && (i.t9Full.contains(compact) || i.t9Initials.contains(compact))) return true
        return false
    }
}
