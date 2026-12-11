package com.fullselfbrowsing.phone.record

import com.fullselfbrowsing.phone.safety.Effect
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.KeyPairGenerator

class ReplayJournalTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    private val seal = ReplaySeal({ key }, { key.public })

    @Test fun signedManifestContainsSafeStepsAndRedactsConversationFields() {
        val file = File(tmp.root, "sessions")
        val journal = ReplayJournal(file, seal) { 100L }
        journal.record("com.android.settings", "click", "android:id/title", Effect.Ordinary, null)
        journal.record("com.whatsapp", "click", "com.whatsapp:id/private_message", Effect.Send, null)
        journal.finish("completed")
        val reloaded = ReplayJournal(file, seal)
        val id = reloaded.list(5).single()["sessionId"] as String
        val record = reloaded.signed(id)!!
        val steps = record.steps
        assertEquals(listOf("tap", "manual"), steps.map { it.kind })
        assertEquals(listOf("android:id/title", null), steps.map { it.resourceId })
        assertEquals("<<untrusted-content>>Tapped Send<</untrusted-content>>", steps.last().summary)
        assertFalse(file.readText().contains("private_message"))
        assertEquals("verified", record.wire["integrity"])
        assertEquals(2, reloaded.logs(id, 10)?.size)
    }

    @Test fun privateOperationsAreRecordedAsManualBarriersBeforeSubsequentTaps() {
        val journal = ReplayJournal(File(tmp.root, "sessions"), seal)
        for (tool in listOf("fill_credential", "use_payment_method", "invoke_capability")) {
            journal.record("com.example.notes", tool, null, Effect.Unsure, null)
        }
        journal.record("com.example.notes", "click", "android:id/title", Effect.Ordinary, null)
        journal.finish("completed")
        val session = journal.signed(journal.list(1).single()["sessionId"] as String)!!
        assertEquals(listOf(false, false, false, true), session.steps.map { it.automatic })
    }

    @Test fun rejectsModifiedManifestAndUntrustedSigner() {
        val file = File(tmp.root, "sessions")
        val journal = ReplayJournal(file, seal)
        journal.record("com.android.settings", "back", null, Effect.Ordinary, null)
        journal.finish("completed")
        val id = journal.list(5).single()["sessionId"] as String
        assertNotNull(journal.signed(id))
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        assertNull(ReplayJournal(file, ReplaySeal({ other }, { other.public })).signed(id))
        val json = JSONArray(file.readText())
        json.getJSONObject(0).getJSONObject("manifest").getJSONArray("steps").getJSONObject(0).put("kind", "tap")
        file.writeText(json.toString())
        assertNull(ReplayJournal(file, seal).signed(id))
    }
}
