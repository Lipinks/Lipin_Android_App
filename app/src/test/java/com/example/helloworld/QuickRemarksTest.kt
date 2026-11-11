package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The quick actions under the expense form's Remarks. */
class QuickRemarksTest {

    private val defaults = listOf("Bike stand", "Mobile recharge", "Petrol")

    @Test
    fun startsWithTheThreeDefaultsAndKeepsAnEmptyListEmpty() {
        assertEquals(defaults, QuickRemarks.decode(null))
        // Deleting all three must not bring them back on the next start.
        assertEquals(emptyList<String>(), QuickRemarks.decode(QuickRemarks.encode(emptyList())))
    }

    @Test
    fun savedListComesBackTheSame() {
        val items = listOf("Tea \"special\"", "Rent – Nov", "🍕 Pizza", "Bike stand")
        assertEquals(items, QuickRemarks.decode(QuickRemarks.encode(items)))
        // An unreadable file falls back to the defaults instead of crashing.
        assertEquals(defaults, QuickRemarks.decode("not json"))
    }

    @Test
    fun addTidiesTextAndSkipsBlanksAndDuplicates() {
        assertEquals(defaults + "Tea", QuickRemarks.add(defaults, "  Tea  "))
        assertEquals(defaults + "Auto fare", QuickRemarks.add(defaults, "Auto   fare"))
        assertEquals(defaults, QuickRemarks.add(defaults, "   "))
        assertEquals(defaults, QuickRemarks.add(defaults, "petrol"))
        assertNotNull(QuickRemarks.problem(defaults, "PETROL"))
        assertNotNull(QuickRemarks.problem(defaults, ""))
        assertNull(QuickRemarks.problem(defaults, "Tea"))
    }

    @Test
    fun editKeepsThePlaceAndWorksOnDefaults() {
        assertEquals(
            listOf("Bike stand", "Jio recharge", "Petrol"),
            QuickRemarks.edit(defaults, "Mobile recharge", " Jio recharge "),
        )
        // Changing only the case of the same item is fine.
        assertEquals(listOf("Bike Stand", "Mobile recharge", "Petrol"), QuickRemarks.edit(defaults, "Bike stand", "Bike Stand"))
        assertNull(QuickRemarks.problem(defaults, "bike stand", replacing = "Bike stand"))
        // Renaming onto another item, or to nothing, changes nothing.
        assertEquals(defaults, QuickRemarks.edit(defaults, "Petrol", "Bike stand"))
        assertEquals(defaults, QuickRemarks.edit(defaults, "Petrol", " "))
    }

    @Test
    fun deleteThenUndoPutsItBackInPlace() {
        val deleted = QuickRemarks.delete(defaults, "Mobile recharge")
        assertEquals(listOf("Bike stand", "Petrol"), deleted)
        assertEquals(defaults, QuickRemarks.restore(deleted, "Mobile recharge", 1))
        // Undo after re-adding the same text doesn't make a second copy.
        assertEquals(defaults, QuickRemarks.restore(defaults, "Mobile recharge", 1))
        assertEquals(listOf("Petrol"), QuickRemarks.delete(QuickRemarks.delete(deleted, "Bike stand"), "Nope"))
    }
}
