package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clothes form, and how each detail reads from and writes to its cell. */
class ClothesDraftTest {

    private val shirt = Garment("a", "a.webp", GarmentKind.SHIRT, "Blue checked - Lucido", details = mapOf(Detail.BRAND to "Lucido", Detail.CONDITION to "Fading"))
    private val pant = Garment("b", "b.webp", GarmentKind.PANT, "Black - Gman", details = mapOf(Detail.BRAND to "Gman", Detail.MATERIAL to "Hybrid"))
    private val pant2 = Garment("c", "", GarmentKind.PANT, "Brown - Steelers", details = mapOf(Detail.MATERIAL to "Cotton"))

    @Test
    fun cellsReadAndWrite() {
        assertEquals("2026-07-26", Detail.PURCHASED.fromCell(46229))
        assertEquals(46229L, Detail.PURCHASED.toCell("2026-07-26"))
        assertEquals("2026-07-26", Detail.PURCHASED.fromCell("26/07/2026"))
        assertEquals("2026-07-26", Detail.PURCHASED.fromCell("26 July 2026"))
        assertEquals("Diwali", Detail.PURCHASED.fromCell(" Diwali "))
        assertEquals("Diwali", Detail.PURCHASED.toCell("Diwali"))
        assertEquals("40", Detail.SIZE.fromCell(40.0))
        assertEquals("38.5", Detail.SIZE.fromCell(38.5))
        assertEquals(40L, Detail.SIZE.toCell("40"))
        assertEquals("", Detail.SIZE.toCell(""))
        assertEquals("L", Detail.SIZE_LETTER.fromCell("L "))
        assertEquals("", Detail.BRAND.fromCell(null))
        assertEquals(Detail.NO, Detail.IN_QUEUE.fromCell(false))
        assertEquals("", Detail.IN_QUEUE.fromCell("Yes"))
    }

    @Test
    fun aNewNameFollowsTheDetailsUntilYouTypeOne() {
        var draft = ClothesDraft().with(Detail.COLOR, "Blue")
        assertEquals("Blue", draft.shownName)
        draft = draft.with(Detail.PATTERN, "Checked").with(Detail.BRAND, "Lucido")
        assertEquals("Blue checked - Lucido", draft.shownName)
        draft = draft.copy(name = "My blue one").with(Detail.BRAND, "HM")
        assertEquals("My blue one", draft.shownName)
        assertEquals("", draft.copy(name = "").shownName)
    }

    @Test
    fun whatCantBeSaved() {
        val all = listOf(shirt, pant)
        assertNotNull(ClothesDraft(name = "Red").problem(all)) // what is it?
        assertNotNull(ClothesDraft(kind = GarmentKind.SHIRT).problem(all)) // no name
        assertNotNull(ClothesDraft(kind = GarmentKind.SHIRT, name = "=A1").problem(all))
        assertNotNull(ClothesDraft(kind = GarmentKind.SHIRT, name = "blue CHECKED - lucido ").problem(all)) // already there
        assertNull(ClothesDraft(kind = GarmentKind.T_SHIRT, name = "Blue checked - Lucido").problem(all))
        assertNull(ClothesDraft(shirt).problem(all))
    }

    @Test
    fun onlyRealChangesCount() {
        val draft = ClothesDraft(shirt)
        assertFalse(draft.isDirty)
        assertFalse(draft.with(Detail.BRAND, "Lucido ").isDirty)
        assertTrue(draft.copy(photo = "new.webp").isDirty)
        val changed = draft.with(Detail.CONDITION, "").with(Detail.SIZE, "40")
        assertEquals(mapOf(Detail.SIZE to "40", Detail.CONDITION to ""), changed.changedDetails)
        assertFalse(ClothesDraft().isDirty)
    }

    @Test
    fun suggestionsStartWithTheSameKind() {
        val all = listOf(shirt, pant, pant2, pant2.copy(id = "d"))
        assertEquals(listOf("Lucido", "Gman"), DetailSuggestions.of(all, GarmentKind.SHIRT, Detail.BRAND))
        assertEquals(listOf("Full", "Half"), DetailSuggestions.of(all, GarmentKind.SHIRT, Detail.SLEEVE))
    }

    @Test
    fun patternMaterialAndConditionArentTakenFromOtherClothes() {
        val worn = shirt.copy(details = mapOf(Detail.PATTERN to "Checked", Detail.MATERIAL to "Cotton", Detail.CONDITION to "A bit large"))
        assertEquals(emptyList<String>(), DetailSuggestions.of(listOf(worn), GarmentKind.SHIRT, Detail.PATTERN))
        assertEquals(emptyList<String>(), DetailSuggestions.of(listOf(worn), GarmentKind.SHIRT, Detail.MATERIAL))
        assertEquals(listOf("New", "Good", "Fading", "Worn out"), DetailSuggestions.of(listOf(worn), GarmentKind.SHIRT, Detail.CONDITION))
    }
}
