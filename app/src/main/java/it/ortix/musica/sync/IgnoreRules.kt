// Da Ortix File, senza cambiare le regole. GPL-3.0-or-later.
package it.ortix.musica.sync

/**
 * Applica i modelli di `.stignore` come li restituisce `db/ignores` nel campo `expanded`.
 *
 * Serve solo a spiegare perché un file manca dall'indice: non fa mai comparire il verde.
 */
class IgnoreRules(expanded: List<String>) {
    private class Rule(val regex: Regex, val include: Boolean)

    private val rules = expanded.mapNotNull { parse(it) }

    fun matches(relativePath: String): Boolean =
        rules.firstOrNull { it.regex.matches(relativePath) }?.include == false

    private fun parse(line: String): Rule? {
        var pattern = line.trim()
        if (pattern.isEmpty() || pattern.startsWith("//")) return null
        var include = false
        var ignoreCase = false
        while (true) {
            pattern = when {
                pattern.startsWith("!") -> { include = true; pattern.substring(1) }
                pattern.startsWith("(?i)") -> { ignoreCase = true; pattern.substring(4) }
                pattern.startsWith("(?d)") -> pattern.substring(4)
                else -> break
            }
        }
        val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
        return try {
            Rule(Regex(globToRegex(pattern.removePrefix("/")), options), include)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun globToRegex(glob: String): String = buildString {
        var i = 0
        var braces = 0
        while (i < glob.length) {
            when (val c = glob[i]) {
                '*' -> if (glob.startsWith("**", i)) { append(".*"); i++ } else append("[^/]*")
                '?' -> append("[^/]")
                '[' -> {
                    val end = glob.indexOf(']', i + 1)
                    if (end < 0) append("\\[") else {
                        val body = glob.substring(i + 1, end)
                        append('[').append(if (body.startsWith("!")) "^" + body.drop(1) else body)
                            .append(']')
                        i = end
                    }
                }
                '{' -> { append("(?:"); braces++ }
                '}' -> if (braces > 0) { append(')'); braces-- } else append("\\}")
                ',' -> append(if (braces > 0) "|" else ",")
                '\\' -> if (i + 1 < glob.length) append(Regex.escape(glob[++i].toString()))
                else -> append(Regex.escape(c.toString()))
            }
            i++
        }
    }

    companion object {
        private val INTERNAL = listOf(".stfolder", ".stignore", ".stversions")

        /** File che Syncthing non invia mai, qualunque sia `.stignore`. */
        fun isInternal(relativePath: String): Boolean {
            val first = relativePath.substringBefore('/')
            val name = relativePath.substringAfterLast('/')
            return first in INTERNAL || name.startsWith(".syncthing.") || name.startsWith("~syncthing~")
        }
    }
}
