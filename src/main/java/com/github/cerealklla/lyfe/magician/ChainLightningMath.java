package com.github.cerealklla.lyfe.magician;

import java.util.List;
import java.util.function.Predicate;

/**
 * Pure numbers and target-pick rule for Chain Lightning (design doc Section 29.1, user spec
 * 2026-11-29). No Minecraft state, so it's unit-tested directly. "Mastery" is Chain Lightning's own
 * Spell Proficiency level ({@link SpellProficiencyCurve}, 0..25); mana cost and cooldown reuse
 * Spark of Life's curve unchanged ("use spark of life values for now").
 *
 * <p>Bounce count and starting damage take a {@code bonus} argument (always 0 today) so a future
 * Rune/Runeword ("add additional bounces to chain lightning", "spell specific damage boosts") can
 * plug in without changing this formula.
 */
public final class ChainLightningMath {

    /** "with 3 damage as the baseline" -- 3 HP, the same as a Tier 1 Nature Staff's Spark of Life. */
    public static final float BASE_DAMAGE = 3.0F;
    /** "every 10 levels the spell gains an additional 1 heart starting damage" -- 1 heart = 2 HP. */
    public static final float DAMAGE_PER_TEN_LEVELS = 2.0F;
    /** "every 5 levels gains 1 additional bounce", starting from 1 at level 0. */
    public static final int BASE_BOUNCES = 1;
    public static final int LEVELS_PER_EXTRA_BOUNCE = 5;
    /** "damage drops by 5% per bounce, capped at 60% original damage". */
    public static final float FALLOFF_PER_BOUNCE = 0.05F;
    public static final float MIN_DAMAGE_FRACTION = 0.60F;
    /** Consuming Shocked: "deals an additional 1 heart damage". */
    public static final float SHOCKED_BONUS_DAMAGE = 2.0F;
    /** "nearest target less than 5 blocks away". */
    public static final double BOUNCE_RADIUS = 5.0;
    /** "the next jump doesn't happen for .5 seconds". */
    public static final int BOUNCE_DELAY_TICKS = 10;
    /** How far a player's crosshair reaches for the first target (not in the spec -- see design doc 29.4). */
    public static final double CAST_RANGE = 24.0;
    /** How long Shocked lasts if no bounce consumes it (not in the spec -- see design doc 29.4). */
    public static final int SHOCKED_DURATION_TICKS = 200;

    private ChainLightningMath() {
    }

    public static int bounces(int masteryLevel, int bonusBounces) {
        return BASE_BOUNCES + Math.max(0, masteryLevel) / LEVELS_PER_EXTRA_BOUNCE + Math.max(0, bonusBounces);
    }

    public static float startingDamage(int masteryLevel, float bonusDamage) {
        return BASE_DAMAGE + (Math.max(0, masteryLevel) / 10) * DAMAGE_PER_TEN_LEVELS + Math.max(0.0F, bonusDamage);
    }

    /** Damage for hit number {@code hitIndex} (0 = the first target, 1 = the first bounce...), before any Shocked bonus. */
    public static float hitDamage(float startingDamage, int hitIndex) {
        float fraction = Math.max(MIN_DAMAGE_FRACTION, 1.0F - FALLOFF_PER_BOUNCE * Math.max(0, hitIndex));
        return startingDamage * fraction;
    }

    /**
     * Damage for hit {@code hitIndex} with a custom per-bounce change (base {@link #BASE_PER_BOUNCE_CHANGE},
     * raised by the Falloff Reduction Aspect -- design doc 30.6). The 60% floor applies only while the net
     * change is a loss; a positive change grows without cap.
     */
    public static float hitDamage(float startingDamage, int hitIndex, double perBounceChange) {
        double factor = 1.0 + perBounceChange * Math.max(0, hitIndex);
        if (perBounceChange < 0) {
            factor = Math.max(MIN_DAMAGE_FRACTION, factor);
        }
        return (float) (startingDamage * factor);
    }

    /** The base per-bounce change: -5%. */
    public static final double BASE_PER_BOUNCE_CHANGE = -FALLOFF_PER_BOUNCE;

    /**
     * The bounce-target rule (answers 4 and 5): {@code candidatesByDistance} is every eligible enemy
     * within {@link #BOUNCE_RADIUS} of the target just hit, nearest first, NOT including that target
     * itself. Nearest un-Shocked one wins; if every candidate is Shocked, the nearest Shocked one; if
     * there are no candidates at all, the bounce re-strikes {@code current}.
     */
    public static <T> T pickNext(List<T> candidatesByDistance, Predicate<T> isShocked, T current) {
        for (T candidate : candidatesByDistance) {
            if (!isShocked.test(candidate)) {
                return candidate;
            }
        }
        return candidatesByDistance.isEmpty() ? current : candidatesByDistance.get(0);
    }
}
