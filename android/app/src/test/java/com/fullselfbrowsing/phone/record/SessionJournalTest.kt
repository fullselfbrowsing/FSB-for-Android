package com.fullselfbrowsing.phone.record

import com.fullselfbrowsing.phone.safety.Effect
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SessionJournalTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun newRowsAreUnsignedAndCarryOnlySanitizedSteps() {
        val file = File(tmp.root, "sessions")
        val journal = SessionJournal(file) { 100L }
        journal.record("com.android.settings", "click", Effect.Ordinary, null)
        journal.record("com.whatsapp", "click", Effect.Send, null)
        journal.finish("completed")
        val saved = JSONArray(file.readText()).getJSONObject(0)
        assertEquals(setOf("manifest"), saved.keys().asSequence().toSet())
        val manifest = saved.getJSONObject("manifest")
        assertEquals("fsb-phone-session/v1", manifest.getString("kind"))
        val steps = manifest.getJSONArray("steps")
        for (index in 0 until steps.length()) {
            assertEquals(setOf("package", "kind", "summary"), steps.getJSONObject(index).keys().asSequence().toSet())
        }
        val reloaded = SessionJournal(file)
        val id = reloaded.list(5).single()["sessionId"] as String
        assertEquals(listOf(
            "<<untrusted-content>>Tapped control<</untrusted-content>>",
            "<<untrusted-content>>Tapped Send<</untrusted-content>>",
        ), reloaded.logs(id, 10)?.map { it["text"] })
        assertEquals(2, reloaded.list(5).single()["actionCount"])
    }

    @Test fun privateOperationsKeepTheirGenericWording() {
        val journal = SessionJournal(File(tmp.root, "sessions"))
        for (tool in listOf("fill_credential", "use_payment_method", "invoke_capability")) {
            journal.record("com.example.notes", tool, Effect.Unsure, null)
        }
        journal.record("com.example.notes", "type_text", Effect.Ordinary, null)
        journal.record("com.example.notes", "navigate", Effect.Ordinary, "com.example.maps")
        journal.finish("partial")
        val id = journal.list(1).single()["sessionId"] as String
        assertEquals(
            listOf("Filled saved login", "Filled saved payment method", "Invoked approved app capability", "Entered text", "Opened app"),
            journal.logs(id, 10)?.map {
                it["text"].toString().removePrefix("<<untrusted-content>>").removeSuffix("<</untrusted-content>>")
            },
        )
    }

    @Test fun rowsWrittenBeforePlaybackStillLoadWithoutTheirReplayFields() {
        val file = File(tmp.root, "sessions")
        val step = JSONObject().put("package", "com.android.settings").put("kind", "tap")
            .put("summary", "<<untrusted-content>>Tapped control<</untrusted-content>>")
            .put("replay", JSONObject().put("availability", "approval-once"))
            .put("resourceId", "android:id/title")
        val manifest = JSONObject().put("kind", "fsb-lattice-replay/v1").put("version", 1)
            .put("sessionId", "6f1c2a34-5b6d-4e7f-8a9b-0c1d2e3f4a5b").put("recordedAt", 42L)
            .put("outcome", JSONObject().put("status", "completed")).put("steps", JSONArray().put(step))
        file.writeText(JSONArray().put(JSONObject().put("manifest", manifest).put("signedPayload", "payload")
            .put("signature", "sig").put("publicKey", "key").put("signerKid", "kid").put("manifestHash", "hash")).toString())
        val journal = SessionJournal(file)
        val row = journal.summaries().single()
        assertEquals("6f1c2a34-5b6d-4e7f-8a9b-0c1d2e3f4a5b", row.id)
        assertEquals("completed", row.status)
        assertEquals(1, row.actionCount)
        assertEquals("com.android.settings", row.packageName)
        assertEquals(1, journal.logs(row.id, 10)?.size)
        val detail = journal.detail(row.id)!!
        val steps = detail["steps"] as List<*>
        assertEquals(setOf("package", "kind", "summary"), (steps.single() as Map<*, *>).keys)
        assertFalse(detail.toString().contains("approval-once"))
        assertFalse(detail.toString().contains("android:id/title"))
        assertFalse(detail.containsKey("signature"))
    }

    @Test fun theSessionIdIsKnownBeforeTheFirstStepAndIsTheSavedRowsId() {
        val journal = SessionJournal(File(tmp.root, "sessions"))
        val id = journal.session()
        assertTrue(Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}").matches(id))
        assertEquals(id, journal.session())
        val step = journal.record("com.android.settings", "click", Effect.Ordinary, null)
        assertEquals(SessionStep("com.android.settings", "tap", "Tapped control"), step)
        assertNull(journal.record("not a package", "click", Effect.Ordinary, null))
        assertNull(journal.finish("not-ready"))
        assertEquals(id, journal.session())
        assertEquals(id, journal.finish("completed"))
        assertEquals(setOf(id), journal.ids())
        assertNotEquals(id, journal.session())
    }

    @Test fun aSessionThatLeftNoRowStillRetiresItsId() {
        val journal = SessionJournal(File(tmp.root, "sessions"))
        val first = journal.session()
        assertNull(journal.finish("failed"))
        val second = journal.session()
        assertNotEquals(first, second)
        assertTrue(journal.ids().isEmpty())
    }

    @Test fun aFullJournalStillDescribesTheStepForTheRecording() {
        val journal = SessionJournal(File(tmp.root, "sessions"))
        repeat(45) { assertNotNull(journal.record("com.android.settings", "click", Effect.Ordinary, null)) }
        val id = journal.finish("completed")!!
        assertEquals(40, journal.list(1).single()["actionCount"])
        assertTrue(journal.logs(id, 100)!!.last()["text"].toString().contains("More actions followed"))
    }

    @Test fun deleteRemovesOneRowAndSurvivesAReload() {
        val file = File(tmp.root, "sessions")
        val journal = SessionJournal(file)
        journal.record("com.android.settings", "click", Effect.Ordinary, null)
        val first = journal.finish("completed")!!
        journal.record("com.android.settings", "back", Effect.Ordinary, null)
        val second = journal.finish("partial")!!
        assertTrue(journal.delete(first))
        assertFalse(journal.delete(first))
        assertEquals(setOf(second), SessionJournal(file).ids())
    }

    @Test fun readToolsReportWhetherASessionCanBeWatchedAndNeverItsContent() {
        val journal = SessionJournal(File(tmp.root, "sessions"))
        journal.record("com.android.settings", "click", Effect.Ordinary, null)
        val id = journal.finish("completed")!!
        val tools = RecordingTools(journal, com.fullselfbrowsing.phone.safety.ConfirmationGate(), { false }) {
            RecordingStats(it == id, 3, 4_096).wire()
        }
        val listed = tools.handle("""{"id":"1","type":"mcp:list-sessions","payload":{}}""")!!
        val row = (listed.payload["sessions"] as List<*>).single() as Map<*, *>
        assertEquals(mapOf("available" to true, "stills" to 3, "bytes" to 4_096L), row["recording"])
        val detail = tools.handle("""{"id":"2","type":"mcp:get-session","payload":{"sessionId":"$id"}}""")!!
        val session = detail.payload["session"] as Map<*, *>
        assertEquals(mapOf("available" to true, "stills" to 3, "bytes" to 4_096L), session["recording"])
        assertNull(tools.handle("""{"id":"3","type":"mcp:replay-session","payload":{"sessionId":"$id"}}"""))
        assertNull(tools.handle("""{"id":"4","type":"mcp:get-session-replay","payload":{"sessionId":"$id"}}"""))
    }

    @Test fun anUnreadableFileIsAnEmptyJournal() {
        val file = File(tmp.root, "sessions")
        file.writeText("not json")
        val journal = SessionJournal(file)
        assertTrue(journal.summaries().isEmpty())
        assertNull(journal.detail("missing"))
        assertNull(journal.logs("missing", 5))
    }
}
