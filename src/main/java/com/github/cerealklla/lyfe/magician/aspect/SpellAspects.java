package com.github.cerealklla.lyfe.magician.aspect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;

/**
 * One caster's Spell Aspects state (design doc Section 30), per spell: its Aspect level (the "+N"),
 * the saved mix (one weight per unlocked corner, summing to 1), and when the mix was last Saved
 * (real-world epoch millis, for the +2-and-up Save cooldown). Attached to any LivingEntity -- players
 * now, Guards and Companions in later slices.
 *
 * <p>{@code fixedMastery} is for NPCs whose mastery is set rather than earned (Guards' Spell Mastery
 * Training, Section 30.4); -1 means "not fixed".
 */
public final class SpellAspects {

    public record Entry(int level, List<Double> weights, long lastSaveMillis) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("level").forGetter(Entry::level),
                Codec.DOUBLE.listOf().fieldOf("weights").forGetter(Entry::weights),
                Codec.LONG.optionalFieldOf("last_save_millis", 0L).forGetter(Entry::lastSaveMillis)
        ).apply(i, Entry::new));

        static final Entry NONE = new Entry(0, List.of(1.0), 0L);

        /** Weight of corner {@code index}, 0 if not unlocked or the spell is still +0. */
        public double weight(int index) {
            return level <= 0 || index >= weights.size() ? 0.0 : weights.get(index);
        }
    }

    public static final MapCodec<SpellAspects> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.unboundedMap(Identifier.CODEC, Entry.CODEC).fieldOf("spells").forGetter(a -> a.spells),
            Codec.INT.optionalFieldOf("fixed_mastery", -1).forGetter(a -> a.fixedMastery)
    ).apply(i, SpellAspects::new));

    private final Map<Identifier, Entry> spells;
    private int fixedMastery;

    public SpellAspects() {
        this(new HashMap<>(), -1);
    }

    private SpellAspects(Map<Identifier, Entry> spells, int fixedMastery) {
        this.spells = new HashMap<>(spells);
        this.fixedMastery = fixedMastery;
    }

    public Entry get(Identifier spellId) {
        return spells.getOrDefault(spellId, Entry.NONE);
    }

    public int level(Identifier spellId) {
        return get(spellId).level();
    }

    /** Sum of Aspect levels across every spell (feeds Magician's level, see MagicianListener). */
    public int totalLevels() {
        int sum = 0;
        for (Entry e : spells.values()) {
            sum += e.level();
        }
        return sum;
    }

    /**
     * Unlocks the next Aspect: level +1, and the new corner starts at weight 0 so the saved mix is
     * unchanged -- except going from +0 to +1, where the dot starts fully on corner 0 (the spell's
     * primary stat), the closest thing to the base spell.
     */
    public void unlockNext(Identifier spellId) {
        Entry e = get(spellId);
        List<Double> weights = new ArrayList<>(e.level() == 0 ? List.of(1.0) : e.weights());
        weights.add(0.0);
        spells.put(spellId, new Entry(e.level() + 1, weights, e.lastSaveMillis()));
    }

    /** Sets an Aspect level directly with the given mix (NPC rolls). */
    public void set(Identifier spellId, int level, List<Double> weights) {
        spells.put(spellId, new Entry(level, List.copyOf(weights), get(spellId).lastSaveMillis()));
    }

    public void saveMix(Identifier spellId, List<Double> weights, long nowMillis) {
        Entry e = get(spellId);
        spells.put(spellId, new Entry(e.level(), List.copyOf(weights), nowMillis));
    }

    public int fixedMastery() {
        return fixedMastery;
    }

    public void setFixedMastery(int mastery) {
        this.fixedMastery = mastery;
    }
}
