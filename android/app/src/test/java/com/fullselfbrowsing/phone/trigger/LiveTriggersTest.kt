package com.fullselfbrowsing.phone.trigger

import com.fullselfbrowsing.phone.project.RefTable
import com.fullselfbrowsing.phone.project.UiNode
import com.fullselfbrowsing.phone.safety.TypedSecrets
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveTriggersTest {
    @Test fun watchesMatchedForegroundResourceAndKeepsValuesLocal() {
        val refTable = RefTable()
        val initial = node("queued")
        val ref = refTable.assign(initial)
        val secrets = TypedSecrets().apply { rememberVaultValue("ready-only-for-the-device") }
        val watches = LiveTriggers(refTable, secrets)
        val arm = request("order", ref, """{"kind":"contains","value":"ready"}""")
        assertTrue(watches.arm(PKG, listOf(initial), arm).success)
        watches.onContentChanged("com.another.app", listOf(node("ready")))
        watches.onContentChanged(PKG, listOf(node("ready", password = true)))
        watches.onContentChanged(PKG, listOf(node("Note: ready-only-for-the-device")))
        assertEquals("armed", watches.status("order").payload["status"])
        watches.onContentChanged(PKG, listOf(node("ready")))
        val result = watches.status("order").payload
        assertEquals("fired", result["status"])
        assertEquals(1, result["fire_count"])
        assertFalse(result.toString().contains("queued"))
        assertFalse(result.toString().contains("ready"))
    }

    @Test fun expiresAndStopsWithoutPolling() {
        var time = 1_000L
        val watches = LiveTriggers(RefTable(), TypedSecrets()) { time }
        val arm = request("order", ID, """{"kind":"changed"}""").put("timeout_ms", 10)
        assertTrue(watches.arm(PKG, listOf(node("queued")), arm).success)
        time += 10
        assertEquals("timed_out", watches.status("order").payload["status"])
        assertEquals(emptyList<Any>(), watches.list(JSONObject()).payload["triggers"])
        assertTrue(watches.arm(PKG, listOf(node("queued")), arm.put("trigger_id", "new")).success)
        assertEquals("stopped", watches.stop("new").payload["status"])
    }

    @Test fun validatesModeAndEvaluatesCompoundAndNumericRules() {
        val watches = LiveTriggers(RefTable(), TypedSecrets())
        val arm = request("order", ID, """{"kind":"changed"}""").put("watch", "refresh-poll")
        assertEquals("watch_not_supported", watches.arm(PKG, listOf(node("queued")), arm).errorCode)
        val condition = TriggerCondition.parse(JSONObject("""{
            "combinator":"AND",
            "conditions":[
              {"kind":"delta_percent","percent":10},
              {"kind":"threshold","operator":">=","target":"111,50","locale":"de-DE"}
            ]
        }"""))!!
        assertEquals(true, condition.evaluate("100,00", "112,50"))
        assertEquals(false, condition.evaluate("100,00", "110,00"))
        assertNull(condition.evaluate("0", "112,50"))
        assertNull(TriggerCondition.parse(JSONObject().put("kind", "regex").put("pattern", "(a)\\1")))
    }

    private fun request(id: String, selector: String, condition: String) =
        JSONObject().put("trigger_id", id).put("selector", selector).put("condition", JSONObject(condition))

    private fun node(text: String, password: Boolean = false) = UiNode(
        packageName = PKG, resourceId = ID, className = "TextView", text = text, password = password,
    )

    companion object {
        private const val PKG = "com.example.shop"
        private const val ID = "$PKG:id/order"
    }
}
