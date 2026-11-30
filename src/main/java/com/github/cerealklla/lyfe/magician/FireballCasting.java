package com.github.cerealklla.lyfe.magician;

import com.github.cerealklla.lyfe.api.Lyfe;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Fireball's cast (design doc Section 31, built 2026-11-29): a travelling, gravity-affected projectile
 * like Spark of Life's, fired along the caster's look direction. Damage is fixed at cast time from the
 * granting item's Tier ({@link #damageForTier}), so flight time never changes it. Same two cooldowns as
 * every spell: its own per-spell one on {@link SpellCooldowns}, plus the global Casting Speed gate.
 */
public final class FireballCasting {

    /** "Speed about a fully drawn bow's at every Tier" -- vanilla's full-draw arrow speed. */
    static final float LAUNCH_SPEED = 3.0F;

    private FireballCasting() {
    }

    /** Spark of Life + 2 at every Tier: 5 HP at Tier 1, +1 per Tier (design doc Section 31). Any Tier is accepted. */
    public static int damageForTier(int tier) {
        return tier + 4;
    }

    public static SparkOfLifeCasting.CastResult attemptCast(LivingEntity caster) {
        if (!(caster.level() instanceof ServerLevel level)) {
            return SparkOfLifeCasting.CastResult.ON_COOLDOWN;
        }
        long now = level.getGameTime();
        var cooldowns = caster.getData(ModAttachments.SPELL_COOLDOWNS);
        if (cooldowns.isOnCooldown(SpellIds.FIREBALL, now) || cooldowns.isGloballyOnCooldown(now)) {
            return SparkOfLifeCasting.CastResult.ON_COOLDOWN;
        }
        int mastery = SpellCasting.proficiencyLevel(caster, SpellIds.FIREBALL);
        if (!Lyfe.spendMana(caster, SpellProficiencyCurve.manaCost(SpellIds.FIREBALL, mastery))) {
            return SparkOfLifeCasting.CastResult.NOT_ENOUGH_MANA;
        }
        cooldowns.startCooldown(SpellIds.FIREBALL, now, SpellProficiencyCurve.cooldownTicks(SpellIds.FIREBALL, mastery));
        cooldowns.startGlobalCooldown(now, CastingSpeed.ticksFor(caster));

        FireballProjectile projectile = new FireballProjectile(level, caster);
        projectile.setDamage(damageForTier(SpellCasting.grantingTier(caster, SpellIds.FIREBALL)));
        projectile.setAspects(com.github.cerealklla.lyfe.magician.aspect.AspectBonuses.of(caster, SpellIds.FIREBALL));
        projectile.shootFromRotation(caster, caster.getXRot(), caster.getYRot(), 0.0F, LAUNCH_SPEED, 0.0F);
        level.addFreshEntity(projectile);
        level.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.8F, 1.1F);
        return SparkOfLifeCasting.CastResult.SUCCESS;
    }
}
