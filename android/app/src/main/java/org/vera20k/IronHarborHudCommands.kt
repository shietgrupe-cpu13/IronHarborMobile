package org.vera20k

import org.json.JSONObject

/** Maps IronHarbor's compact buttons onto VERA's existing touch HUD protocol. */
internal object IronHarborHudCommands {
    fun direct(actionId: String): String? {
        val command = when (actionId) {
            "STOP" -> order("stop")
            "GUARD" -> order("guard")
            "DEPLOY" -> order("deploy")
            "SCATTER" -> order("scatter")
            "FIRE" -> order("forceFire")
            "ATTACK" -> order("attackMove")
            "HOME" -> JSONObject().put("c", "base")
            "EVENT" -> JSONObject().put("c", "event")
            "FOLLOW" -> order("follow")
            "MORE" -> JSONObject().put("c", "menu")
            "BRIEF" -> JSONObject().put("c", "briefing")
            "BOX" -> JSONObject().put("c", "combat")
            "PSI" -> superMatch("psi")
            "REVEAL" -> superMatch("reveal")
            "DOMINATOR" -> superMatch("dominator")
            "MUTATOR" -> superMatch("mutator")
            "BUILD" -> JSONObject().put("c", "confirm")
            else -> return null
        }
        return command.toString()
    }

    private fun order(value: String) = JSONObject()
        .put("c", "order")
        .put("order", value)

    private fun superMatch(keyword: String) = JSONObject()
        .put("c", "superMatch")
        .put("keyword", keyword)
}
