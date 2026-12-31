package io.github.fate_grand_automata.scripts.modules

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.Images
import io.github.lib_automata.Region
import io.github.lib_automata.dagger.ScriptScope
import javax.inject.Inject

const val MAX_SKILL_LEVEL = 10

sealed interface SkillLevel {
    /** Normal skills have an empty label. Append skills show a padlock. */
    data object Locked : SkillLevel

    /** OCR found text, but no level in it. */
    data object Unreadable : SkillLevel

    data class Known(val level: Int) : SkillLevel
}

/**
 * Reads the "Lv. N/10" label under a skill on the Skill Enhancement screen.
 */
@ScriptScope
class SkillLevelReader @Inject constructor(api: IFgoAutomataApi) : IFgoAutomataApi by api {

    /**
     * Reads the level of one skill from the current screen.
     *
     * @param skillNumber 1, 2 or 3
     */
    fun read(skillNumber: Int): SkillLevel {
        val hasFormBar = images[Images.SkillFormChange] in locations.skill.formChangeButtonRegion
        val region = locations.skill.skillLevelRegion(skillNumber, hasFormBar)

        val digits = region.detectDigits(upscale = true)
        val text = digits.ifBlank {
            // The digit whitelist also turns OCR garbage into blank text; locked labels are blank in raw OCR too.
            region.detectText(upscale = true)
        }

        return parseSkillLevel(text)
    }

    fun readAppend(slot: Int): SkillLevel {
        val append = locations.skill.append
        if (images[Images.AppendSkillLock] in append.lock(slot)) return SkillLevel.Locked

        // The outlined digits sit over the icon. Raw OCR can turn the arrow on skill 4
        // into a 4 even when the actual label says 1/10.
        fun read(region: Region) = parseAppendSkillLevel(region.detectText(outlinedText = true, upscale = true))

        return read(append.level(slot)) ?: read(append.narrowLevel(slot)) ?: SkillLevel.Unreadable
    }

    /** Keep the 等级 label in the crop. ML Kit often misses a lone 1 or 2. */
    fun readAppendDialogLevel(region: Region): Int? {
        // Only try another preprocessing mode if the first one found no digits.
        // Conflicting numbers make this frame unsafe to use.
        val text = region.detectRawText(upscale = true).takeIf { it.any(Char::isDigit) }
            ?: region.detectText(upscale = true).takeIf { it.any(Char::isDigit) }
            ?: region.detectRawText().takeIf { it.any(Char::isDigit) }
            ?: region.detectText().takeIf { it.any(Char::isDigit) }
            ?: region.detectText(outlinedText = true, upscale = true)
        return parseAppendDialogLevel(text)
    }
}

// ML Kit can return the label first ("等级\n4") or last ("5\n等级、").
private val appendDialogLabel = Regex("""^等级\s*[:：、]?|\n\s*等级\s*[:：、]?$""")
private val appendDialogLevel = Regex("""(10|[1-9])(?:\s*\n\s*\1)?""")

internal fun parseAppendDialogLevel(text: String): Int? {
    // Remove at most one label. Keep line breaks to distinguish a repeated glyph ("8\n8") from 88.
    val digits = appendDialogLabel.replaceFirst(text.trim(), "").trim()
    return appendDialogLevel.matchEntire(digits)?.groupValues?.get(1)?.toInt()
}

private val appendLevel = Regex("""([1-9]|10)\s*[/／]\s*10""")

internal fun parseAppendSkillLevel(text: String): SkillLevel.Known? =
    appendLevel.matchEntire(text.trim().replace('O', '0').replace('o', '0'))
        ?.let { SkillLevel.Known(it.groupValues[1].toInt()) }

private val levelBeforeSlash = Regex("""(\d+)\s*/""")

/**
 * Extracts N from OCR text of a "Lv. N/10" label.
 *
 * Only the number in front of the slash counts. Without a slash the text is unreadable rather
 * than guessed at, since OCR turns the label prefix into stray digits, e.g. "4 9N0" for CN's
 * "等级 9/10".
 */
fun parseSkillLevel(text: String): SkillLevel {
    if (text.isBlank()) {
        return SkillLevel.Locked
    }

    // OCR confuses these letters with digits
    val cleaned = text.replace('O', '0').replace('o', '0')

    val number = levelBeforeSlash.find(cleaned)?.groupValues?.get(1)
    val level = number?.toIntOrNull()?.takeIf { it in 1..MAX_SKILL_LEVEL }
        ?: return SkillLevel.Unreadable

    return SkillLevel.Known(level)
}
