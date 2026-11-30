package com.github.cerealklla.lyfe.craft;

import com.github.cerealklla.lyfe.magician.SpellIds;

import net.minecraft.resources.Identifier;

/**
 * The spell-staff families (design doc Section 31.2, user spec 2026-11-29: "I would like both a Staff
 * at all the same teirs as Nature Staff... Spark Staff (always grants Lightning), Ember Staff (Alwasy
 * grants Fireball)"). Every kind is a Nature Staff copy -- same Tier 1-5 melee stats, Max Mana/Mana
 * Regen while held, Bo skill -- differing only in the spell it grants, its look, and its own
 * per-server rolled crafting recipe (each kind's item ids are distinct, so {@code ServerRecipeStore}
 * rolls each separately). {@link NatureStaffLadder} holds the shared per-Tier numbers.
 */
public enum StaffKind {
    NATURE("nature_staff", "Nature Staff", SpellIds.SPARK_OF_LIFE),
    SPARK("spark_staff", "Spark Staff", SpellIds.CHAIN_LIGHTNING),
    EMBER("ember_staff", "Ember Staff", SpellIds.FIREBALL);

    private final String idPrefix;
    private final String displayName;
    private final Identifier spellId;

    StaffKind(String idPrefix, String displayName, Identifier spellId) {
        this.idPrefix = idPrefix;
        this.displayName = displayName;
        this.spellId = spellId;
    }

    public String idPrefix() {
        return idPrefix;
    }

    public String displayName() {
        return displayName;
    }

    /** The one spell this staff always grants. */
    public Identifier spellId() {
        return spellId;
    }
}
