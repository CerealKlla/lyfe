package com.github.cerealklla.lyfe.magician;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import com.github.cerealklla.lyfe.api.Lyfe;
import com.github.cerealklla.lyfe.registration.ModAttachments;
import com.github.cerealklla.lyfe.registration.ModMobEffects;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Chain Lightning (design doc Section 29, built 2026-11-29) -- cast, bounce scheduling, Shocked
 * handling, and the visual arc. Numbers and the bounce-target rule live in {@link ChainLightningMath}.
 *
 * <p><b>Delivery is instant, bounces are not</b> (answer 6): the first target is struck the moment
 * the cast succeeds; each later bounce waits {@link ChainLightningMath#BOUNCE_DELAY_TICKS} (0.5 s).
 * Pending chains are held in {@link #ACTIVE} and advanced from the server tick -- one instance of
 * this class is registered on the NeoForge event bus for that.
 *
 * <p><b>Small and quiet, never vanilla lightning</b> (the original spec): no {@code LightningBolt}
 * entity is ever spawned. The bolt is a jagged line of electric-spark plus pale-blue dust particles
 * drawn between the two points, and the only sound is a positional, low-volume crackle at each hit
 * -- not vanilla's world-wide thunder.
 *
 * <p>Shares the same two cooldowns as Spark of Life: its own per-spell cooldown on {@link
 * SpellCooldowns} plus the spell-agnostic Casting Speed global gate.
 */
public final class ChainLightningCasting {

    private static final int MAX_ACTIVE_CHAINS = 512;
    private static final DustParticleOptions ARC_DUST = new DustParticleOptions(0x9FD8FF, 0.6F);
    private static final List<Chain> ACTIVE = new ArrayList<>();

    /** One cast's chain, still bouncing. Server-thread only. */
    private static final class Chain {
        final ServerLevel level;
        final LivingEntity caster;
        final float startingDamage;
        // Aspect-adjusted (design doc 30.6): Shocked-consume bonus and per-bounce damage change.
        float shockBonus = ChainLightningMath.SHOCKED_BONUS_DAMAGE;
        double perBounceChange = ChainLightningMath.BASE_PER_BOUNCE_CHANGE;
        LivingEntity current;
        Vec3 lastPoint;
        int hitIndex;
        int bouncesLeft;
        long nextHitTick;
        boolean progressGranted;

        Chain(ServerLevel level, LivingEntity caster, float startingDamage, int bounces) {
            this.level = level;
            this.caster = caster;
            this.startingDamage = startingDamage;
            this.bouncesLeft = bounces;
        }
    }

    /** Whether {@code caster} could cast Chain Lightning right now (cooldowns and mana only, no target check). */
    public static boolean canCast(LivingEntity caster) {
        return SpellCasting.isReady(caster, SpellIds.CHAIN_LIGHTNING);
    }

    /**
     * Attempts a cast. {@code explicitTarget} is the NPC path (a Guard's AI already picked its enemy);
     * {@code null} means "whatever the caster's crosshair is on," the player path. A cast with no valid
     * target costs nothing and starts no cooldown ({@code NO_TARGET}) -- unlike Spark of Life there's no
     * projectile to fire into empty air.
     */
    public static SparkOfLifeCasting.CastResult attemptCast(LivingEntity caster, LivingEntity explicitTarget) {
        if (!(caster.level() instanceof ServerLevel level)) {
            return SparkOfLifeCasting.CastResult.ON_COOLDOWN;
        }
        long now = level.getGameTime();
        var cooldowns = caster.getData(ModAttachments.SPELL_COOLDOWNS);
        if (cooldowns.isOnCooldown(SpellIds.CHAIN_LIGHTNING, now) || cooldowns.isGloballyOnCooldown(now)) {
            return SparkOfLifeCasting.CastResult.ON_COOLDOWN;
        }
        LivingEntity target = explicitTarget != null ? validExplicitTarget(caster, explicitTarget) : crosshairTarget(level, caster);
        if (target == null) {
            return SparkOfLifeCasting.CastResult.NO_TARGET;
        }
        int level0 = SpellCasting.proficiencyLevel(caster, SpellIds.CHAIN_LIGHTNING);
        if (!Lyfe.spendMana(caster, SpellProficiencyCurve.manaCost(SpellIds.CHAIN_LIGHTNING, level0))) {
            return SparkOfLifeCasting.CastResult.NOT_ENOUGH_MANA;
        }
        cooldowns.startCooldown(SpellIds.CHAIN_LIGHTNING, now, SpellProficiencyCurve.cooldownTicks(SpellIds.CHAIN_LIGHTNING, level0));
        cooldowns.startGlobalCooldown(now, CastingSpeed.ticksFor(caster));

        // Item Tier adds +1 HP per Tier above 1 to the first hit (design doc Section 31.1).
        float tierBonus = SpellCasting.grantingTier(caster, SpellIds.CHAIN_LIGHTNING) - 1;
        // Spell Aspects (design doc 30.6): each corner's bonus, already scaled by the saved mix.
        var aspects = com.github.cerealklla.lyfe.magician.aspect.AspectBonuses.of(caster, SpellIds.CHAIN_LIGHTNING);
        Chain chain = new Chain(level, caster,
                ChainLightningMath.startingDamage(level0, tierBonus + (float) aspects.get(com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.CL_DAMAGE)),
                ChainLightningMath.bounces(level0, (int) Math.round(aspects.get(com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.CL_BOUNCES))));
        chain.shockBonus += (float) aspects.get(com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.CL_SHOCK_BURST);
        chain.perBounceChange += aspects.get(com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.CL_FALLOFF) / 100.0;
        level.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 1.0F, 1.8F);
        strike(chain, target, caster.getEyePosition().add(caster.getViewVector(1.0F).scale(0.5)));
        if (chain.bouncesLeft > 0 && ACTIVE.size() < MAX_ACTIVE_CHAINS) {
            chain.nextHitTick = now + ChainLightningMath.BOUNCE_DELAY_TICKS;
            ACTIVE.add(chain);
        }
        return SparkOfLifeCasting.CastResult.SUCCESS;
    }

    private static boolean isEligible(LivingEntity caster, LivingEntity e) {
        return e != caster && e.isAlive() && SpellTargetCache.canSpellAffectEntity(caster, Spells.CHAIN_LIGHTNING, e);
    }

    private static LivingEntity validExplicitTarget(LivingEntity caster, LivingEntity target) {
        if (target.level() != caster.level() || !isEligible(caster, target)
                || caster.distanceToSqr(target) > ChainLightningMath.CAST_RANGE * ChainLightningMath.CAST_RANGE) {
            return null;
        }
        return target;
    }

    /** The nearest eligible enemy along the caster's look ray, stopping at the first solid block. Allies in the way are passed through, not hit. */
    private static LivingEntity crosshairTarget(ServerLevel level, LivingEntity caster) {
        Vec3 eye = caster.getEyePosition();
        Vec3 look = caster.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(ChainLightningMath.CAST_RANGE));
        BlockHitResult block = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        if (block.getType() != HitResult.Type.MISS) {
            end = block.getLocation();
        }
        AABB sweep = caster.getBoundingBox().expandTowards(look.scale(ChainLightningMath.CAST_RANGE)).inflate(1.0);
        LivingEntity best = null;
        double bestDistSqr = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, sweep, e -> isEligible(caster, e))) {
            Optional<Vec3> hit = e.getBoundingBox().inflate(0.3).clip(eye, end);
            if (hit.isPresent()) {
                double d = eye.distanceToSqr(hit.get());
                if (d < bestDistSqr) {
                    bestDistSqr = d;
                    best = e;
                }
            }
        }
        return best;
    }

    private static Vec3 center(LivingEntity e) {
        return new Vec3(e.getX(), e.getY(0.5), e.getZ());
    }

    private static boolean shocked(LivingEntity e) {
        return e.hasEffect(ModMobEffects.SHOCKED);
    }

    /**
     * One hit: draw the arc, deal falloff damage (+1 heart and consume Shocked when a bounce lands on
     * a Shocked target -- answer 5), and leave Shocked on the target. A hit that consumed Shocked
     * doesn't immediately re-apply it ("the debuff is consumed"), so a two-enemy chain alternates
     * rather than paying the bonus on every hit. Spell Proficiency progress: once per cast, on the
     * first hit that actually landed damage (see design doc 29.4).
     */
    private static void strike(Chain chain, LivingEntity target, Vec3 from) {
        Vec3 to = center(target);
        drawArc(chain.level, from, to);
        chain.level.playSound(null, to.x, to.y, to.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 0.5F, 1.7F);

        float damage = ChainLightningMath.hitDamage(chain.startingDamage, chain.hitIndex, chain.perBounceChange);
        boolean consumed = false;
        if (chain.hitIndex > 0 && shocked(target)) {
            target.removeEffect(ModMobEffects.SHOCKED);
            damage += chain.shockBonus;
            consumed = true;
        }
        boolean landed = SpellEffects.DAMAGE_ENEMY_LIGHTNING.apply(chain.caster, target, damage, null);
        if (!consumed && target.isAlive()) {
            target.addEffect(new MobEffectInstance(ModMobEffects.SHOCKED, ChainLightningMath.SHOCKED_DURATION_TICKS, 0, false, true));
        }
        if (landed && !chain.progressGranted) {
            chain.progressGranted = true;
            MagicianListener.grantProgressAny(chain.caster, SpellIds.CHAIN_LIGHTNING, SpellProficiencyCurve.PROGRESS_PER_CAST);
        }
        chain.current = target;
        chain.lastPoint = to;
        chain.hitIndex++;
    }

    /** A jagged line of particles from {@code from} to {@code to} -- "considerably smaller than actual lightning". */
    private static void drawArc(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        int steps = Math.max(4, (int) Math.ceil(delta.length() * 4.0));
        RandomSource random = level.getRandom();
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            double jitter = (i == 0 || i == steps) ? 0.0 : 0.18;
            double x = from.x + delta.x * t + (random.nextDouble() - 0.5) * 2.0 * jitter;
            double y = from.y + delta.y * t + (random.nextDouble() - 0.5) * 2.0 * jitter;
            double z = from.z + delta.z * t + (random.nextDouble() - 0.5) * 2.0 * jitter;
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
            level.sendParticles(ARC_DUST, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    /** Every eligible enemy within the bounce radius of {@code from} (line of sight required), nearest first, excluding {@code current}. */
    private static List<LivingEntity> bounceCandidates(Chain chain, Vec3 from) {
        double r = ChainLightningMath.BOUNCE_RADIUS;
        AABB box = new AABB(from.x - r, from.y - r, from.z - r, from.x + r, from.y + r, from.z + r);
        List<LivingEntity> found = chain.level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != chain.current && isEligible(chain.caster, e)
                        && center(e).distanceToSqr(from) < r * r
                        && chain.level.clip(new ClipContext(from, center(e), ClipContext.Block.COLLIDER,
                                ClipContext.Fluid.NONE, chain.caster)).getType() == HitResult.Type.MISS);
        found.sort(Comparator.comparingDouble(e -> center(e).distanceToSqr(from)));
        return found;
    }

    /** Advances one chain by one bounce. Returns {@code false} once it's finished. */
    private static boolean bounce(Chain chain) {
        if (!chain.caster.isAlive() || chain.caster.isRemoved()) {
            return false;
        }
        Vec3 from = chain.current.isAlive() && !chain.current.isRemoved() ? center(chain.current) : chain.lastPoint;
        LivingEntity next = ChainLightningMath.pickNext(bounceCandidates(chain, from), ChainLightningCasting::shocked, chain.current);
        if (!next.isAlive() || next.isRemoved() || next.level() != chain.level) {
            return false; // the last target died and nothing else is in range -- nothing left to bounce to
        }
        strike(chain, next, from);
        chain.bouncesLeft--;
        chain.nextHitTick = chain.level.getGameTime() + ChainLightningMath.BOUNCE_DELAY_TICKS;
        return chain.bouncesLeft > 0;
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        // Copy first: a bounce's damage can fire death events that cast/queue other chains.
        for (Chain chain : new ArrayList<>(ACTIVE)) {
            if (chain.level.getGameTime() < chain.nextHitTick) {
                continue;
            }
            boolean keep;
            try {
                keep = bounce(chain);
            } catch (RuntimeException e) {
                keep = false;
                com.github.cerealklla.lyfe.LyfeMod.LOGGER.warn("Chain Lightning bounce failed; ending that chain", e);
            }
            if (!keep) {
                ACTIVE.remove(chain);
            }
        }
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        ACTIVE.clear();
    }
}
