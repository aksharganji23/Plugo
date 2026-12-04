package com.aksharganji23.plugo.notify

import android.content.Context
import com.aksharganji23.plugo.data.Prefs

/**
 * 300+ Tenglish messages from assets/messages.txt, grouped by category.
 * A random one is picked each time and recently used ones are skipped, so it stays fresh.
 */
object MessageBank {
    @Volatile private var cache: Map<String, List<String>>? = null

    private fun load(context: Context): Map<String, List<String>> = cache ?: synchronized(this) {
        cache ?: run {
            val map = LinkedHashMap<String, MutableList<String>>()
            var cat: String? = null
            context.assets.open("messages.txt").bufferedReader().useLines { lines ->
                lines.forEach { raw ->
                    val line = raw.trim()
                    when {
                        line.isEmpty() -> {}
                        line.startsWith("#") -> {
                            val name = line.removePrefix("#").trim()
                            // "# low" starts a category; longer "# comment lines" are ignored.
                            if (name.isNotEmpty() && ' ' !in name) cat = name
                        }
                        cat != null -> map.getOrPut(cat!!) { mutableListOf() }.add(line)
                    }
                }
            }
            map.also { cache = it }
        }
    }

    fun count(context: Context): Int = load(context).values.sumOf { it.size }

    /** Picks a message from [category] and fills the {placeholders}. */
    fun pick(context: Context, category: String, vars: Map<String, String> = emptyMap()): String {
        val list = load(context)[category].orEmpty()
        if (list.isEmpty()) return vars.values.joinToString(" ")
        val key = "recent_$category"
        val recent = Prefs.getString(context, key).orEmpty().split(',').mapNotNull { it.toIntOrNull() }
        val avoid = recent.takeLast((list.size * 2 / 3).coerceAtMost(25)).toSet()
        val choices = list.indices.filter { it !in avoid }.ifEmpty { list.indices.toList() }
        val i = choices.random()
        Prefs.putString(context, key, (recent + i).takeLast(25).joinToString(","))
        var text = list[i]
        vars.forEach { (k, v) -> text = text.replace("{$k}", v) }
        return text
    }

    /** Same as [pick] but stable for one subject (e.g. one app on one screen), so text doesn't change on every redraw. */
    fun stable(context: Context, category: String, seed: String, vars: Map<String, String>): String {
        val list = load(context)[category].orEmpty()
        if (list.isEmpty()) return ""
        var text = list[Math.floorMod(seed.hashCode(), list.size)]
        vars.forEach { (k, v) -> text = text.replace("{$k}", v) }
        return text
    }
}
