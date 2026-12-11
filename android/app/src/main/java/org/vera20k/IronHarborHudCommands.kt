package org.vera20k

/** Maps IronHarbor's compact buttons onto VERA's existing touch HUD protocol. */
internal object IronHarborHudCommands {
    fun direct(actionId: String): String? {
        return when (actionId) {
            "STOP" -> order("stop")
            "GUARD" -> order("guard")
            "DEPLOY" -> order("deploy")
            "SCATTER" -> order("scatter")
            "FIRE" -> order("forceFire")
            "ATTACK" -> order("attackMove")
            "HOME" -> "{\"c\":\"base\"}"
            "EVENT" -> "{\"c\":\"event\"}"
            "FOLLOW" -> order("follow")
            "MORE" -> "{\"c\":\"menu\"}"
            "BRIEF" -> "{\"c\":\"briefing\"}"
            "BOX" -> "{\"c\":\"combat\"}"
            "PSI" -> superMatch("psi")
            "REVEAL" -> superMatch("reveal")
            "DOMINATOR" -> superMatch("dominator")
            "MUTATOR" -> superMatch("mutator")
            "BUILD" -> "{\"c\":\"confirm\"}"
            else -> return null
        }
    }

    private fun order(value: String) = "{\"c\":\"order\",\"order\":\"$value\"}"

    private fun superMatch(keyword: String) = "{\"c\":\"superMatch\",\"keyword\":\"$keyword\"}"
}
