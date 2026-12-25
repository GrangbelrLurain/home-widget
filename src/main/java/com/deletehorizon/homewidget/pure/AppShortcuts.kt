package com.deletehorizon.homewidget.pure

import java.util.Locale

/** One selectable app: flattened ComponentName string plus its display label. */
data class AppChoice(val component: String, val label: String)

/** Pure list logic for the app shortcut picker and the all-apps search. */
object AppShortcutLogic {

    const val MAX_APP_SHORTCUTS = 6

    /** Appends [choice] unless already selected or the list is full. */
    fun add(list: List<AppChoice>, choice: AppChoice): List<AppChoice> =
        if (list.size >= MAX_APP_SHORTCUTS || list.any { it.component == choice.component }) {
            list
        } else {
            list + choice
        }

    fun removeAt(list: List<AppChoice>, index: Int): List<AppChoice> =
        if (index in list.indices) list.filterIndexed { i, _ -> i != index } else list

    /** Swaps the item at [index] with its neighbor in direction [delta] (+1 down, -1 up). */
    fun move(list: List<AppChoice>, index: Int, delta: Int): List<AppChoice> {
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return list
        return list.toMutableList().apply {
            val item = removeAt(index)
            add(target, item)
        }
    }

    /** Case-insensitive label order (Korean included), component as tie-break. */
    fun sortedByLabel(list: List<AppChoice>): List<AppChoice> =
        list.sortedWith(
            compareBy<AppChoice> { it.label.lowercase(Locale.ROOT) }.thenBy { it.component },
        )

    /** Partial-match search on the label, case-insensitive; blank query returns all. */
    fun filterByQuery(list: List<AppChoice>, query: String): List<AppChoice> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return list
        return list.filter { it.label.lowercase(Locale.ROOT).contains(q) }
    }
}
