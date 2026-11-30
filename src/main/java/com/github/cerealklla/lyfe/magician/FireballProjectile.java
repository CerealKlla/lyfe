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

    @Override
    protected Item getDefaultItem() {
        return Items.FIRE_CHARGE;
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
            if (effect.apply(caster, target, fixedDamage, this)) {
                target.igniteForSeconds(BASE_BURN_SECONDS);
                if (caster instanceof ServerPlayer player) {
                    MagicianListener.grantProgress(player, SpellIds.FIREBALL, SpellProficiencyCurve.PROGRESS_PER_CAST);
                }
            }
        }
        impactBurst();
        discard();
    }
}
