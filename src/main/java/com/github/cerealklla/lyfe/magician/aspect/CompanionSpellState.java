package com.github.cerealklla.lyfe.magician.aspect;

import com.github.cerealklla.lyfe.magician.PlayerSpellProficiency;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.entity.LivingEntity;

/**
 * Carries a Companion's Spell Aspects and its own spell mastery across summons (design doc Section
 * 30.3). A hired Tavern Companion is recreated from its token each time it's summoned, so these live on
 * the token between summons: captured when it's hired, dispelled or killed, restored when summoned.
 * Without this, its rolled Aspects and earned mastery would be lost on the first summon.
 */
public final class CompanionSpellState {

    private CompanionSpellState() {
    }

    public static CompoundTag capture(LivingEntity companion) {
        CompoundTag tag = new CompoundTag();
        companion.getExistingData(ModAttachments.SPELL_ASPECTS).ifPresent(aspects ->
                SpellAspects.CODEC.codec().encodeStart(NbtOps.INSTANCE, aspects).result().ifPresent(t -> tag.put("aspects", t)));
        companion.getExistingData(ModAttachments.PLAYER_SPELL_PROFICIENCY).ifPresent(progress ->
                PlayerSpellProficiency.CODEC.codec().encodeStart(NbtOps.INSTANCE, progress).result().ifPresent(t -> tag.put("mastery", t)));
        return tag;
    }

    private static final String ATTACHMENTS_KEY = "neoforge:attachments";
    private static final String[] SPELL_ATTACHMENT_KEYS = {"lyfe:spell_aspects", "lyfe:player_spell_proficiency"};

    /**
     * An Allay's bottle keeps its whole saved entity NBT. This copies just the live Allay's spell data
     * (Aspects + mastery) into that saved NBT, leaving everything else (health, position...) as it was --
     * used on death, where capturing the whole dead entity would be wrong (review fix 2026-11-29: an
     * Allay's death used to lose every paid mix and earned mastery since its last dispel, and let an
     * older Allay re-roll its Aspects by dying).
     */
    public static CompoundTag mergeSpellDataInto(CompoundTag savedState, LivingEntity allay,
                                                 net.minecraft.server.level.ServerLevel level) {
        CompoundTag live = com.github.cerealklla.lyfe.summoning.AllayCapture.capture(allay, level);
        CompoundTag liveAttachments = live.getCompound(ATTACHMENTS_KEY).orElse(null);
        if (liveAttachments == null) {
            return savedState;
        }
        CompoundTag merged = savedState.copy();
        CompoundTag attachments = merged.getCompound(ATTACHMENTS_KEY).orElseGet(CompoundTag::new);
        for (String key : SPELL_ATTACHMENT_KEYS) {
            net.minecraft.nbt.Tag value = liveAttachments.get(key);
            if (value != null) {
                attachments.put(key, value.copy());
            }
        }
        merged.put(ATTACHMENTS_KEY, attachments);
        return merged;
    }

    /**
     * After the player Saves a mix or unlocks an Aspect on a summoned Companion/Allay, writes its spell
     * data to the item that owns it right away (review fix 2026-11-29) -- so a paid-for change survives
     * even if the summon is later lost without a clean dispel.
     */
    public static void syncToOwnerItem(net.minecraft.server.level.ServerPlayer player, LivingEntity target) {
        if (target == player || !(target.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            var token = stack.get(com.github.cerealklla.lyfe.registration.ModItems.COMPANION_TOKEN_DATA.get());
            if (token != null && token.summonedCompanionId().filter(target.getUUID()::equals).isPresent()) {
                stack.set(com.github.cerealklla.lyfe.registration.ModItems.COMPANION_TOKEN_DATA.get(), token.withSpellState(capture(target)));
                return;
            }
            var bottle = stack.get(com.github.cerealklla.lyfe.registration.ModItems.ALLAY_BOTTLE_DATA.get());
            if (bottle != null && bottle.summonedAllayId().filter(target.getUUID()::equals).isPresent()) {
                stack.set(com.github.cerealklla.lyfe.registration.ModItems.ALLAY_BOTTLE_DATA.get(),
                        bottle.withSavedState(mergeSpellDataInto(bottle.savedState(), target, level)));
                return;
            }
        }
    }

    public static void restore(LivingEntity companion, CompoundTag tag) {
        if (tag == null) {
            return;
        }
        net.minecraft.nbt.Tag aspectsTag = tag.get("aspects");
        if (aspectsTag != null) {
            SpellAspects.CODEC.codec().parse(NbtOps.INSTANCE, aspectsTag).result()
                    .ifPresent(aspects -> companion.setData(ModAttachments.SPELL_ASPECTS, aspects));
        }
        net.minecraft.nbt.Tag masteryTag = tag.get("mastery");
        if (masteryTag != null) {
            PlayerSpellProficiency.CODEC.codec().parse(NbtOps.INSTANCE, masteryTag).result()
                    .ifPresent(progress -> companion.setData(ModAttachments.PLAYER_SPELL_PROFICIENCY, progress));
        }
    }
}
