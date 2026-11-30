package com.github.cerealklla.lyfe.magician.aspect;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import com.github.cerealklla.lyfe.magician.PlayerSpellProficiency;
import com.github.cerealklla.lyfe.magician.SpellIds;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Companion side of Spell Aspects (design doc Section 30.3): rolling a Companion's starting Aspects,
 * and deciding whose spell data a mixing-screen request is about (the player's own, or a summoned
 * Companion/Allay they own).
 */
public final class CompanionAspects {

    private CompanionAspects() {
    }

    /** Rolls once per NPC: a Companion that already has Aspect data (or mastery tracking) is left alone. */
    public static void rollIfNew(LivingEntity npc, int tavernTier, long seed) {
        if (npc.getExistingData(ModAttachments.SPELL_ASPECTS).isPresent()
                || npc.getExistingData(ModAttachments.PLAYER_SPELL_PROFICIENCY).isPresent()) {
            return;
        }
        // Mastery starts at 0 and is gained by casting (user: "a, mastery 0").
        npc.setData(ModAttachments.PLAYER_SPELL_PROFICIENCY, new PlayerSpellProficiency());
        SpellAspects aspects = new SpellAspects();
        Map<Identifier, Integer> maxLevels = new LinkedHashMap<>();
        for (Identifier spellId : SpellIds.ALL) {
            maxLevels.put(spellId, SpellAspectDefinitions.maxAspectLevel(spellId));
        }
        CompanionAspectRoll.roll(tavernTier, maxLevels, new Random(seed)).forEach((spellId, level) -> {
            List<Double> weights = new ArrayList<>();
            weights.add(1.0);
            for (int i = 0; i < level; i++) {
                weights.add(0.0);
            }
            aspects.set(spellId, level, weights);
        });
        npc.setData(ModAttachments.SPELL_ASPECTS, aspects);
    }

    /**
     * Whose spells a mixing-screen request targets: {@code entityId < 0} = the player; otherwise a live
     * Companion or Allay currently summoned by this player (anything else is refused with {@code null}).
     */
    public static LivingEntity resolveTarget(ServerPlayer player, int entityId) {
        if (entityId < 0) {
            return player;
        }
        Entity entity = player.level().getEntity(entityId);
        if (!(entity instanceof LivingEntity living) || !living.isAlive()) {
            return null;
        }
        UUID owner = living.getExistingData(ModAttachments.SUMMONED_COMPANION_OWNER).map(o -> o.playerId())
                .or(() -> living.getExistingData(ModAttachments.SUMMONED_ALLAY_OWNER).map(o -> o.playerId()))
                .orElse(null);
        return player.getUUID().equals(owner) ? living : null;
    }
}
