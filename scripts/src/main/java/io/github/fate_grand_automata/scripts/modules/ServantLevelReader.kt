package io.github.fate_grand_automata.scripts.modules

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.models.ServantLevelState.Companion.TARGET_LEVELS
import io.github.lib_automata.dagger.ScriptScope
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

data class ServantLevel(val current: Int, val cap: Int) {
    /** Above 90 each Grail requires the previous cap to be reached and unlocks only two levels. */
    val hasPlausibleGrailProgress: Boolean
        get() = cap <= TARGET_LEVELS.first || current >= cap - TARGET_LEVELS.step

    /** Only a fully leveled Servant can receive a Grail. */
    val nextGrailCap: Int?
        get() = when {
            current != cap -> null
            cap == 60 || cap == 65 -> 70
            cap in 70..85 step 5 -> cap + 5
            cap in TARGET_LEVELS && cap < TARGET_LEVELS.last -> cap + TARGET_LEVELS.step
            else -> null
        }
}

private val levelPair = Regex("""([1-9]\d{0,2})\s*[/／]\s*([1-9]\d{1,2})""")

internal fun parseServantLevel(text: String): ServantLevel? {
    val match = levelPair.matchEntire(text.trim()) ?: return null
    val current = match.groupValues[1].toInt()
    val cap = match.groupValues[2].toInt()
    if (current > cap || (cap !in 20..85 step 5 && cap !in TARGET_LEVELS)) return null

    return ServantLevel(current, cap)
}

@ScriptScope
class ServantLevelReader @Inject constructor(api: IFgoAutomataApi) : IFgoAutomataApi by api {
    /** Call outside useSameSnapIn. Require two matching frames, with up to three retries. */
    fun read(accept: (ServantLevel) -> Boolean): ServantLevel? {
        var previous: ServantLevel? = null
        repeat(4) { attempt ->
            if (attempt > 0) 0.5.seconds.wait()
            val level = useSameSnapIn { readLevelPair(accept) }
            if (level != null && level == previous) return level
            previous = level
        }
        return null
    }

    private fun readLevelPair(accept: (ServantLevel) -> Boolean): ServantLevel? {
        // A plausible pair can still contradict the last confirmed level. Try each mode on this frame.
        fun parse(text: String) = parseServantLevel(text)?.takeIf(accept)

        val region = locations.servant.servantLevelRegion
        return parse(region.detectDigits(upscale = true))
            ?: parse(region.detectText(upscale = true))
            ?: parse(region.detectText(outlinedText = true, upscale = true))
            ?: parse(region.detectDigits(upscale = false))
    }
}
