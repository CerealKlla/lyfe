package com.github.cerealklla.lyfe.magician.aspect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.cerealklla.lyfe.magician.SpellIds;

/** Spell Aspects pure math -- design doc Section 30. */
class SpellAspectsMathTest {

    private static double sum(List<Double> w) {
        return w.stream().mapToDouble(Double::doubleValue).sum();
    }

    @Test
    void sliderSplitsLinearly() {
        // Corner 0 is on the right (design doc 30.1: Bounces left, Damage right).
        assertEquals(List.of(1.0, 0.0), AspectMixMath.weightsFor(2, 1, 0));
        assertEquals(0.5, AspectMixMath.weightsFor(2, 0, 0).get(0), 1e-9);
        assertEquals(List.of(0.0, 1.0), AspectMixMath.weightsFor(2, -5, 0)); // clamped
    }

    @Test
    void polygonWeightsSumToOneAndHitCorners() {
        for (int n = 3; n <= 6; n++) {
            List<Double> center = AspectMixMath.weightsFor(n, 0, 0);
            assertEquals(1.0, sum(center), 1e-9);
            for (double w : center) {
                assertEquals(1.0 / n, w, 1e-6); // regular polygon: center is an even mix
            }
            double[][] c = AspectMixMath.corners(n);
            for (int i = 0; i < n; i++) {
                List<Double> atCorner = AspectMixMath.weightsFor(n, c[i][0], c[i][1]);
                assertEquals(1.0, atCorner.get(i), 1e-6);
            }
            List<Double> outside = AspectMixMath.weightsFor(n, 3, 3);
            assertEquals(1.0, sum(outside), 1e-9);
            outside.forEach(w -> assertTrue(w >= -1e-9));
        }
    }

    @Test
    void pointRoundTripsThroughWeights() {
        List<Double> w = AspectMixMath.weightsFor(3, 0.1, 0.2);
        double[] p = AspectMixMath.pointFor(w);
        assertEquals(0.1, p[0], 1e-6);
        assertEquals(0.2, p[1], 1e-6);
    }

    @Test
    void saveCosts() {
        assertEquals(0, AspectSaveCost.goldNuggets(1));
        assertEquals(0, AspectSaveCost.goldNuggets(2));
        assertEquals(500, AspectSaveCost.goldNuggets(3));
        assertEquals(1000, AspectSaveCost.goldNuggets(4));
        assertEquals(2000, AspectSaveCost.goldNuggets(5));
        assertEquals(0, AspectSaveCost.remainingCooldownMillis(1, 1000, 2000));
        assertEquals(0, AspectSaveCost.remainingCooldownMillis(2, 0, 2000)); // never saved
        assertEquals(AspectSaveCost.COOLDOWN_MILLIS - 1000, AspectSaveCost.remainingCooldownMillis(2, 1000, 2000));
    }

    @Test
    void cornerValuesMatchTheDesignTable() {
        var cl = SpellAspectDefinitions.corners(SpellIds.CHAIN_LIGHTNING);
        assertEquals(5.0, cl.get(SpellAspectDefinitions.CL_DAMAGE).value(2, 25), 1e-9);  // 1 + 2 + 2
        assertEquals(2.0, cl.get(SpellAspectDefinitions.CL_BOUNCES).value(2, 25), 1e-9); // A only
        assertEquals(23.0, cl.get(SpellAspectDefinitions.CL_FALLOFF).value(3, 25), 1e-9); // 3 + 20
        assertEquals(3, SpellAspectDefinitions.maxAspectLevel(SpellIds.CHAIN_LIGHTNING));
        assertEquals(2, SpellAspectDefinitions.maxAspectLevel(SpellIds.FIREBALL));
        var fb = SpellAspectDefinitions.corners(SpellIds.FIREBALL);
        assertEquals(8.0, fb.get(SpellAspectDefinitions.FB_FLAT_DAMAGE).value(2, 25), 1e-9); // 1 + 2 + 5
    }

    @Test
    void unlockKeepsTheSavedMix() {
        SpellAspects a = new SpellAspects();
        a.unlockNext(SpellIds.FIREBALL);
        assertEquals(List.of(1.0, 0.0), a.get(SpellIds.FIREBALL).weights());
        a.saveMix(SpellIds.FIREBALL, List.of(0.4, 0.6), 5);
        a.unlockNext(SpellIds.FIREBALL);
        assertEquals(List.of(0.4, 0.6, 0.0), a.get(SpellIds.FIREBALL).weights());
        assertEquals(2, a.totalLevels());
    }

    @Test
    void normalizeRescalesAndRejectsZero() {
        assertEquals(List.of(0.25, 0.75), SpellAspectService.normalize(List.of(1.0, 3.0)));
        assertEquals(null, SpellAspectService.normalize(List.of(0.0, -1.0)));
    }
}
