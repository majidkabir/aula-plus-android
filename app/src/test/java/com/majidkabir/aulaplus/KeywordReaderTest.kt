package com.majidkabir.aulaplus

import com.majidkabir.aulaplus.data.KeywordReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class KeywordReaderTest {
    private val friday = LocalDate.of(2026, 11, 13)

    @Test fun findsThingsToBringWithDay() {
        val found = KeywordReader.read("Kære forældre. Vi har haft en dejlig uge. Husk gummistøvler og regntøj på mandag!", friday)
        assertEquals(1, found.size)
        assertEquals("Gummistøvler og regntøj på mandag", found[0].title)
        assertEquals(LocalDate.of(2026, 11, 16), found[0].due)
    }

    @Test fun readsDates() {
        assertEquals(LocalDate.of(2026, 11, 20), KeywordReader.date("tilmelding senest d. 20/11", friday))
        assertEquals(LocalDate.of(2026, 12, 3), KeywordReader.date("betal senest 3. december", friday))
        assertEquals(LocalDate.of(2026, 11, 14), KeywordReader.date("hent i morgen kl 14", friday))
        assertEquals(LocalDate.of(2027, 1, 5), KeywordReader.date("svar senest 5/1", friday))
    }

    @Test fun ignoresPlainNews() {
        assertTrue(KeywordReader.read("I dag har vi bagt boller. Børnene hyggede sig i sandkassen.", friday).isEmpty())
    }

    @Test fun requests() {
        listOf("Husk gummistøvler på mandag", "Medbring madpakke fredag", "I skal huske at tilmelde jeres barn senest 20/11",
            "Børnene skal have regntøj med i morgen", "Tilmelding til julefrokost senest fredag",
            "Svar gerne på invitationen inden torsdag", "Vi beder jer udfylde skemaet", "Forældre bedes hente kl. 14 på fredag",
            "Vuggestuen holder lukket fredag 23/12", "Så husk navn i tøjet!", "Vi har brug for at I medbringer skiftetøj",
        ).forEach { assertTrue(it, KeywordReader.isRequest(it)) }
    }

    @Test fun notRequests() {
        listOf("I dag har vi bagt boller", "Børnene havde en dejlig dag i skoven", "Vi skal på tur til zoo på fredag",
            "Tak for en dejlig uge", "Kan I huske at give besked?", "Hvis I har spørgsmål, så skriv endelig",
            "Vi holder lukket i weekenden som altid", "Vi har lavet pandekager og hygget", "Rigtig god weekend til jer alle",
            "Der er forældremøde i næste uge", "Børnene skal i skoven på tirsdag", "Vi har talt om farver og former",
        ).forEach { assertTrue(it, !KeywordReader.isRequest(it)) }
    }

    @Test fun splitKeepsDatesAndTimes() {
        assertEquals(listOf("Hej alle.", "Husk tilmelding senest d. 20. november kl. 12 i hallen.", "Tak!"),
            KeywordReader.sentences("Hej alle. Husk tilmelding senest d. 20. november kl. 12 i hallen. Tak!"))
    }

    @Test fun newsletterGivesOnlyTheRealTask() {
        val text = "Kære forældre. Sikke en uge! Vi har været i skoven og lavet bål. Børnene var så seje.\n" +
            "Næste uge skal vi bage julesmåkager. Husk at tilmelde jer julefesten senest fredag.\nGod weekend!"
        val found = KeywordReader.read(text, friday)
        assertEquals(1, found.size)
        assertEquals("Tilmelde jer julefesten senest fredag", found.first().title)
    }
}
