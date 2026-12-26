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
}
