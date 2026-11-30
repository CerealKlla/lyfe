package com.github.cerealklla.lyfe.magician.aspect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import net.minecraft.resources.Identifier;

/** Companion Aspect roll rules -- design doc Section 30.3. */
class CompanionAspectRollTest {

    private static Map<Identifier, Integer> spells(int count, int max) {
        Map<Identifier, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            out.put(Identifier.fromNamespaceAndPath("test", "spell" + i), max);
        }
        return out;
    }

    @Test
    void tiersBelowThreeGetNothing() {
        assertTrue(CompanionAspectRoll.roll(1, spells(3, 2), new Random(1)).isEmpty());
        assertTrue(CompanionAspectRoll.roll(2, spells(3, 2), new Random(1)).isEmpty());
    }

    @Test
    void tierThreeIsThreePointsInOneSpellWhenItFits() {
        for (int seed = 0; seed < 200; seed++) {
            var r = CompanionAspectRoll.roll(3, spells(3, 5), new Random(seed));
            assertEquals(1, r.size());
            assertEquals(3, r.values().iterator().next());
        }
    }

    @Test
    void everyPointIsSpentWhenThereIsRoom() {
        for (int seed = 0; seed < 2000; seed++) {
            for (int tier = 3; tier <= 5; tier++) {
                var r = CompanionAspectRoll.roll(tier, spells(3, 2), new Random(seed));
                assertEquals(tier, r.values().stream().mapToInt(Integer::intValue).sum(), "all points spent");
            }
        }
    }

    @Test
    void rollsRespectEveryRule() {
        for (int seed = 0; seed < 2000; seed++) {
            for (int tier = 3; tier <= 5; tier++) {
                var r = CompanionAspectRoll.roll(tier, spells(3, 2), new Random(seed));
                int total = r.values().stream().mapToInt(Integer::intValue).sum();
                assertTrue(total <= tier, "never more points than the Tier");
                r.values().forEach(v -> assertTrue(v >= 1 && v <= 2, "within each spell's max"));
            }
        }
    }

    @Test
    void smallGroupsAreLikelierThanBigOnes() {
        int ones = 0, fives = 0;
        Random random = new Random(7);
        for (int i = 0; i < 20000; i++) {
            int k = CompanionAspectRoll.groupSize(5, random);
            if (k == 1) ones++;
            if (k == 5) fives++;
        }
        assertTrue(ones > 12000 && ones < 15000, "about 68% ones, got " + ones);
        assertTrue(fives > 300 && fives < 800, "about 3% fives, got " + fives);
    }
}
