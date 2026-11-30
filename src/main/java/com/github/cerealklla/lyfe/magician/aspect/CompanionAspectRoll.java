package com.github.cerealklla.lyfe.magician.aspect;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.resources.Identifier;

/**
 * How a Companion's starting Aspect points are rolled (design doc Section 30.3, user spec 2026-11-29),
 * pure and unit-tested:
 * <ul>
 *   <li>"there are Tavern Tier # of Aspect points available when the stats are rolled, and ... Tier # - 2
 *       spells which can have Aspect Points allocated to them" -- and "aspects start at tier 3".</li>
 *   <li>"First it decides how many points it will allocate ... (lower odds of 5 being selected than 2 ...),
 *       and then it picks out of all spells what spell to apply those points to. It'll do that until all
 *       5 points are spent." Group size k from the points left, weight 1/k^2 (user: "b").</li>
 *   <li>"a spell can not be selected in multiple passes, and ... it won't exceed the defined Aspect max".</li>
 *   <li>Leftovers (provisional default, Section 30.5): the last spell the roll may pick takes all
 *       remaining points up to its max; points are lost only when there's no room anywhere.</li>
 * </ul>
 * Allay in a Bottle rolls as a Tier 5 Tavern ("treat their rolled stats as if they were from a Tier 5
 * tavern").
 */
public final class CompanionAspectRoll {

    public static final int ALLAY_TAVERN_TIER = 5;

    private CompanionAspectRoll() {
    }

    /** Group size from {@code remaining} points: k with weight 1/k^2. */
    static int groupSize(int remaining, Random random) {
        double total = 0;
        for (int k = 1; k <= remaining; k++) {
            total += 1.0 / (k * k);
        }
        double roll = random.nextDouble() * total;
        for (int k = 1; k <= remaining; k++) {
            roll -= 1.0 / (k * k);
            if (roll <= 0) {
                return k;
            }
        }
        return remaining;
    }

    /**
     * Rolls Aspect levels for {@code spells} (each with its own max) at Tavern Tier {@code tier}.
     * Returns spell -> Aspect level (only spells that received points).
     */
    public static Map<Identifier, Integer> roll(int tier, Map<Identifier, Integer> spellMaxLevels, Random random) {
        Map<Identifier, Integer> out = new LinkedHashMap<>();
        int points = tier;
        int maxSpells = tier - 2;
        if (tier < 3 || maxSpells <= 0) {
            return out;
        }
        List<Identifier> open = new ArrayList<>();
        spellMaxLevels.forEach((id, max) -> {
            if (max > 0) {
                open.add(id);
            }
        });
        open.sort((a, b) -> a.toString().compareTo(b.toString())); // deterministic for a given seed
        while (points > 0 && !open.isEmpty() && out.size() < maxSpells) {
            int k = groupSize(points, random);
            Identifier spell = open.remove(random.nextInt(open.size()));
            // Every group size comes from the 1/k^2 roll (review fix 2026-11-29: the last pick used to
            // absorb all remaining points); anything left over spills one point at a time below.
            int given = Math.min(spellMaxLevels.get(spell), k);
            out.put(spell, given);
            points -= given;
        }
        // "you need to use all 5 points" (user, 2026-11-29): whatever didn't fit spills one point at a
        // time into spells with room -- already-rolled spells first, then new ones, past the Tier - 2
        // limit if needed. Lost only if every spell is full.
        while (points > 0) {
            List<Identifier> roomy = new ArrayList<>();
            for (Map.Entry<Identifier, Integer> e : out.entrySet()) {
                if (e.getValue() < spellMaxLevels.get(e.getKey())) {
                    roomy.add(e.getKey());
                }
            }
            if (roomy.isEmpty()) {
                roomy.addAll(open);
            }
            if (roomy.isEmpty()) {
                break;
            }
            Identifier spell = roomy.get(random.nextInt(roomy.size()));
            open.remove(spell);
            out.merge(spell, 1, Integer::sum);
            points--;
        }
        return out;
    }
}
