package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppShortcutsTest {

    private fun choice(n: Int, label: String = "앱$n") =
        AppChoice("com.example.app$n/.MainActivity", label)

    @Test
    fun addAppendsWithoutCountLimitAndSkipsDuplicates() {
        var list = emptyList<AppChoice>()
        for (i in 1..30) list = AppShortcutLogic.add(list, choice(i))
        assertEquals(30, list.size)
        // The seventh (and thirtieth) app is accepted: no count limit.
        assertEquals(choice(7), list[6])
        // Duplicate component is still refused.
        val withDup = AppShortcutLogic.add(listOf(choice(1)), choice(1, "다른 이름"))
        assertEquals(1, withDup.size)
        assertEquals("앱1", withDup[0].label)
        assertEquals(30, AppShortcutLogic.add(list, choice(1)).size)
        // Move/remove keep working on a long list.
        val moved = AppShortcutLogic.move(list, 29, -1)
        assertEquals(list[28], moved[29])
        assertEquals(list[29], moved[28])
        assertEquals(29, AppShortcutLogic.removeAt(list, 0).size)
    }

    @Test
    fun moveSwapsWithNeighborAndClampsAtEnds() {
        val list = listOf(choice(1), choice(2), choice(3))
        assertEquals(
            listOf(choice(2), choice(1), choice(3)),
            AppShortcutLogic.move(list, 1, -1),
        )
        assertEquals(
            listOf(choice(1), choice(3), choice(2)),
            AppShortcutLogic.move(list, 1, 1),
        )
        assertEquals(list, AppShortcutLogic.move(list, 0, -1))
        assertEquals(list, AppShortcutLogic.move(list, 2, 1))
        assertEquals(list, AppShortcutLogic.move(list, 9, 1))
    }

    @Test
    fun removeAtDropsItemAndIgnoresOutOfRange() {
        val list = listOf(choice(1), choice(2), choice(3))
        assertEquals(listOf(choice(1), choice(3)), AppShortcutLogic.removeAt(list, 1))
        assertEquals(list, AppShortcutLogic.removeAt(list, 3))
        assertEquals(list, AppShortcutLogic.removeAt(list, -1))
    }

    @Test
    fun sortedByLabelIsCaseInsensitiveWithKorean() {
        val list = listOf(
            choice(1, "banana"),
            choice(2, "Apple"),
            choice(3, "가나다"),
            choice(4, "나라"),
        )
        val sorted = AppShortcutLogic.sortedByLabel(list)
        assertEquals(listOf("Apple", "banana", "가나다", "나라"), sorted.map { it.label })
    }

    @Test
    fun filterByQueryPartialCaseInsensitiveIncludingKorean() {
        val list = listOf(
            choice(1, "카카오톡"),
            choice(2, "Kakao Maps"),
            choice(3, "네이버 지도"),
            choice(4, "Clock"),
        )
        assertEquals(list, AppShortcutLogic.filterByQuery(list, ""))
        assertEquals(list, AppShortcutLogic.filterByQuery(list, "   "))
        assertEquals(
            listOf("Kakao Maps"),
            AppShortcutLogic.filterByQuery(list, "KAKAO").map { it.label },
        )
        assertEquals(
            listOf("카카오톡"),
            AppShortcutLogic.filterByQuery(list, "카카오").map { it.label },
        )
        assertEquals(
            listOf("네이버 지도"),
            AppShortcutLogic.filterByQuery(list, "지도").map { it.label },
        )
        assertEquals(
            listOf("Clock"),
            AppShortcutLogic.filterByQuery(list, "clo").map { it.label },
        )
        assertTrue(AppShortcutLogic.filterByQuery(list, "없는앱").isEmpty())
    }

    @Test
    fun favoritesFirstKeepsSavedOrderThenSortsRestWithoutDuplicates() {
        val list = listOf(
            choice(1, "delta"),
            choice(2, "Alpha"),
            choice(3, "charlie"),
            choice(4, "Bravo"),
            choice(5, "echo"),
        )
        // Saved order is charlie, then Alpha; a missing favorite and a
        // repeated favorite entry must not appear anywhere.
        val favorites = listOf(
            choice(3).component,
            "com.example.gone/.MainActivity",
            choice(2).component,
            choice(3).component,
        )
        val sections = AppShortcutLogic.sectionedByFavorites(list, favorites)
        assertEquals(listOf("charlie", "Alpha"), sections.favorites.map { it.label })
        // The rest is name-sorted and the favorites are not repeated below.
        assertEquals(listOf("Bravo", "delta", "echo"), sections.others.map { it.label })
        assertEquals(
            listOf("charlie", "Alpha", "Bravo", "delta", "echo"),
            AppShortcutLogic.favoritesFirst(list, favorites).map { it.label },
        )
        assertEquals(5, AppShortcutLogic.favoritesFirst(list, favorites).distinctBy { it.component }.size)
    }

    @Test
    fun favoritesFirstWithNoSavedFavoritesIsPlainLabelOrder() {
        val list = listOf(choice(1, "delta"), choice(2, "Alpha"), choice(3, "charlie"))
        val sections = AppShortcutLogic.sectionedByFavorites(list, emptyList())
        assertTrue(sections.favorites.isEmpty())
        assertEquals(listOf("Alpha", "charlie", "delta"), sections.others.map { it.label })
        assertEquals(
            AppShortcutLogic.sortedByLabel(list),
            AppShortcutLogic.favoritesFirst(list, emptyList()),
        )
        // Favorites that are all gone (deleted apps) behave like none saved.
        val gone = AppShortcutLogic.sectionedByFavorites(
            list,
            listOf("com.example.gone/.MainActivity"),
        )
        assertTrue(gone.favorites.isEmpty())
        assertEquals(sections.others, gone.others)
    }

    @Test
    fun searchKeepsFavoritesFirstAndReportsEmptySections() {
        val list = listOf(
            choice(1, "카카오톡"),
            choice(2, "카카오 지도"),
            choice(3, "네이버 지도"),
            choice(4, "Clock"),
        )
        val favorites = listOf(choice(3).component, choice(1).component)

        // Blank query: favorites in saved order, then the rest by label.
        val all = AppShortcutLogic.sectionedByFavorites(list, favorites)
        assertEquals(listOf("네이버 지도", "카카오톡"), all.favorites.map { it.label })
        assertEquals(listOf("Clock", "카카오 지도"), all.others.map { it.label })

        // Search matching both sections: favorite still first.
        val both = AppShortcutLogic.sectionedByFavorites(
            AppShortcutLogic.filterByQuery(list, "카카오"),
            favorites,
        )
        assertEquals(listOf("카카오톡"), both.favorites.map { it.label })
        assertEquals(listOf("카카오 지도"), both.others.map { it.label })

        // Search matching only a plain app: the favorite section is empty,
        // so its heading must be hidden by the caller.
        val othersOnly = AppShortcutLogic.sectionedByFavorites(
            AppShortcutLogic.filterByQuery(list, "Clock"),
            favorites,
        )
        assertTrue(othersOnly.favorites.isEmpty())
        assertEquals(listOf("Clock"), othersOnly.others.map { it.label })

        // Search matching only a favorite: the plain section is empty.
        val favoritesOnly = AppShortcutLogic.sectionedByFavorites(
            AppShortcutLogic.filterByQuery(list, "네이버"),
            favorites,
        )
        assertEquals(listOf("네이버 지도"), favoritesOnly.favorites.map { it.label })
        assertTrue(favoritesOnly.others.isEmpty())
    }

    @Test
    fun sameLabelAppsStaySeparateByComponent() {
        val list = listOf(
            choice(1, "같은 이름"),
            choice(2, "같은 이름"),
            choice(3, "다른 이름"),
        )
        // The second same-named app is the favorite; both must still show,
        // exactly once each, keyed by component rather than label.
        val sections = AppShortcutLogic.sectionedByFavorites(
            list,
            listOf(choice(2).component),
        )
        assertEquals(listOf(choice(2, "같은 이름")), sections.favorites)
        assertEquals(listOf(choice(1, "같은 이름"), choice(3, "다른 이름")), sections.others)
        assertEquals(3, sections.ordered.distinctBy { it.component }.size)
    }

    @Test
    fun duplicateComponentsInInputCollapseToFirstOccurrence() {
        val list = listOf(
            choice(1, "첫 이름"),
            choice(1, "둘째 이름"),
            choice(2, "다른 앱"),
            choice(2, "다른 앱"),
        )
        // A duplicated favorite shows once, with the first label seen.
        val sections = AppShortcutLogic.sectionedByFavorites(
            list,
            listOf(choice(1).component),
        )
        assertEquals(listOf(choice(1, "첫 이름")), sections.favorites)
        assertEquals(listOf(choice(2, "다른 앱")), sections.others)
        assertEquals(2, sections.ordered.size)
        // Without favorites the duplicates collapse the same way.
        assertEquals(
            listOf(choice(2, "다른 앱"), choice(1, "첫 이름")),
            AppShortcutLogic.favoritesFirst(list, emptyList()),
        )
    }

    @Test
    fun toggleAppendsInTapOrderRemovesAndReappendsAtEnd() {
        var selection = listOf(choice(1), choice(2))
        // New apps append in tap order; existing picks keep their place.
        selection = AppShortcutLogic.toggle(selection, choice(3))
        selection = AppShortcutLogic.toggle(selection, choice(4))
        assertEquals(
            listOf(choice(1), choice(2), choice(3), choice(4)),
            selection,
        )
        // Toggling a selected app removes it without moving the rest.
        selection = AppShortcutLogic.toggle(selection, choice(2))
        assertEquals(listOf(choice(1), choice(3), choice(4)), selection)
        // Toggling it back on sends it to the end, not its old slot.
        selection = AppShortcutLogic.toggle(selection, choice(2))
        assertEquals(listOf(choice(1), choice(3), choice(4), choice(2)), selection)
        // Toggling everything off empties the selection.
        for (choice in selection.toList()) {
            selection = AppShortcutLogic.toggle(selection, choice)
        }
        assertTrue(selection.isEmpty())
    }

    @Test
    fun toggleKeepsEntriesMissingFromLoadedListInPlace() {
        // An existing favorite whose app is no longer installed/launchable
        // is not in the loaded list, but the selection list still carries
        // it: toggling other apps must not drop or move it.
        val gone = choice(9, "없는 앱")
        var selection = listOf(choice(1), gone, choice(2))
        selection = AppShortcutLogic.toggle(selection, choice(3))
        assertEquals(listOf(choice(1), gone, choice(2), choice(3)), selection)
        selection = AppShortcutLogic.toggle(selection, choice(1))
        assertEquals(listOf(gone, choice(2), choice(3)), selection)
    }

    @Test
    fun toggleComponentListAppendsRemovesAndReappendsAtEnd() {
        val a = choice(1).component
        val b = choice(2).component
        val c = choice(3).component
        var favorites = listOf(a, b)
        favorites = AppShortcutLogic.toggle(favorites, c)
        assertEquals(listOf(a, b, c), favorites)
        favorites = AppShortcutLogic.toggle(favorites, a)
        assertEquals(listOf(b, c), favorites)
        favorites = AppShortcutLogic.toggle(favorites, a)
        assertEquals(listOf(b, c, a), favorites)
        assertEquals(listOf(c, a), AppShortcutLogic.toggle(favorites, b))
        // Toggling by the overload keeps duplicates out of a clean list.
        assertTrue(AppShortcutLogic.toggle(favorites, c).count { it == c } == 0)
    }

    @Test
    fun mergeExternalChangesKeepsScreenEditsWhenStoredUnchanged() {
        val baseline = listOf(choice(1), choice(2))
        val current = listOf(choice(2), choice(1), choice(3))
        assertEquals(
            current,
            AppShortcutLogic.mergeExternalChanges(baseline, current, baseline),
        )
    }

    @Test
    fun mergeExternalChangesAdoptsStoredVerbatimWhenScreenUntouched() {
        val baseline = listOf(choice(1), choice(2))
        // External reorder plus an addition: stored order wins entirely.
        val stored = listOf(choice(2), choice(3), choice(1))
        assertEquals(
            stored,
            AppShortcutLogic.mergeExternalChanges(baseline, baseline, stored),
        )
    }

    @Test
    fun mergeExternalChangesAppendsExternalAddsAndDropsExternalRemovals() {
        val baseline = listOf(choice(1), choice(2), choice(3))
        // Screen: moved 3 to the front and added 4 (all unsaved).
        val current = listOf(choice(3), choice(1), choice(2), choice(4))
        // Outside: removed 2, added 5 at the end.
        val stored = listOf(choice(1), choice(3), choice(5))
        assertEquals(
            listOf(choice(3), choice(1), choice(4), choice(5)),
            AppShortcutLogic.mergeExternalChanges(baseline, current, stored),
        )
    }

    @Test
    fun mergeExternalChangesKeepsScreenPositionWhenBothAddedSameApp() {
        val baseline = listOf(choice(1))
        val current = listOf(choice(1), choice(2))
        val stored = listOf(choice(1), choice(2), choice(3))
        // 2 was added on both sides: it stays where the screen put it,
        // and only the purely external addition (3) appends.
        assertEquals(
            listOf(choice(1), choice(2), choice(3)),
            AppShortcutLogic.mergeExternalChanges(baseline, current, stored),
        )
    }
}
