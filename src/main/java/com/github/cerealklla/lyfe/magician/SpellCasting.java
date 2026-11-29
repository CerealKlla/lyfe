package com.github.cerealklla.lyfe.magician;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.github.cerealklla.lyfe.api.Lyfe;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Spell-id-generic casting (added 2026-11-29 with Chain Lightning, the second spell): one entry
 * point that dispatches to each spell's own casting class, plus the "which spells does this caster
 * have" and "which one should an NPC use on this target" rules.
 *
 * <p><b>NPC spell choice</b> (design doc Section 29, answer 8: "any guard holding any item which
 * grants them access to any spell should be able to use any spell they have, prioritizing healing <
 * 50% over damaging enemies"). The heal-first priority is the caller's (Settlemynts'
 * {@code GuardSpellCastGoal}); this class only answers "which of my spells can do something to that
 * target right now." {@link #NPC_PRIORITY} lists the damage-only spell first, so a caster with both
 * attacks with Chain Lightning and keeps Spark of Life -- its only heal -- off cooldown for allies,
 * falling back to Spark of Life when Chain Lightning is on cooldown. (How to choose between two
 * attack spells was never specified -- see design doc 29.4.)
 */
public final class SpellCasting {

    /** Try order for {@link #pickSpellFor}. An ally can only ever match a spell with an ALLY effect, so for heals this is effectively "Spark of Life". */
    private static final List<Identifier> NPC_PRIORITY = List.of(SpellIds.CHAIN_LIGHTNING, SpellIds.SPARK_OF_LIFE);

    private SpellCasting() {
    }

    /** A player's tracked Proficiency level for {@code spellId}; NPCs always read a flat 1 (explicit spec, Section 24). */
    public static int proficiencyLevel(LivingEntity caster, Identifier spellId) {
        if (caster instanceof ServerPlayer player) {
            return SpellProficiencyCurve.levelForProgress(player.getData(ModAttachments.PLAYER_SPELL_PROFICIENCY).progress(spellId));
        }
        return 1;
    }

    /** Off both cooldowns (per-spell and global) and has enough mana for {@code spellId}. */
    public static boolean isReady(LivingEntity caster, Identifier spellId) {
        if (!(caster.level() instanceof Level level)) {
            return false;
        }
        long now = level.getGameTime();
        var cooldowns = caster.getData(ModAttachments.SPELL_COOLDOWNS);
        if (cooldowns.isOnCooldown(spellId, now) || cooldowns.isGloballyOnCooldown(now)) {
            return false;
        }
        return Lyfe.getCurrentMana(caster) >= SpellProficiencyCurve.manaCost(spellId, proficiencyLevel(caster, spellId));
    }

    /**
     * Casts {@code spellId}. {@code target} is only used by spells that strike a target directly
     * (Chain Lightning); Spark of Life fires along the caster's look direction regardless.
     */
    public static SparkOfLifeCasting.CastResult attemptCast(LivingEntity caster, Identifier spellId, LivingEntity target) {
        if (SpellIds.CHAIN_LIGHTNING.equals(spellId)) {
            return ChainLightningCasting.attemptCast(caster, target);
        }
        return SparkOfLifeCasting.attemptCast(caster);
    }

    /** The spells {@code caster}'s held items grant: a mainhand Nature Staff gives Spark of Life, an offhand Focus gives its rolled spell. */
    public static List<Identifier> availableSpells(LivingEntity caster) {
        List<Identifier> spells = new ArrayList<>(2);
        if (caster.getMainHandItem().getItem() instanceof NatureStaffItem) {
            spells.add(SpellIds.SPARK_OF_LIFE);
        }
        FocusData focus = FocusItem.dataOf(caster.getOffhandItem());
        if (focus != null && focus.grantedSpellId().isPresent() && !spells.contains(focus.grantedSpellId().get())) {
            spells.add(focus.grantedSpellId().get());
        }
        return spells;
    }

    /**
     * The first of {@code caster}'s available spells (in {@link #NPC_PRIORITY} order) that could
     * affect {@code target}, and -- when {@code mustBeReady} -- is off cooldown with enough mana.
     */
    public static Optional<Identifier> pickSpellFor(LivingEntity caster, LivingEntity target, boolean mustBeReady) {
        List<Identifier> available = availableSpells(caster);
        for (Identifier spellId : NPC_PRIORITY) {
            if (!available.contains(spellId)) {
                continue;
            }
            Spell spell = Spells.ALL.get(spellId);
            if (spell == null || !SpellTargetCache.canSpellAffectEntity(caster, spell, target)) {
                continue;
            }
            if (!mustBeReady || isReady(caster, spellId)) {
                return Optional.of(spellId);
            }
        }
        return Optional.empty();
    }

    /**
     * A player's item-triggered cast (Nature Staff right-click, Focus shift+right-click) with chat
     * feedback and the cosmetic hotbar cooldown swipe -- shared so the two items can't drift apart.
     * Server side only; the caller handles the client-side {@code CONSUME}.
     */
    public static InteractionResult castFromItem(Player player, InteractionHand hand, Identifier spellId) {
        String name = SpellIds.displayName(spellId);
        SparkOfLifeCasting.CastResult result = attemptCast(player, spellId, null);
        switch (result) {
            case SUCCESS -> {
                // Cosmetic only -- casting is enforced by SpellCooldowns, not vanilla's cooldown map.
                int cooldownTicks = SpellProficiencyCurve.cooldownTicks(spellId, proficiencyLevel(player, spellId));
                player.getCooldowns().addCooldown(player.getItemInHand(hand), cooldownTicks);
                return InteractionResult.SUCCESS;
            }
            case ON_COOLDOWN -> player.sendSystemMessage(Component.literal(name + " is still on cooldown."));
            case NOT_ENOUGH_MANA -> player.sendSystemMessage(Component.literal("Not enough mana to cast " + name + "."));
            case NO_TARGET -> player.sendSystemMessage(Component.literal("No enemy in sight for " + name + "."));
        }
        return InteractionResult.FAIL;
    }
}
