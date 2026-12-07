package org.vera20k

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A launcher shortcut owns the three independent choices used by one game launch. */
internal data class DeploymentProfile(
    val id: String,
    val name: String,
    val modName: String?,
    val iniProfile: String,
    val aresMode: String,
    val pinned: Boolean,
    val artworkUri: String? = null,
    val description: String = "",
    val artworkShape: String = "auto",
    val artworkSource: String = "",
)

internal object DeploymentProfiles {
    private const val PREFS = "ironharbor_deployments"
    private const val KEY = "profiles"
    private const val ACTIVE = "active"

    fun load(context: Context): List<DeploymentProfile> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val rows = JSONArray(raw)
            buildList {
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    val ini = row.optString("ini", "yr").takeIf { it in setOf("yr", "ra2", "mo", "auto", "custom") } ?: "yr"
                    val ares = row.optString("ares", "Auto").takeIf { it in setOf("Auto", "On", "Off") } ?: "Auto"
                    val shape = row.optString("shape", "auto")
                        .takeIf { it in setOf("auto", "square", "circle") } ?: "auto"
                    add(DeploymentProfile(
                        row.optString("id").ifBlank { UUID.randomUUID().toString() },
                        row.optString("name").ifBlank { "Deployment ${i + 1}" }.take(48),
                        row.optString("mod").takeIf { it.isNotBlank() && it != "null" },
                        ini,
                        ares,
                        row.optBoolean("pinned", false),
                        row.optString("artwork").takeIf { it.isNotBlank() && it != "null" },
                        row.optString("description", "").take(240),
                        shape,
                        row.optString("artworkSource", "").take(96),
                    ))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, profiles: List<DeploymentProfile>) {
        val rows = JSONArray()
        profiles.forEach { profile ->
            rows.put(JSONObject().apply {
                put("id", profile.id)
                put("name", profile.name.take(48))
                put("mod", profile.modName)
                put("ini", profile.iniProfile)
                put("ares", profile.aresMode)
                put("pinned", profile.pinned)
                put("artwork", profile.artworkUri)
                put("description", profile.description)
                put("shape", profile.artworkShape)
                put("artworkSource", profile.artworkSource)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, rows.toString()).apply()
    }

    fun activeId(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACTIVE, null)

    fun setActive(context: Context, id: String?) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (id == null) edit.remove(ACTIVE) else edit.putString(ACTIVE, id)
        edit.apply()
    }
}
