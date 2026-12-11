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

internal data class ReplayStep(
    val packageName: String,
    val kind: String,
    val summary: String,
    val resourceId: String? = null,
) {
    val automatic: Boolean get() = kind == "launch" || kind == "tap" || kind == "back"

    fun document(): JSONObject = JSONObject()
        .put("package", packageName)
        .put("kind", kind)
        .put("summary", DataMark.wrap(summary))
        .put("replay", JSONObject().put("availability", if (automatic) "approval-once" else "needs-input"))
        .apply { resourceId?.let { put("resourceId", it) } }
}

internal data class RecordedSessionSummary(
    val id: String, val recordedAt: Long, val status: String?, val packageName: String, val actionCount: Int?,
)

internal class ReplayJournal(
    private val file: File,
    private val seal: ReplaySeal,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var records = read()
    private val active = ArrayList<ReplayStep>()

    @Synchronized
    fun record(pkg: String, tool: String, resourceId: String?, effect: Effect, launchPackage: String?) {
        if (!PackageMemory.packagePattern.matches(pkg) || active.size >= MAX_STEPS) return
        if (active.size == MAX_STEPS - 1) {
            active.add(ReplayStep(pkg, "manual", "Additional activity needs review"))
            return
        }
        val resource = resourceId?.takeIf { stableResource.matches(it) }
        val step = when {
            tool == "fill_credential" -> ReplayStep(pkg, "manual", "Filled saved login")
            tool == "use_payment_method" -> ReplayStep(pkg, "manual", "Filled saved payment method")
            tool == "invoke_capability" -> ReplayStep(pkg, "manual", "Invoked approved app capability")
            effect == Effect.Send -> ReplayStep(pkg, "manual", "Tapped Send")
            messaging(pkg) -> ReplayStep(pkg, "manual",
                if (tool == "click") "Opened or changed a chat view" else "Interacted with a chat")
            effect != Effect.Ordinary -> ReplayStep(pkg, "manual", "Performed an action requiring approval")
            tool in textTools -> ReplayStep(pkg, "manual", "Entered text")
            tool == "navigate" && launchPackage != null && PackageMemory.packagePattern.matches(launchPackage) ->
                ReplayStep(launchPackage, "launch", "Opened app")
            tool == "click" && resource != null -> ReplayStep(pkg, "tap", "Tapped control", resource)
            tool == "back" || tool == "go_back" -> ReplayStep(pkg, "back", "Went back")
            else -> ReplayStep(pkg, "manual", "Interacted with the app")
        }
        active.add(step)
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
        val sealed = seal.sign(manifest)
        val saved = JSONObject().put("manifest", manifest).apply {
            if (sealed != null) {
                put("signedPayload", sealed.payload)
                put("signature", sealed.signature)
                put("publicKey", sealed.publicKey)
                put("signerKid", sealed.signerKid)
                put("manifestHash", sealed.hash)
            }
        }
        val next = (records + saved).takeLast(MAX_SESSIONS)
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

    @Synchronized
    fun detail(id: String): Map<String, Any?>? = find(id)?.optJSONObject("manifest")?.toWireMap()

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

    @Synchronized
    fun signed(id: String): SignedSession? {
        val record = find(id) ?: return null
        val manifest = record.optJSONObject("manifest") ?: return null
        val payload = record.optString("signedPayload")
        val signature = record.optString("signature")
        val hash = record.optString("manifestHash")
        if (!seal.verify(manifest, payload, signature, hash, record.optString("publicKey"), record.optString("signerKid"))) {
            return null
        }
        val steps = manifest.optJSONArray("steps").objects().map { step ->
            ReplayStep(
                step.getString("package"), step.getString("kind"), step.getString("summary"),
                step.optString("resourceId").ifBlank { null },
            )
        }
        return SignedSession(id, hash, steps, record.toWireMap() + mapOf(
            "signatureAlgorithm" to "SHA256withECDSA",
            "integrity" to "verified",
        ))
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
        const val KIND = "fsb-lattice-replay/v1"
        private const val MAX_SESSIONS = 30
        private const val MAX_STEPS = 40
        private const val MAX_BYTES = 3_000_000L
        private val stableResource = Regex("[A-Za-z0-9_.]{1,160}:id/[A-Za-z_][A-Za-z0-9_]{0,99}")
        private val textTools = setOf("type", "type_text", "cdpInsertText", "clearInput", "insert_text")
        private val chatPackages = setOf("com.whatsapp", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.slack", "com.discord")

        private fun messaging(pkg: String): Boolean =
            pkg.lowercase() in chatPackages || pkg.contains("messaging") || pkg.endsWith(".mms")
    }
}

internal data class SignedSession(
    val id: String,
    val hash: String,
    val steps: List<ReplayStep>,
    val wire: Map<String, Any?>,
)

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
