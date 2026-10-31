package com.dulink.core.ota

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OtaResumeStoreTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun persistsAcrossInstancesAndSeparatesFileEndpointAndOptions() = runBlocking {
        val dir = temp.newFolder()
        fun session(store: OtaResumeStore, address: String = "AA", sha: String = "sha", ears: BesEarMode = BesEarMode.DEFAULT) = store.session(address, "SPP", "uuid", BesMode.BES_V2, sha, BesOptions(ears = ears))
        val first = session(OtaResumeStore(dir))
        first.save(OtaCheckpoint(List(32) { it + 1 }, 1004, 32768))
        val second = session(OtaResumeStore(dir))
        assertEquals(32768, second.load()!!.confirmed)
        assertNull(session(OtaResumeStore(dir), sha = "different").load())
        assertNull(session(OtaResumeStore(dir), address = "BB").load())
        assertNull(session(OtaResumeStore(dir), ears = BesEarMode.SINGLE).load())
        second.clear(); assertNull(first.load())
    }
}
