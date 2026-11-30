package com.github.cerealklla.lyfe.magician.aspect.client;

import java.util.Locale;

import com.github.cerealklla.lyfe.magician.ChainLightningMath;
import com.github.cerealklla.lyfe.magician.FireballCasting;
import com.github.cerealklla.lyfe.magician.SpellEffects;
import com.github.cerealklla.lyfe.magician.SpellIds;
import com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions;

import net.minecraft.resources.Identifier;

/**
 * The base-spell number shown next to each stat on the mixing screen (before the green "(+N)" Aspect
 * bonus), from the same formulas the spells use -- design doc Section 30/31.1. {@code tier} is the
 * Tier of the item the player is holding that grants the spell (1 if none).
 */
final class SpellAspectBaseText {

    private SpellAspectBaseText() {
    }

    static String baseFor(Identifier spellId, int corner, int mastery, int tier) {
        if (SpellIds.CHAIN_LIGHTNING.equals(spellId)) {
            return switch (corner) {
                case SpellAspectDefinitions.CL_DAMAGE -> fmt(ChainLightningMath.startingDamage(mastery, tier - 1)) + " HP";
                case SpellAspectDefinitions.CL_BOUNCES -> String.valueOf(ChainLightningMath.bounces(mastery, 0));
                case SpellAspectDefinitions.CL_SHOCK_BURST -> fmt(ChainLightningMath.SHOCKED_BONUS_DAMAGE) + " HP";
                case SpellAspectDefinitions.CL_FALLOFF -> "-5% per bounce";
                default -> "";
            };
        }
        if (SpellIds.SPARK_OF_LIFE.equals(spellId)) {
            return switch (corner) {
                case SpellAspectDefinitions.SOL_FLAT_HEAL -> fmt(SpellEffects.sparkOfLifeHeal(tier)) + " HP heal / " + (tier + 2) + " HP damage";
                case SpellAspectDefinitions.SOL_HOT -> "0 HP over 5 s";
                case SpellAspectDefinitions.SOL_AOE -> "0 blocks";
                default -> "";
            };
        }
        if (SpellIds.FIREBALL.equals(spellId)) {
            return switch (corner) {
                case SpellAspectDefinitions.FB_FLAT_DAMAGE -> FireballCasting.damageForTier(tier) + " HP";
                case SpellAspectDefinitions.FB_DOT -> "2 s burn";
                case SpellAspectDefinitions.FB_AOE -> "0 blocks";
                default -> "";
            };
        }
        return "";
    }

    private static String fmt(double v) {
        return Math.abs(v - Math.round(v)) < 0.05 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }
}
