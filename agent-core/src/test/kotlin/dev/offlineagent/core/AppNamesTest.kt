package dev.offlineagent.core

import dev.offlineagent.core.planner.AppNames
import dev.offlineagent.core.planner.InstalledApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppNamesTest {
    private val notes = InstalledApp("dev.sample.notes", "Pocket Notes")
    private val mail = InstalledApp("dev.sample.mail", "Mail")
    private val choices = listOf(notes, mail)

    @Test fun appNamesAreMatchedInOrdinaryRequests() {
        assertEquals(notes, AppNames.match("In pocket-notes, write a grocery list.", choices))
        assertNull(AppNames.match("Write a mailroom inventory", choices))
    }

    @Test fun ambiguousRequestsAreLeftForTheOwner() {
        assertNull(AppNames.match("Copy from Pocket Notes into Mail", choices))
        assertNull(AppNames.match("Write a new note", choices))
    }
}
