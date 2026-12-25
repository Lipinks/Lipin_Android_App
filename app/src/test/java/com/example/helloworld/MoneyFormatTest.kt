package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyFormatTest {
    @Test
    fun groupsTheIndianWay() {
        assertEquals("₹0", formatMoney(0.0))
        assertEquals("₹999", formatMoney(999.0))
        assertEquals("₹1,000", formatMoney(1_000.0))
        assertEquals("₹85,000", formatMoney(85_000.0))
        assertEquals("₹1,00,000", formatMoney(1_00_000.0))
        assertEquals("₹12,34,567", formatMoney(12_34_567.0))
        assertEquals("₹1,23,45,678", formatMoney(1_23_45_678.0))
    }

    @Test
    fun showsPaiseOnlyWhenThereAreSome() {
        assertEquals("₹45.50", formatMoney(45.5))
        assertEquals("₹45.05", formatMoney(45.05))
        assertEquals("₹46", formatMoney(45.999))
        assertEquals("-₹1,250.75", formatMoney(-1_250.75))
    }
}
