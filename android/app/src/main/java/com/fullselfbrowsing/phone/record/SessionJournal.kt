package com.fullselfbrowsing.phone.record

import com.fullselfbrowsing.phone.safety.DataMark
import com.fullselfbrowsing.phone.safety.Effect
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

internal data class SessionStep(
    val packageName: String,
    val kind: String,
    val summary: String,
) {
    fun document(): JSONObject = JSONObject()
        .put("package", packageName)
        .put("kind", kind)
        .put("summary", DataMark.wrap(summary))
}

internal data class RecordedSessionSummary(
    val id: String, val recordedAt: Long, val status: String?, val packageName: String, val actionCount: Int?,
)

/** What the agent did, as sanitized summaries. Nothing here can be executed again. */
internal class SessionJournal(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var records = read()
    private val active = ArrayList<SessionStep>()

    @Synchronized
    fun record(pkg: String, tool: String, effect: Effect, launchPackage: String?) {
        if (!PackageMemory.packagePattern.matches(pkg) || active.size >= MAX_STEPS) return
        if (active.size == MAX_STEPS - 1) {
            active.add(SessionStep(pkg, "manual", "More actions followed"))
            return
        }
        active.add(describe(pkg, tool, effect, launchPackage))
    }

    @Synchronized
    fun finish(status: String) {
        if (active.isEmpty() || status !in setOf("completed", "partial", "failed")) return
        val manifest = JSONObject()
            .put("kind", KIND)
            .put("version", 1)
            .put("provenance", "capture")
            .put("sessionId", UUID.randomUUID().toString())
            .put("recordedAt", now())
            .put("source", JSONObject().put("mode", "mcp-agent").put("device", "android"))
            .put("outcome", JSONObject().put("status", status))
            .put("steps", JSONArray(active.map { it.document() }))
        val next = (records + JSONObject().put("manifest", manifest)).takeLast(MAX_SESSIONS)
        if (persist(next)) records = next
        active.clear()
    }

    @Synchronized
    fun summaries(limit: Int = MAX_SESSIONS): List<RecordedSessionSummary> =
        records.asReversed().take(limit.coerceIn(0, MAX_SESSIONS)).mapNotNull {
            val manifest = it.optJSONObject("manifest") ?: return@mapNotNull null
            val steps = manifest.optJSONArray("steps")
            RecordedSessionSummary(manifest.optString("sessionId"), manifest.optLong("recordedAt"),
                manifest.optJSONObject("outcome")?.optString("status"),
                steps?.optJSONObject(0)?.optString("package").orEmpty(), steps?.length())
        }

    fun list(limit: Int): List<Map<String, Any?>> = summaries(limit).map {
        mapOf("sessionId" to it.id, "recordedAt" to it.recordedAt, "status" to it.status, "actionCount" to it.actionCount)
    }

    /** Rows written before playback replaced the action replay carry replay fields. They are not sent on. */
    @Synchronized
    fun detail(id: String): Map<String, Any?>? {
        val manifest = find(id)?.optJSONObject("manifest")?.toWireMap() ?: return null
        val steps = (manifest["steps"] as? List<*>)?.map { step ->
            (step as? Map<*, *>)?.filterKeys { it != "replay" && it != "resourceId" } ?: step
        }
        return manifest + ("steps" to steps)
    }

    @Synchronized
    fun logs(id: String?, limit: Int): List<Map<String, Any?>>? {
        val selected = if (id == null) records else listOf(find(id) ?: return null)
        return selected.flatMap { record ->
            val manifest = record.optJSONObject("manifest") ?: return@flatMap emptyList()
            manifest.optJSONArray("steps").objects().map { step ->
                mapOf(
                    "sessionId" to manifest.optString("sessionId"),
                    "package" to step.optString("package"),
                    "text" to step.optString("summary"),
                )
            }
        }.takeLast(limit.coerceIn(0, 200))
    }

    private fun find(id: String): JSONObject? =
        records.firstOrNull { it.optJSONObject("manifest")?.optString("sessionId") == id }

    private fun read(): List<JSONObject> {
        if (!file.isFile || file.length() > MAX_BYTES) return emptyList()
        return runCatching { JSONArray(file.readText()).objects().takeLast(MAX_SESSIONS) }.getOrDefault(emptyList())
    }

    private fun persist(next: List<JSONObject>): Boolean {
        val text = JSONArray(next).toString()
        if (text.toByteArray().size > MAX_BYTES) return false
        val temporary = File(file.parentFile, "${file.name}.new")
        return try {
            file.parentFile?.mkdirs()
            temporary.writeText(text)
            Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            true
        } catch (_: IOException) {
            temporary.delete()
            false
        }
    }

    companion object {
        const val KIND = "fsb-phone-session/v1"
        private const val MAX_SESSIONS = 30
        private const val MAX_STEPS = 40
        private const val MAX_BYTES = 3_000_000L
        private val textTools = setOf("type", "type_text", "cdpInsertText", "clearInput", "insert_text")
        private val chatPackages = setOf("com.whatsapp", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.slack", "com.discord")

        private fun messaging(pkg: String): Boolean =
            pkg.lowercase() in chatPackages || pkg.contains("messaging") || pkg.endsWith(".mms")

        /** The wording never includes what was typed or the label of what was tapped. */
        fun describe(pkg: String, tool: String, effect: Effect, launchPackage: String?): SessionStep = when {
            tool == "fill_credential" -> SessionStep(pkg, "manual", "Filled saved login")
            tool == "use_payment_method" -> SessionStep(pkg, "manual", "Filled saved payment method")
            tool == "invoke_capability" -> SessionStep(pkg, "manual", "Invoked approved app capability")
            effect == Effect.Send -> SessionStep(pkg, "manual", "Tapped Send")
            messaging(pkg) -> SessionStep(pkg, "manual",
                if (tool == "click") "Opened or changed a chat view" else "Interacted with a chat")
            effect != Effect.Ordinary -> SessionStep(pkg, "manual", "Performed an action requiring approval")
            tool in textTools -> SessionStep(pkg, "manual", "Entered text")
            tool == "navigate" && launchPackage != null && PackageMemory.packagePattern.matches(launchPackage) ->
                SessionStep(launchPackage, "launch", "Opened app")
            tool == "click" -> SessionStep(pkg, "tap", "Tapped control")
            tool == "back" || tool == "go_back" -> SessionStep(pkg, "back", "Went back")
            else -> SessionStep(pkg, "manual", "Interacted with the app")
        }
    }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

private fun JSONObject.toWireMap(): Map<String, Any?> =
    keys().asSequence().associateWith { key -> toWireValue(opt(key)) }

private fun toWireValue(value: Any?): Any? = when (value) {
    null, JSONObject.NULL -> null
    is JSONObject -> value.toWireMap()
    is JSONArray -> (0 until value.length()).map { toWireValue(value.opt(it)) }
    else -> value
}
