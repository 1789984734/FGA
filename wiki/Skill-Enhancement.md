FGA levels a Servant's skills one at a time. On the Chinese (CN) server, it also supports Append Skill Enhancement.

## Starting

1. In FGO, open Skill Enhancement for the three normal skills or **追加技能强化** for the five Append skills on CN.
2. Select the Servant and leave the skill icons visible. Close any confirmation dialog.
3. Press PLAY in FGA.

FGA reads the current skill levels and shows them in the dialog.

## Options

For each skill, set the target level next to its current level. Skills left at their current level are skipped.
**All skills** with **Lv. 6**, **Lv. 9** or **Lv. 10** sets every unlocked skill to that level at once. Skills already above it keep their level.

A skill shows **Locked** or **Max level** instead when it can't be enhanced, and **Couldn't read level** when FGA can't read it. Those skills are skipped.

### Append skills on CN

The five slots keep their in-game numbers. FGA never unlocks skills or spends Servant Coins.
Each unlocked skill with a readable level defaults to **Lv. 10**. Use **All unlocked skills** to set a common target of 6, 9 or 10, then adjust individual targets as needed. Set a target to the current level to skip that skill.

Review the targets before starting. FGA will automatically confirm each level, spending the required materials and QP. It checks the selected slot, the enhancement prompt and the level change before confirming. If it cannot verify the selection or the dialog, it stops.

After each confirmation, FGA taps near the bottom of the screen to skip the enhancement animation and dismiss the result when it recognizes them. It checks the new level on the skill menu before continuing.

## When it stops

The dialog at the end shows each skill's level before and after, and what happened to it:

- **Insufficient materials:** FGA moves on to the next skill.
- **Insufficient QP:** the script stops, since the other skills can't be enhanced either.
- **Didn't reach Lv. X:** the script stopped before getting to this skill.

The script also stops when the skill level stops going up, or when the Servant gets deselected.
