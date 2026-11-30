package com.github.cerealklla.lyfe.magician;

/**
 * Pure level-curve math for Spark of Life's Proficiency (design doc Section 24: "each level reduces
 * the mana cost... and the cooldown... down to a minimum cost/cooldown"). Unlike {@code
 * huntsman.QuarryKnowledgeCurve}'s open-ended doubling curve, this one has a real cap --
 * {@link #MAX_LEVEL}.
 *
 * <p><b>Reworked 2026-10-21, explicit user spec</b> -- "I want to add two config variables for
 * spells, MinManaCost and MinCooldown... I want the max proficiency for any spell to be 25...
 * Other things may also improve mana cost or cooldown, so we don't want proficiency alone to allow
 * a player to reach the epitome, but we want the spell minimums strictly enforced." This splits
 * what used to be one pair of constants into two genuinely different roles:
 * <ul>
 *   <li>{@link #MIN_MANA_COST}/{@link #MIN_COOLDOWN_SECONDS} -- a hard floor meant to be enforced
 *   across <i>every</i> mana-cost/cooldown-reducing source combined (Proficiency, and whatever
 *   future gear/Rune/Crafting-Quality bonus eventually also touches these), not just this curve
 *   alone. {@link #MAX_LEVEL} = 25 is likewise meant to be shared by every future spell's own
 *   Proficiency curve, not a Spark-of-Life-specific number.</li>
 *   <li>{@link #PROFICIENCY_END_MANA_COST}/{@link #PROFICIENCY_END_COOLDOWN_SECONDS} -- where
 *   Spark of Life's own Proficiency curve alone actually bottoms out at {@link #MAX_LEVEL} (8 mana,
 *   3.0s cooldown) -- deliberately short of the hard floor (4 mana, 1.0s), leaving real headroom
 *   for something else to close later rather than letting Proficiency alone reach the floor.</li>
 * </ul>
 * {@link #manaCost}/{@link #cooldownTicks} still clamp to the hard floor regardless, as a safety
 * net for whatever eventually stacks on top of the curve's own value, even though nothing does yet.
 *
 * <p>{@link #PROGRESS_PER_LEVEL} keeps the total cast count needed to reach {@link #MAX_LEVEL} at
 * 1000 (the explicit 2026-10-20 "1000 successful casts to be max proficiency" spec), just
 * redistributed across the new, larger level count -- 1000 / 25 = 40 progress per level, each
 * successful cast/heal still granting a flat {@link #PROGRESS_PER_CAST} (1) toward it.
 */
public final class SpellProficiencyCurve {

    // Shared across every spell's own Proficiency curve, not just Spark of Life's.
    public static final int MAX_LEVEL = 25;

    public static final int PROGRESS_PER_LEVEL = 40;
    public static final int PROGRESS_PER_CAST = 1;

    // Spark of Life's own config (see class doc for the base/end/floor distinction).
    private static final int BASE_MANA_COST = 16;
    private static final int PROFICIENCY_END_MANA_COST = 8;
    private static final int MIN_MANA_COST = 4;
    private static final double BASE_COOLDOWN_SECONDS = 5.0;
    private static final double PROFICIENCY_END_COOLDOWN_SECONDS = 3.0;
    private static final double MIN_COOLDOWN_SECONDS = 1.0;

    private SpellProficiencyCurve() {
    }

    public static int levelForProgress(int progress) {
        return Math.min(MAX_LEVEL, Math.max(0, progress) / PROGRESS_PER_LEVEL);
    }

    /**
     * Fractional progress (0.0-1.0) toward the next level, for the transient progress bar (added
     * 2026-10-21 for {@code magician.client.SpellProficiencyBarOverlay} -- mirrors {@code
     * huntsman.QuarryKnowledgeCurve#fractionToNextLevel} exactly, just against this curve's flat
     * per-level cost instead of a doubling one).
     */
    public static double fractionToNextLevel(int progress) {
        if (levelForProgress(progress) >= MAX_LEVEL) {
            return 1.0;
        }
        int progressThisLevel = Math.max(0, progress) % PROGRESS_PER_LEVEL;
        return Math.clamp((double) progressThisLevel / PROGRESS_PER_LEVEL, 0.0, 1.0);
    }

    /**
     * One spell's own mana/cooldown curve: values at Proficiency 0 and at {@link #MAX_LEVEL}, linear
     * between, always clamped to the shared hard floors above. Per-spell since 2026-11-29 (explicit
     * user spec: "Chain Lightning: m 0: 20 mana, 6 second cd / m 25: 10 mana, 2.5 second cd"); Spark
     * of Life keeps the original values.
     */
    private record Curve(double startMana, double endMana, double startCooldownSeconds, double endCooldownSeconds) {
    }

    private static final Curve SPARK_OF_LIFE_CURVE = new Curve(BASE_MANA_COST, PROFICIENCY_END_MANA_COST,
            BASE_COOLDOWN_SECONDS, PROFICIENCY_END_COOLDOWN_SECONDS);
    private static final Curve CHAIN_LIGHTNING_CURVE = new Curve(20, 10, 6.0, 2.5);
    // Fireball (design doc Section 30.7): "m 0: 25 mana, 4 second cd / m 25: 15 mana, 2.5 second cd".
    private static final Curve FIREBALL_CURVE = new Curve(25, 15, 4.0, 2.5);

    private static Curve curveFor(net.minecraft.resources.Identifier spellId) {
        if (SpellIds.CHAIN_LIGHTNING.equals(spellId)) {
            return CHAIN_LIGHTNING_CURVE;
        }
        if (SpellIds.FIREBALL.equals(spellId)) {
            return FIREBALL_CURVE;
        }
        return SPARK_OF_LIFE_CURVE;
    }

    private static double fraction(int level) {
        return Math.max(0, Math.min(level, MAX_LEVEL)) / (double) MAX_LEVEL;
    }

    /** {@code spellId}'s mana cost at {@code level}, clamped to the hard {@link #MIN_MANA_COST} floor. */
    public static int manaCost(net.minecraft.resources.Identifier spellId, int level) {
        Curve c = curveFor(spellId);
        double raw = c.startMana() - (c.startMana() - c.endMana()) * fraction(level);
        return Math.max(MIN_MANA_COST, (int) Math.round(raw));
    }

    /** {@code spellId}'s own cooldown at {@code level}, clamped to the hard {@link #MIN_COOLDOWN_SECONDS} floor. */
    public static int cooldownTicks(net.minecraft.resources.Identifier spellId, int level) {
        Curve c = curveFor(spellId);
        double raw = c.startCooldownSeconds() - (c.startCooldownSeconds() - c.endCooldownSeconds()) * fraction(level);
        return (int) Math.round(Math.max(MIN_COOLDOWN_SECONDS, raw) * 20.0);
    }

    /** Spark of Life's mana cost -- kept for its existing callers. */
    public static int manaCost(int level) {
        return manaCost(SpellIds.SPARK_OF_LIFE, level);
    }

    /** Spark of Life's cooldown -- kept for its existing callers. */
    public static int cooldownTicks(int level) {
        return cooldownTicks(SpellIds.SPARK_OF_LIFE, level);
    }
}
