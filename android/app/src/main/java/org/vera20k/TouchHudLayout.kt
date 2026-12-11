package org.vera20k

/** A button position as a fraction of the usable game window. */
internal data class TouchHudPoint(val x: Float, val y: Float) {
    fun bounded(): TouchHudPoint = TouchHudPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

/** Small, version-tolerant persistence format for movable Android HUD buttons. */
internal object TouchHudLayout {
    private val compactAliases = listOf("hud", "edit", "kb", "type") + (1..10).map { "group-$it" }
    private val settingButtonIds = TouchHudSettings.layoutButtons.map { it.id }
    val buttonIds: List<String> = compactAliases + settingButtonIds.filterNot(compactAliases::contains)

    fun parse(serialized: String?): Map<String, TouchHudPoint> {
        if (serialized.isNullOrBlank()) return emptyMap()
        val positions = LinkedHashMap<String, TouchHudPoint>()
        for (entry in serialized.split(';')) {
            val fields = entry.split(',')
            if (fields.size != 3 || fields[0] !in buttonIds) continue
            val x = fields[1].toFloatOrNull() ?: continue
            val y = fields[2].toFloatOrNull() ?: continue
            if (!x.isFinite() || !y.isFinite()) continue
            positions[fields[0]] = TouchHudPoint(x, y).bounded()
        }
        return positions
    }

    fun serialize(positions: Map<String, TouchHudPoint>): String = buttonIds
        .mapNotNull { id -> positions[id]?.bounded()?.let { "$id,${it.x},${it.y}" } }
        .joinToString(";")

    /** Maps the compact pre-settings HUD IDs into the portable launcher schema. */
    fun toSettingsPositions(positions: Map<String, TouchHudPoint>): Map<String, Pair<Float, Float>> =
        positions.mapNotNull { (id, point) ->
            val settingsId = when (id) {
                "hud" -> TouchHudSettings.HUD_TOGGLE
                "edit" -> TouchHudSettings.HUD_EDIT
                "kb" -> TouchHudSettings.HUD_KB
                "type" -> "TYPE"
                else -> id.removePrefix("group-").toIntOrNull()?.takeIf { id.startsWith("group-") }
                    ?.takeIf { it in 1..10 }?.let { "C$it" }
            } ?: id.takeIf(settingButtonIds::contains) ?: return@mapNotNull null
            settingsId to (point.bounded().x to point.bounded().y)
        }.toMap()

    /** Restores compact HUD button positions from the shared portable settings. */
    fun fromSettingsPositions(positions: Map<String, Pair<Float, Float>>): Map<String, TouchHudPoint> =
        positions.mapNotNull { (id, point) ->
            val compactId = when (id) {
                TouchHudSettings.HUD_TOGGLE -> "hud"
                TouchHudSettings.HUD_EDIT -> "edit"
                TouchHudSettings.HUD_KB -> "kb"
                "TYPE" -> "type"
                else -> id.removePrefix("C").toIntOrNull()?.takeIf { id.startsWith("C") }
                    ?.takeIf { it in 1..10 }?.let { "group-$it" }
            } ?: id.takeIf(settingButtonIds::contains) ?: return@mapNotNull null
            compactId to TouchHudPoint(point.first, point.second).bounded()
        }.toMap()
}
