package com.github.cerealklla.lyfe.magician;

import java.util.List;
import java.util.Map;

/** Every known {@link Spell}, mirrors {@link SpellIds}' "every known X" shape. */
public final class Spells {

    public static final Spell SPARK_OF_LIFE = new Spell(SpellIds.SPARK_OF_LIFE,
            List.of(SpellEffects.HEAL_ORGANIC_ALLY_LIFE, SpellEffects.DAMAGE_ENEMY_ORGANIC_LIFE));

    /** Damage-only -- has no ALLY effect, so it can never be picked to heal (see {@link SpellCasting#pickSpellFor}). */
    public static final Spell CHAIN_LIGHTNING = new Spell(SpellIds.CHAIN_LIGHTNING,
            List.of(SpellEffects.DAMAGE_ENEMY_LIGHTNING));

    /** Damage-only, like Chain Lightning. */
    public static final Spell FIREBALL = new Spell(SpellIds.FIREBALL,
            List.of(SpellEffects.DAMAGE_ENEMY_FIRE));

    public static final Map<net.minecraft.resources.Identifier, Spell> ALL = Map.of(
            SPARK_OF_LIFE.id(), SPARK_OF_LIFE,
            CHAIN_LIGHTNING.id(), CHAIN_LIGHTNING,
            FIREBALL.id(), FIREBALL);

    private Spells() {
    }
}
