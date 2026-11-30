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
 * target right now." Spells are tried in hand order -- mainhand, then offhand (user, 2026-11-29: "Main
 * Hand -> Off hand", replacing the first build's fixed Chain-Lightning-before-Spark-of-Life order).
 */
public final class SpellCasting {

    private SpellCasting() {
    }

    /**
     * {@code caster}'s mastery (Proficiency level) for {@code spellId}: a player's tracked progress; an NPC
     * with a fixed mastery (Guards' Spell Mastery Training, design doc 30.4) reads that; an NPC with its
     * own tracked progress (Companions, 30.3) reads that; any other NPC reads a flat 1 (Section 24).
     * Works client-side too (the Spells screen), since both attachments are synced.
     */
    public static int proficiencyLevel(LivingEntity caster, Identifier spellId) {
        if (caster instanceof net.minecraft.world.entity.player.Player player) {
            return SpellProficiencyCurve.levelForProgress(player.getData(ModAttachments.PLAYER_SPELL_PROFICIENCY).progress(spellId));
        }
        var aspects = caster.getExistingData(ModAttachments.SPELL_ASPECTS).orElse(null);
        if (aspects != null && aspects.fixedMastery() >= 0) {
            return aspects.fixedMastery();
        }
        var progress = caster.getExistingData(ModAttachments.PLAYER_SPELL_PROFICIENCY).orElse(null);
        if (progress != null) {
            return SpellProficiencyCurve.levelForProgress(progress.progress(spellId));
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
        if (SpellIds.FIREBALL.equals(spellId)) {
            return FireballCasting.attemptCast(caster);
        }
        return SparkOfLifeCasting.attemptCast(caster);
    }

    /** The spell {@code stack} grants, if any: a staff's fixed spell, or a Focus's rolled one. */
    public static Optional<Identifier> spellGrantedBy(net.minecraft.world.item.ItemStack stack) {
        if (stack.getItem() instanceof NatureStaffItem staff) {
            return Optional.of(staff.kind().spellId());
        }
        FocusData focus = FocusItem.dataOf(stack);
        return focus == null ? Optional.empty() : focus.grantedSpellId();
    }

    /** The Tier of {@code stack} if it's a staff or Focus, else -1. */
    private static int itemTier(net.minecraft.world.item.ItemStack stack) {
        if (stack.getItem() instanceof NatureStaffItem staff) {
            return staff.tier();
        }
        if (stack.getItem() instanceof FocusItem focus) {
            return focus.tier();
        }
        return -1;
    }

    /**
     * The Tier of the item granting {@code caster} {@code spellId} -- mainhand checked first, then
     * offhand -- for each spell's Tier-scaled stats (design doc Section 31.1). Returns whatever Tier the
     * item really has: no spell or item type is assumed to start at any particular Tier (user rule,
     * 2026-11-29). Falls back to 1 only if no held item grants the spell at all.
     */
    public static int grantingTier(LivingEntity caster, Identifier spellId) {
        for (net.minecraft.world.item.ItemStack stack : List.of(caster.getMainHandItem(), caster.getOffhandItem())) {
            if (spellGrantedBy(stack).filter(spellId::equals).isPresent()) {
                int tier = itemTier(stack);
                if (tier >= 0) {
                    return tier;
                }
            }
        }
        return 1;
    }

    /**
     * The spells {@code caster}'s held items grant, mainhand first then offhand -- a staff or Focus in
     * either hand counts (a bound Allay holds its staff in the offhand). This order is also the NPC
     * attack order (design doc Section 31, user 2026-11-29: "Main Hand -> Off hand").
     */
    public static List<Identifier> availableSpells(LivingEntity caster) {
        List<Identifier> spells = new ArrayList<>(2);
        for (net.minecraft.world.item.ItemStack stack : List.of(caster.getMainHandItem(), caster.getOffhandItem())) {
            spellGrantedBy(stack).ifPresent(id -> {
                if (!spells.contains(id)) {
                    spells.add(id);
                }
            });
        }
        return spells;
    }

    /**
     * The first of {@code caster}'s available spells, in hand order (mainhand, then offhand), that
     * could affect {@code target} and -- when {@code mustBeReady} -- is off cooldown with enough mana.
     * Only a healing spell can match an ally, so the heal path naturally finds Spark of Life.
     */
    public static Optional<Identifier> pickSpellFor(LivingEntity caster, LivingEntity target, boolean mustBeReady) {
        for (Identifier spellId : availableSpells(caster)) {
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
