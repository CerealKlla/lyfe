package com.github.cerealklla.lyfe.magician;

import java.util.List;

import com.github.cerealklla.lyfe.LyfeMod;

import net.minecraft.resources.Identifier;

/** Every spell this mod knows about -- kept separate from any one spell's own class since {@code magician.PlayerSpellProficiency}/{@code SpellCooldowns} are keyed generically by spell id. */
public final class SpellIds {

    public static final Identifier SPARK_OF_LIFE = Identifier.fromNamespaceAndPath(LyfeMod.MODID, "spark_of_life");

    /** Chain Lightning (design doc Section 29, built 2026-11-29). */
    public static final Identifier CHAIN_LIGHTNING = Identifier.fromNamespaceAndPath(LyfeMod.MODID, "chain_lightning");

    /** Fireball (design doc Section 31, built 2026-11-29). */
    public static final Identifier FIREBALL = Identifier.fromNamespaceAndPath(LyfeMod.MODID, "fireball");

    /**
     * Every known spell id -- added 2026-10-20 for {@code menu.client.SpellsTab}, so a new spell needs
     * no changes there. Also the pool {@code FocusStatRoller#rollSpell} picks a Focus's granted spell
     * from, uniformly.
     */
    public static final List<Identifier> ALL = List.of(SPARK_OF_LIFE, CHAIN_LIGHTNING, FIREBALL);

    private SpellIds() {
    }

    /** The one place a spell's player-facing name lives (pure strings, safe on both sides) -- previously duplicated in {@code SpellsTab} and {@code ClientSpellProficiencyBarState}. */
    public static String displayName(Identifier spellId) {
        return switch (spellId.getPath()) {
            case "spark_of_life" -> "Spark of Life";
            case "chain_lightning" -> "Chain Lightning";
            case "fireball" -> "Fireball";
            default -> spellId.getPath();
        };
    }

    /** The spell's name with its Aspect level, e.g. "Chain Lightning +2" (design doc 30.1); plain name at +0. */
    public static String displayName(Identifier spellId, int aspectLevel) {
        return aspectLevel > 0 ? displayName(spellId) + " +" + aspectLevel : displayName(spellId);
    }

    /** One-line tooltip description, shared by every item that grants the spell. */
    public static String description(Identifier spellId) {
        return switch (spellId.getPath()) {
            case "spark_of_life" -> "Fires a bolt of light -- heals an ally or damages an enemy on hit.";
            case "chain_lightning" -> "Strikes the enemy in your sights, then arcs to nearby enemies.";
            case "fireball" -> "Hurls a ball of fire that sets its target ablaze.";
            default -> "";
        };
    }
}
