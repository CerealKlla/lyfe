package com.github.cerealklla.lyfe.magician.aspect;

import java.util.List;
import java.util.Map;

import com.github.cerealklla.lyfe.magician.SpellIds;

import net.minecraft.resources.Identifier;

/**
 * Every spell's mixable stats ("corners") for Spell Aspects -- design doc Sections 30.5/30.6. Pure data.
 *
 * <p>A spell at Aspect level A has corners 0..A unlocked: +0 is the base spell (no control), +1 a
 * two-ended slider, +2 a triangle, and so on. Corner i's full-weight bonus is {@link Corner#value}:
 * {@code start + perAspect x A + perMastery x (m/25)}. The dot's weights then scale each corner's
 * bonus; with A = 0 every bonus is 0. A spell's maximum Aspect level is its corner count - 1.
 */
public final class SpellAspectDefinitions {

    /** One mixable stat. {@code unit} is only for display ("HP", "s", "blocks", "%"). */
    public record Corner(String label, String unit, double start, double perAspect, double perMastery) {
        /** Full-weight bonus at Aspect level {@code aspectLevel} and mastery {@code mastery} (0-25). */
        public double value(int aspectLevel, int mastery) {
            return start + perAspect * aspectLevel + perMastery * (Math.max(0, Math.min(25, mastery)) / 25.0);
        }
    }

    // Chain Lightning: Damage -> Bounces -> Shock Burst -> Falloff Reduction (30.6, user-confirmed).
    // Falloff Reduction is in percentage points per bounce, on top of the base -5%.
    private static final List<Corner> CHAIN_LIGHTNING = List.of(
            new Corner("Damage", "HP", 1, 1, 2),
            new Corner("Bounces", "", 0, 1, 0),
            new Corner("Shock Burst", "HP", 1, 1, 2),
            new Corner("Falloff Reduction", "%", 0, 1, 20));

    // Spark of Life: Flat Heal -> Heal over Time -> Heal AoE (30.5/30.6; the last two still "proposed").
    private static final List<Corner> SPARK_OF_LIFE = List.of(
            new Corner("Flat Heal", "HP", 1, 1, 5),
            new Corner("Heal over Time", "HP", 2, 2, 10),
            new Corner("Heal AoE", "blocks", 1, 0.5, 3));

    // Fireball: Flat Damage -> Damage over Time -> Damage AoE (30.5/30.6).
    private static final List<Corner> FIREBALL = List.of(
            new Corner("Flat Damage", "HP", 1, 1, 5),
            new Corner("Damage over Time", "s", 2, 1, 5),
            new Corner("Damage AoE", "blocks", 1, 0.5, 3));

    private static final Map<Identifier, List<Corner>> BY_SPELL = Map.of(
            SpellIds.CHAIN_LIGHTNING, CHAIN_LIGHTNING,
            SpellIds.SPARK_OF_LIFE, SPARK_OF_LIFE,
            SpellIds.FIREBALL, FIREBALL);

    // Corner indices, for the spells' own code.
    public static final int CL_DAMAGE = 0, CL_BOUNCES = 1, CL_SHOCK_BURST = 2, CL_FALLOFF = 3;
    public static final int SOL_FLAT_HEAL = 0, SOL_HOT = 1, SOL_AOE = 2;
    public static final int FB_FLAT_DAMAGE = 0, FB_DOT = 1, FB_AOE = 2;

    private SpellAspectDefinitions() {
    }

    public static List<Corner> corners(Identifier spellId) {
        return BY_SPELL.getOrDefault(spellId, List.of());
    }

    /** Highest Aspect level the spell defines (corner count - 1), 0 if it has no Aspects. */
    public static int maxAspectLevel(Identifier spellId) {
        return Math.max(0, corners(spellId).size() - 1);
    }

    /** "There would be no reset button if there is no next aspect defined" (30.1). */
    public static boolean hasNextAspect(Identifier spellId, int aspectLevel) {
        return aspectLevel < maxAspectLevel(spellId);
    }
}
