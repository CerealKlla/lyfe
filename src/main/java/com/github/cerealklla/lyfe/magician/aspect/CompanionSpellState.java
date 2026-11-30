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
