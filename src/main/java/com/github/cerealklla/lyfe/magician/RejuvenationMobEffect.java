package com.github.cerealklla.lyfe.magician;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

/**
 * Spark of Life's Heal over Time Aspect (design doc Section 30.6/31.3) as a real status effect -- user
 * rule: "for the actual 'over time' applications. I want them done by Buffs. The spell itself simply
 * applies the buffs to all applicable targets in the area." The spell applies it once; it then runs on
 * each entity like vanilla Regeneration, no spell-side tracking.
 *
 * <p>Always {@link #DURATION_TICKS} (5 s). Heals {@code (amplifier + 1) / 5} HP once a second, so the
 * total over the full duration is {@code amplifier + 1} HP -- {@link #amplifierFor} maps a wanted total
 * to an amplifier (1 HP steps).
 */
public final class RejuvenationMobEffect extends MobEffect {

    public static final int DURATION_TICKS = 100;

    public RejuvenationMobEffect(MobEffectCategory category, int color) {
        super(category, color);
    }

    /** Amplifier giving about {@code totalHp} over the effect's duration, or -1 if under half an HP. */
    public static int amplifierFor(double totalHp) {
        long rounded = Math.round(totalHp);
        return rounded < 1 ? -1 : (int) Math.min(255, rounded - 1);
    }

    @Override
    public boolean applyEffectTick(ServerLevel level, LivingEntity mob, int amplification) {
        if (mob.getHealth() < mob.getMaxHealth()) {
            mob.heal((amplification + 1) / 5.0F);
        }
        return true;
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int tickCount, int amplification) {
        return tickCount % 20 == 0;
    }
}
