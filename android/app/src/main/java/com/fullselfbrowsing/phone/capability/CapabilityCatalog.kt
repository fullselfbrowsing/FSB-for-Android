package com.fullselfbrowsing.phone.capability

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import com.fullselfbrowsing.phone.safety.DataMark
import com.fullselfbrowsing.phone.safety.Effect
import com.fullselfbrowsing.phone.safety.NoGoList
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

internal enum class Backing(val wireName: String) {
    Intent("intent"),
    DeepLink("deep-link"),
    Shortcut("app-shortcut"),
    Reply("remote-input"),
}

internal data class Capability(
    val slug: String,
    val service: String,
    val description: String,
    val backing: Backing,
    val parameter: String? = null,
    val shortcutId: String? = null,
    val shortcutRevision: Long? = null,
) {
    fun descriptor(): Map<String, Any> {
        val properties = parameter?.let { mapOf(it to mapOf("type" to "string")) } ?: emptyMap()
        return mapOf(
            "slug" to slug,
            "service" to service,
            "description" to DataMark.wrap(description),
            "sideEffectClass" to if (backing == Backing.Reply) "mutate" else "read",
            "status" to "ready",
            "backing" to backing.wireName,
            "params" to mapOf(
                "type" to "object",
                "properties" to properties,
                "required" to listOfNotNull(parameter),
                "additionalProperties" to false,
            ),
        )
    }

    fun parseParameter(params: JSONObject?): String? {
        if (parameter == null) return if (params == null || params.length() == 0) "" else null
        if (params?.length() != 1) return null
        val value = params.opt(parameter) as? String ?: return null
        return value.takeIf { visibleText(it, if (backing == Backing.Reply) 1_000 else 180) }
    }
}

internal data class ResolvedCapability(
    val capability: Capability,
    val identity: String,
    val effect: Effect,
    val details: String,
    val launch: () -> Unit,
)

internal class CapabilityCatalog(private val context: Context) {
    private val packages get() = context.packageManager
    private val launcher get() = context.getSystemService(LauncherApps::class.java)

    fun search(query: String, service: String?, foreground: String, reply: ReplyGrant?): List<Capability> {
        val available = staticCapabilities.filter { candidate ->
            (service == null || candidate.service == service) &&
                activity(candidate, "place") != null
        } + shortcuts(service ?: foreground) +
            listOfNotNull(reply?.takeIf { service == null || it.packageName == service }?.capability)
        val words = query.lowercase(Locale.ROOT).split(Regex("\\W+")).filter { it.isNotBlank() }.toSet()
        return available.map { item ->
            val searchable = "${item.description} ${item.slug} ${item.service}".lowercase(Locale.ROOT)
            item to (words.count { it in searchable } * 2 + if (item.service == foreground) 1 else 0)
        }.filter { (_, score) -> words.isEmpty() || score >= 2 }
            .sortedByDescending { it.second }.map { it.first }
    }

    fun describe(slug: String, reply: ReplyGrant?): Capability? {
        staticCapabilities.firstOrNull { it.slug == slug }?.let { return it }
        if (reply?.capability?.slug == slug) return reply.capability
        if (!slug.startsWith("shortcut.")) return null
        val service = slug.removePrefix("shortcut.").substringBeforeLast('.', "")
        return shortcuts(service).firstOrNull { it.slug == slug }
    }

    fun resolve(capability: Capability, parameter: String, reply: ReplyGrant?): ResolvedCapability? {
        val service = capability.service
        if (!packageNamePattern.matches(service) || NoGoList.refuses(service)) return null
        return when (capability.backing) {
            Backing.Intent, Backing.DeepLink -> {
                val intent = activity(capability, parameter) ?: return null
                val component = intent.component ?: return null
                val query = if (capability.parameter != null) "\n\nSearch: $parameter" else ""
                ResolvedCapability(
                    capability, component.flattenToString(), Effect.Unsure,
                    "${capability.description}\nApp: $service$query",
                    { context.startActivity(intent) },
                )
            }
            Backing.Shortcut -> {
                val source = launcher?.takeIf { it.hasShortcutHostPermission() } ?: return null
                val shortcutId = capability.shortcutId ?: return null
                if (capability !in shortcuts(service)) return null
                ResolvedCapability(
                    capability, "$service/$shortcutId/${capability.shortcutRevision}", Effect.Unsure,
                    "${capability.description}\nApp: $service",
                    { source.startShortcut(service, shortcutId, null, null, Process.myUserHandle()) },
                )
            }
            Backing.Reply -> {
                if (reply?.capability != capability || !reply.isValid(context)) return null
                ResolvedCapability(
                    capability, reply.id, Effect.Send,
                    "Send a reply using $service\nConversation selected in the app: ${reply.destination}\n\nMessage:\n$parameter",
                    { reply.send(context, parameter) },
                )
            }
        }
    }

    private fun activity(capability: Capability, value: String): Intent? {
        val intent = when (capability.slug) {
            "android.settings.wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "android.settings.display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "android.maps.search" -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(value)}"))
            else -> return null
        }.setPackage(capability.service).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return null
        if (activity.packageName != capability.service || !activity.exported || !activity.enabled) return null
        return intent.setComponent(ComponentName(activity.packageName, activity.name))
    }

    private fun shortcuts(service: String): List<Capability> {
        if (!packageNamePattern.matches(service) || NoGoList.refuses(service) || service == context.packageName) {
            return emptyList()
        }
        val source = launcher?.takeIf { it.hasShortcutHostPermission() } ?: return emptyList()
        val query = LauncherApps.ShortcutQuery().setPackage(service)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        val found = runCatching { source.getShortcuts(query, Process.myUserHandle()) }.getOrNull().orEmpty()
        return found.asSequence().filter { it.isEnabled && it.getPackage() == service }.take(20).map {
            val label = it.shortLabel?.toString()?.takeIf { value -> visibleText(value, 100) }
                ?: "Open an app shortcut"
            val id = UUID.nameUUIDFromBytes(it.id.toByteArray(Charsets.UTF_8))
            Capability(
                "shortcut.$service.$id", service, label, Backing.Shortcut,
                shortcutId = it.id, shortcutRevision = it.lastChangedTimestamp,
            )
        }.toList()
    }

    private companion object {
        val staticCapabilities = listOf(
            Capability("android.settings.wifi", "com.android.settings", "Open Wi-Fi settings", Backing.Intent),
            Capability("android.settings.display", "com.android.settings", "Open display and brightness settings", Backing.Intent),
            Capability("android.maps.search", "com.google.android.apps.maps", "Find a place in Google Maps", Backing.DeepLink, "query"),
        )
    }
}

internal val packageNamePattern = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")

internal fun visibleText(value: String, maxLength: Int): Boolean =
    value.isNotBlank() && value.length <= maxLength && value.none {
        it != '\n' && (Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt())
    }
