package com.deletehorizon.homewidget.pure

import java.util.Locale

/** One selectable app: flattened ComponentName string plus its display label. */
data class AppChoice(val component: String, val label: String)

/**
 * Result of splitting a (possibly search-filtered) app list into the
 * saved-shortcut section and the remaining apps.
 *
 * [favorites] keep the order of the saved component list; [others] are in
 * label order. Both are empty when nothing matches.
 */
data class FavoriteSections(
    val favorites: List<AppChoice>,
    val others: List<AppChoice>,
) {
    val ordered: List<AppChoice> get() = favorites + others
    val hasFavorites: Boolean get() = favorites.isNotEmpty()
}

/** Pure list logic for the app shortcut picker and the all-apps search. */
object AppShortcutLogic {

    /** Appends [choice] unless already selected. There is no count limit. */
    fun add(list: List<AppChoice>, choice: AppChoice): List<AppChoice> =
        if (list.any { it.component == choice.component }) {
            list
        } else {
            list + choice
        }

    /**
     * Toggles [choice] in the ordered multi-selection: a choice that is
     * not selected is appended at the end (in tap order), a selected one
     * is removed. Turning an app off and back on therefore moves it to
     * the end, while choices that were never touched keep their place --
     * including entries whose app is no longer in the loaded list, which
     * stay in the list (and keep their slot) until explicitly toggled off.
     */
    fun toggle(list: List<AppChoice>, choice: AppChoice): List<AppChoice> =
        if (list.any { it.component == choice.component }) {
            list.filter { it.component != choice.component }
        } else {
            list + choice
        }

    /**
     * Same toggle for a bare component list (the saved favorites): removes
     * [component] when present, otherwise appends it at the end.
     */
    fun toggle(list: List<String>, component: String): List<String> =
        if (component in list) list.filter { it != component } else list + component

    /** Alias of [toggle] for component lists, named after what it toggles. */
    fun toggleComponent(list: List<String>, component: String): List<String> =
        toggle(list, component)

    /** Alias of the component-list [toggle], for favorite-list call sites. */
    fun toggleFavorite(list: List<String>, component: String): List<String> =
        toggle(list, component)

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

    /**
     * Splits [list] into saved favorites first (in the order given by
     * [favoriteComponents]) and the rest in label order.
     *
     * Favorite components that are not in [list] -- deleted or no longer
     * launchable apps the settings still mention -- are skipped, repeated
     * favorite entries are collapsed, and a favorite never reappears in
     * [FavoriteSections.others]. Duplicate entries in [list] itself keep
     * only their first occurrence, so no app is shown twice at all.
     */
    fun sectionedByFavorites(
        list: List<AppChoice>,
        favoriteComponents: List<String>,
    ): FavoriteSections {
        val byComponent = LinkedHashMap<String, AppChoice>()
        for (choice in list) {
            if (choice.component !in byComponent) {
                byComponent[choice.component] = choice
            }
        }
        val seenFavorites = mutableSetOf<String>()
        val favorites = favoriteComponents.mapNotNull { flat ->
            if (seenFavorites.add(flat)) byComponent[flat] else null
        }
        val favoriteSet = favorites.map { it.component }.toSet()
        val others = sortedByLabel(
            byComponent.values.filter { it.component !in favoriteSet },
        )
        return FavoriteSections(favorites, others)
    }

    /** [sectionedByFavorites] flattened: favorites in saved order, then the rest by label. */
    fun favoritesFirst(
        list: List<AppChoice>,
        favoriteComponents: List<String>,
    ): List<AppChoice> = sectionedByFavorites(list, favoriteComponents).ordered

    /** Partial-match search on the label, case-insensitive; blank query returns all. */
    fun filterByQuery(list: List<AppChoice>, query: String): List<AppChoice> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return list
        return list.filter { it.label.lowercase(Locale.ROOT).contains(q) }
    }
}
