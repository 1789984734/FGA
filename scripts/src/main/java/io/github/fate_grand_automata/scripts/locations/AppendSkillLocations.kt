package io.github.fate_grand_automata.scripts.locations

import io.github.lib_automata.Location
import io.github.lib_automata.Region

/** CN Append skills are a single row of five icons, with the level printed over the icon. */
class AppendSkillLocations(transforms: IScriptAreaTransforms) : IScriptAreaTransforms by transforms {
    private val rowShift = if (isWide) -40 else 0
    private val centers = listOf(-336, 20, 376, 730, 1084)

    val slots = 1..centers.size
    val title = Region(-720, 0, 720, 170).xFromRight()
    val menu = Region(-432, 300 + rowShift, 398, 90).xFromCenter()

    fun icon(slot: Int) = Location(centers[slot - 1], 520 + rowShift).xFromCenter()
    fun lock(slot: Int) = Region(-56, -64, 112, 128) + icon(slot)
    fun level(slot: Int) = Region(6, 58, 108, 56) + icon(slot)
    fun narrowLevel(slot: Int) = Region(30, 66, 82, 44) + icon(slot)

    // The two normally white strips immediately outside the icon pulse blue on selection.
    fun upperEdge(slot: Int) = Region(-80, -128, 160, 10) + icon(slot)
    fun lowerEdge(slot: Int) = Region(-80, 118, 160, 10) + icon(slot)

    val enhance = if (isWide) {
        Region(-508, 1224, 224, 120).xFromRight()
    } else {
        Region(-392, 1280, 224, 120).xFromRight()
    }

    val confirmationTitle = Region(-208, 220, 416, 104).xFromCenter()
    val confirmationPrompt = Region(-364, 920, 712, 100).xFromCenter()
    val currentLevel = Region(-312, 500, 204, 138).xFromCenter()
    val nextLevel = Region(114, 500, 276, 138).xFromCenter()
    val decide = Region(324, 1078, 152, 92).xFromCenter()

    // The stat labels on the centered card stay visible through the enhancement flash.
    val animationAtk = Region(-300, 940, 180, 100).xFromCenter()
    val animationHp = Region(120, 940, 180, 100).xFromCenter()

    // The English subtitle overlaps the Servant portrait. Match the right end of 追加技能强化.
    val resultTitle = Region(472, 252, 388, 150).xFromCenter()
    val resultArrow = Region(260, 860, 240, 180).xFromCenter()
}
