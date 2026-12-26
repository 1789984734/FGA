package io.github.fate_grand_automata.scripts.models

import io.github.lib_automata.dagger.ScriptScope
import javax.inject.Inject

/** The CN launcher's choice for one run. A missing target never authorizes a Grail on CN. */
@ScriptScope
class ServantLevelState @Inject constructor() {
    var targetLevel: Int? = null
        set(value) {
            require(value == null || value in TARGET_LEVELS)
            field = value
        }

    companion object {
        val TARGET_LEVELS = 90..120 step 2
        const val DEFAULT_TARGET_LEVEL = 100
    }
}
