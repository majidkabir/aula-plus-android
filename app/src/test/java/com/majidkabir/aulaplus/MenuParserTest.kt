package com.majidkabir.aulaplus

import com.majidkabir.aulaplus.data.FoodPhotos
import com.majidkabir.aulaplus.data.MenuParser
import com.majidkabir.aulaplus.data.WeekMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The institution's real menu PDFs (weeks 50 and 51), as text. */
class MenuParserTest {
    private fun text(name: String) = javaClass.classLoader!!.getResource("$name.txt")!!.readText()

    @Test fun week51() {
        val m = MenuParser.parse(text("menu-uge51"))!!
        assertEquals(51, m.week)
        assertEquals(listOf(1, 2, 3, 4, 5), m.days.map { it.weekday })
        assertEquals("Korte spaghettier med græskar/peberfrugt sauce", m.days[0].lunch)
        assertEquals("Hertil brændt grønkålspesto og revet parmesan", m.days[0].lunchExtra)
        assertEquals("Knækbrød med smør, ost og frugt", m.days[0].afternoon)
        assertEquals("Chili con bønne med bulgur og cremefraiche", m.days[1].lunch)
        assertEquals("Tærte med spinat og laks med gulerodsråkost på siden", m.days[3].lunch)
        assertEquals("Rugbrød med æggesalat og frugt", m.days[4].afternoon)
    }

    @Test fun week50() {
        val m = MenuParser.parse(text("menu-uge50"))!!
        assertEquals(50, m.week)
        assertEquals("Snemandsnæsesuppe (Gulerodssuppe)", m.days[4].lunch)
        assertEquals("Med græskarkerner, yoghurt og brød", m.days[4].lunchExtra)
        assertEquals("Rugbrød med figenpålæg og frugt", m.days[4].afternoon)
    }

    @Test fun notAMenu() { assertNull(MenuParser.parse("Referat fra bestyrelsesmødet. Mandag talte vi om budgettet.")) }

    @Test fun weekDates() {
        assertEquals(2027, MenuParser.year(1, LocalDate.of(2026, 12, 30)))
        assertEquals(LocalDate.of(2026, 12, 14), WeekMenu(2026, 51, emptyList(), 1, "", "").date(1))
        assertNotNull(MenuParser.year(51, LocalDate.of(2026, 12, 11)))
    }

    @Test fun photoQueries() {
        assertEquals(listOf("spaghetti pumpkin", "spaghetti", "korte spaghettier"),
            FoodPhotos.queries("Short spaghetti with pumpkin/pepper sauce", "Korte spaghettier med græskar"))
        assertEquals("carrot soup", FoodPhotos.queries("Snowman nose soup (carrot soup)", "Snemandsnæsesuppe (Gulerodssuppe)").first())
        assertEquals(listOf("chicken celery coconut curry", "chicken curry"),
            FoodPhotos.queries("Chicken and celery in coconut curry with rice", "Kylling og selleri").take(2))
        assertEquals(true, FoodPhotos.relevant("File:Spaghetti with tuna and pumpkin.jpg", "short spaghetti"))
        assertEquals(false, FoodPhotos.relevant("File:Shakshuka in a bowl.jpg", "chili con beans"))
        assertEquals(false, FoodPhotos.relevant("File:Coffee beans.jpg", "chili con beans"))
    }
}
