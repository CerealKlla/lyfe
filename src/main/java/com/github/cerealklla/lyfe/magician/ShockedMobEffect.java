package com.github.cerealklla.lyfe.magician;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * "Shocked" (design doc Section 29, user spec 2026-11-29): left on every target a Chain Lightning
 * hit lands on. A pure marker -- no attribute modifiers, no per-tick behavior, same shape as {@code
 * reincarnation.SummoningSicknessMobEffect}. Its only consumer is {@link ChainLightningCasting}: a
 * Shocked target is passed over when picking a bounce target unless nothing un-Shocked is in range,
 * and a bounce that lands on a Shocked target consumes it for +1 heart of extra damage.
 */
public final class ShockedMobEffect extends MobEffect {

    public ShockedMobEffect(MobEffectCategory category, int color) {
        super(category, color);
    }
}
