package dev.hermeskotlin.designsystem.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReplyTableSortTest {
    private fun sorted(column: List<String>, descending: Boolean = false): List<String> {
        val body = column.map { listOf(it) }
        return ReplyTableSorting.order(body, ReplyTableSortOrder(0, descending)).map { column[it] }
    }

    @Test
    fun tapsCycleAscendingDescendingAndBack() {
        val first = ReplyTableSortOrder.next(null, 2)
        assertEquals(ReplyTableSortOrder(2, false), first)
        val second = ReplyTableSortOrder.next(first, 2)
        assertEquals(ReplyTableSortOrder(2, true), second)
        assertNull(ReplyTableSortOrder.next(second, 2))
        assertEquals(ReplyTableSortOrder(0, false), ReplyTableSortOrder.next(second, 0), "another column starts ascending")
    }

    @Test
    fun numbersSortByValueWithCurrencyCommasAndUnits() {
        assertEquals(listOf("€9", "€139", "€1,205.50"), sorted(listOf("€139", "€1,205.50", "€9")))
        assertEquals(listOf("-3 °C", "2 °C", "12 °C"), sorted(listOf("12 °C", "-3 °C", "2 °C")))
        assertEquals(listOf("900k", "1.2M", "2B"), sorted(listOf("1.2M", "2B", "900k")))
        assertEquals(listOf("12%", "8%", "3%"), sorted(listOf("3%", "12%", "8%"), descending = true))
        assertEquals(listOf("4h 25m", "4h 35m", "6h 35m"), sorted(listOf("6h 35m", "4h 35m", "4h 25m")))
    }

    @Test
    fun textSortsNaturallyAndCaseFree() {
        assertEquals(listOf("apple", "Banana", "cherry"), sorted(listOf("cherry", "apple", "Banana")))
        assertEquals(listOf("Item 2", "Item 10", "Item 11"), sorted(listOf("Item 11", "Item 2", "Item 10")))
    }

    @Test
    fun aColumnWithAnyWordsSortsAsText() {
        assertEquals(listOf("9", "10", "ninety"), sorted(listOf("ninety", "10", "9")))
    }

    @Test
    fun datesSortAsTextWhichKeepsThemInOrder() {
        assertEquals(listOf("2025-12-31", "2026-01-02", "2026-11-30"), sorted(listOf("2026-11-30", "2025-12-31", "2026-01-02")))
        assertNull(ReplyTableSorting.numberOf("2026-01-02"))
    }

    @Test
    fun emptyCellsGoLastEitherWay() {
        assertEquals(listOf("1", "5", "—", ""), sorted(listOf("—", "5", "", "1")))
        assertEquals(listOf("5", "1", "—", ""), sorted(listOf("—", "5", "", "1"), descending = true))
    }

    @Test
    fun tiesKeepTheReplysOrder() {
        val body = listOf(listOf("b", "1"), listOf("a", "1"), listOf("c", "0"))
        assertEquals(listOf(2, 0, 1), ReplyTableSorting.order(body, ReplyTableSortOrder(1, false)))
    }

    @Test
    fun markdownInCellsIsReadAsItsText() {
        assertEquals("Fast plan", ReplyTableSorting.plain("**Fast** `plan`"))
        assertEquals("Docs", ReplyTableSorting.plain("[Docs](https://fixture.example/d)"))
        assertEquals(listOf("**a**", "b", "[c](https://fixture.example)"), sorted(listOf("[c](https://fixture.example)", "b", "**a**")))
    }

    @Test
    fun numbersAreReadOnlyFromTheStart() {
        assertNull(ReplyTableSorting.numberOf("abc 12"))
        assertNull(ReplyTableSorting.numberOf(".5"))
        assertEquals(1234.5, ReplyTableSorting.numberOf("$1,234.50"))
        assertEquals(-2.0, ReplyTableSorting.numberOf("−2"))
        assertEquals(3000.0, ReplyTableSorting.numberOf("3k users"))
        assertEquals(3.0, ReplyTableSorting.numberOf("3 kg"))
    }
}
