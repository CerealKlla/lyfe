package com.github.cerealklla.lyfe.magician;

import com.github.cerealklla.lyfe.combat.TagEffectivenessTable;
import com.github.cerealklla.lyfe.registration.ModEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Fireball's projectile (design doc Section 31). Same {@link ThrowableItemProjectile} base as {@link
 * SparkOfLifeProjectile} (gravity arc, one simple hit), rendered as a vanilla Fire Charge with a flame
 * and smoke trail.
 *
 * <ul>
 *   <li>On an enemy: the damage fixed at cast time, plus a 2-second burn ("base burn duration will
 *       always be 2 seconds").</li>
 *   <li>On terrain: never breaks blocks. If the block it hit is flammable (wood etc.) it lights a fire
 *       on the struck face ("Wood can catch fire, but no block explosion like ghasts"). Keeping protected
 *       settlement blocks from burning away is Protectyons' job, not this class's.</li>
 * </ul>
 * Discards itself on any hit, entity or block -- see {@link SparkOfLifeProjectile#onHitBlock}'s doc for
 * the real incident that rule comes from. Spell Proficiency: +1 per cast that lands damage.
 */
public final class FireballProjectile extends ThrowableItemProjectile {

    /** Seconds of vanilla fire every hit applies, before any Aspect bonus. */
    public static final int BASE_BURN_SECONDS = 2;

    private int fixedDamage;

    public FireballProjectile(EntityType<FireballProjectile> type, Level level) {
        super(type, level);
    }

    public FireballProjectile(Level level, LivingEntity owner) {
        super(ModEntities.FIREBALL_PROJECTILE.get(), owner, level, new ItemStack(Items.FIRE_CHARGE));
    }

    public void setDamage(int damage) {
        this.fixedDamage = damage;
    }

    // Spell Aspects (design doc 30.6 / 31.3), fixed at cast time.
    private com.github.cerealklla.lyfe.magician.aspect.AspectBonuses aspects;

    public void setAspects(com.github.cerealklla.lyfe.magician.aspect.AspectBonuses aspects) {
        this.aspects = aspects;
    }

    private double aspect(int corner) {
        return aspects == null ? 0.0 : aspects.get(corner);
    }

    /** Damage of a direct hit, with the Flat Damage Aspect. */
    private float directDamage() {
        return fixedDamage + (float) aspect(com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.FB_FLAT_DAMAGE);
    }

    /**
     * Damage AoE Aspect (design doc 31.3): on any impact, every enemy in the radius around the impact
     * point -- other than the one hit directly -- takes one hit of half the direct damage, and no burn
     * ("An Enemy in the AoE takes 1 damage application, even if there is a time component").
     */
    private void applyAreaOfEffect(LivingEntity caster, LivingEntity directTarget) {
        double radius = aspect(com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.FB_AOE);
        if (radius <= 0.0) {
            return;
        }
        var box = getBoundingBox().inflate(radius);
        for (LivingEntity other : level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != directTarget && e.isAlive() && e.distanceToSqr(this) <= radius * radius)) {
            for (SpellEffect effect : Spells.FIREBALL.effects()) {
                if (SpellTargeting.matches(effect.targetList(), caster, other)
                        && TagEffectivenessTable.multiplierFor(effect.combinedTags(), other) > 0.0F) {
                    effect.apply(caster, other, directDamage() * 0.5F, this);
                }
            }
        }
    }

    @Override
    protected Item getDefaultItem() {
        return Items.FIRE_CHARGE;
    }

    // Saved so a fireball still in flight when its chunk unloads keeps its damage (review fix 2026-11-29;
    // Aspect bonuses aren't saved -- a reloaded fireball hits at its base damage).
    @Override
    protected void addAdditionalSaveData(net.minecraft.world.level.storage.ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putInt("LyfeDamage", fixedDamage);
    }

    @Override
    protected void readAdditionalSaveData(net.minecraft.world.level.storage.ValueInput input) {
        super.readAdditionalSaveData(input);
        fixedDamage = input.getIntOr("LyfeDamage", 0);
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel serverLevel && !isRemoved()) {
            serverLevel.sendParticles(ParticleTypes.FLAME, getX(), getY(), getZ(), 1, 0.05, 0.05, 0.05, 0.0);
            serverLevel.sendParticles(ParticleTypes.SMOKE, getX(), getY(), getZ(), 1, 0.05, 0.05, 0.05, 0.0);
        }
    }

    private void impactBurst() {
        if (level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.FLAME, getX(), getY(), getZ(), 12, 0.2, 0.2, 0.2, 0.03);
            serverLevel.playSound(null, getX(), getY(), getZ(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.7F, 1.2F);
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult hitResult) {
        super.onHitBlock(hitResult);
        if (level().isClientSide()) {
            return;
        }
        BlockPos hitPos = hitResult.getBlockPos();
        BlockState hitState = level().getBlockState(hitPos);
        BlockPos firePos = hitPos.relative(hitResult.getDirection());
        if (hitState.isFlammable(level(), hitPos, hitResult.getDirection())
                && level().getBlockState(firePos).isAir()
                && BaseFireBlock.canBePlacedAt(level(), firePos, hitResult.getDirection())) {
            level().setBlockAndUpdate(firePos, BaseFireBlock.getState(level(), firePos));
        }
        if (getOwner() instanceof LivingEntity caster) {
            applyAreaOfEffect(caster, null);
        }
        impactBurst();
        discard();
    }

    @Override
    protected void onHitEntity(EntityHitResult hitResult) {
        if (level().isClientSide()) {
            return;
        }
        if (!(hitResult.getEntity() instanceof LivingEntity target) || !(getOwner() instanceof LivingEntity caster)) {
            discard();
            return;
        }
        for (SpellEffect effect : Spells.FIREBALL.effects()) {
            if (!SpellTargeting.matches(effect.targetList(), caster, target)
                    || TagEffectivenessTable.multiplierFor(effect.combinedTags(), target) <= 0.0F) {
                continue;
            }
            if (effect.apply(caster, target, directDamage(), this)) {
                // Fixed 2 s base burn plus the Damage over Time Aspect (design doc 31).
                target.igniteForSeconds(BASE_BURN_SECONDS
                        + (float) aspect(com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.FB_DOT));
                MagicianListener.grantProgressAny(caster, SpellIds.FIREBALL, SpellProficiencyCurve.PROGRESS_PER_CAST);
            }
        }
        applyAreaOfEffect(caster, target);
        impactBurst();
        discard();
    }
}
