package com.github.cerealklla.lyfe.magician;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Design doc Section 29.1's numbers, checked directly. */
class ChainLightningMathTest {

    @Test
    void bouncesStartAtOneAndGainOneEveryFiveLevels() {
        assertEquals(1, ChainLightningMath.bounces(0, 0));
        assertEquals(1, ChainLightningMath.bounces(4, 0));
        assertEquals(2, ChainLightningMath.bounces(5, 0));
        assertEquals(3, ChainLightningMath.bounces(10, 0));
        assertEquals(6, ChainLightningMath.bounces(25, 0));
        assertEquals(8, ChainLightningMath.bounces(25, 2)); // future Rune hook
    }

    @Test
    void startingDamageIsThreePlusOneHeartPerTenLevels() {
        assertEquals(3.0F, ChainLightningMath.startingDamage(0, 0.0F));
        assertEquals(3.0F, ChainLightningMath.startingDamage(9, 0.0F));
        assertEquals(5.0F, ChainLightningMath.startingDamage(10, 0.0F));
        assertEquals(7.0F, ChainLightningMath.startingDamage(25, 0.0F));
    }

    @Test
    void falloffIsFivePercentPerBounceFlooredAtSixtyPercent() {
        assertEquals(10.0F, ChainLightningMath.hitDamage(10.0F, 0), 1e-5);
        assertEquals(9.5F, ChainLightningMath.hitDamage(10.0F, 1), 1e-5);
        assertEquals(6.0F, ChainLightningMath.hitDamage(10.0F, 8), 1e-5);
        assertEquals(6.0F, ChainLightningMath.hitDamage(10.0F, 20), 1e-5);
    }

    @Test
    void chainLightningHasItsOwnManaAndCooldownCurve() {
        assertEquals(20, SpellProficiencyCurve.manaCost(SpellIds.CHAIN_LIGHTNING, 0));
        assertEquals(10, SpellProficiencyCurve.manaCost(SpellIds.CHAIN_LIGHTNING, 25));
        assertEquals(120, SpellProficiencyCurve.cooldownTicks(SpellIds.CHAIN_LIGHTNING, 0));
        assertEquals(50, SpellProficiencyCurve.cooldownTicks(SpellIds.CHAIN_LIGHTNING, 25));
        // Spark of Life unchanged.
        assertEquals(16, SpellProficiencyCurve.manaCost(SpellIds.SPARK_OF_LIFE, 0));
        assertEquals(60, SpellProficiencyCurve.cooldownTicks(SpellIds.SPARK_OF_LIFE, 25));
    }

    @Test
    void fireballAndTierNumbers() {
        assertEquals(25, SpellProficiencyCurve.manaCost(SpellIds.FIREBALL, 0));
        assertEquals(15, SpellProficiencyCurve.manaCost(SpellIds.FIREBALL, 25));
        assertEquals(80, SpellProficiencyCurve.cooldownTicks(SpellIds.FIREBALL, 0));
        assertEquals(50, SpellProficiencyCurve.cooldownTicks(SpellIds.FIREBALL, 25));
        assertEquals(5, FireballCasting.damageForTier(1));
        assertEquals(9, FireballCasting.damageForTier(5));
        assertEquals(2.0F, SpellEffects.sparkOfLifeHeal(1));
        assertEquals(4.0F, SpellEffects.sparkOfLifeHeal(5));
    }

    @Test
    void pickPrefersNearestUnshockedThenNearestShockedThenSelf() {
        Set<String> shocked = Set.of("a", "c");
        assertEquals("b", ChainLightningMath.pickNext(List.of("a", "b", "c"), shocked::contains, "self"));
        assertEquals("a", ChainLightningMath.pickNext(List.of("a", "c"), shocked::contains, "self"));
        assertEquals("self", ChainLightningMath.pickNext(List.<String>of(), shocked::contains, "self"));
    }
}
