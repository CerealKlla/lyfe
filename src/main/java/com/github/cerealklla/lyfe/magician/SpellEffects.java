package com.github.cerealklla.lyfe.magician;

import java.util.Set;

import com.github.cerealklla.lyfe.combat.TaggedEffectDamage;

/**
 * Every known {@link SpellEffect}, mirrors {@link SpellIds}' "every known X" shape. Both of Spark
 * of Life's effects -- replacing its original hardcoded heal/damage branches one-for-one (see
 * {@link SparkOfLifeProjectile}).
 */
public final class SpellEffects {

    /** Spark of Life's heal at item Tier {@code tier}: 2 HP at Tier 1, +0.5 per Tier (design doc Section 31.1). Any Tier is accepted, not just 1-5. */
    public static float sparkOfLifeHeal(int tier) {
        return 2.0F + 0.5F * (tier - 1);
    }

    public static final SpellEffect HEAL_ORGANIC_ALLY_LIFE = new SpellEffect(
            "heal_organic_ally_life", SpellEffect.TargetList.ALLY,
            Set.of("heal_organic"), Set.of("life"), "healed",
            (self, caster, target, magnitude, directCause) -> TaggedEffectDamage.receiveHeal(target, self.combinedTags(), magnitude));

    /**
     * Real bug fix, 2026-10-30 -- live report: casting Spark of Life was both damaging the caster's
     * own Nature Staff and granting Bo XP (a melee-only skill), and once that staff's durability hit
     * 0, spell damage stopped landing at all. Root cause: this used to build the damage source as
     * {@code target.damageSources().indirectMagic(caster, caster)} -- the CASTER as both the direct
     * and causing entity. Every "was this a genuine melee hit" check elsewhere in this codebase
     * (e.g. {@code craft.ProficiencyDurabilityListener}'s own Bo-Staff branch) keys off {@code
     * DamageSource#getDirectEntity() == attacker} specifically so a spell hit (an indirect source)
     * reads as NOT melee -- but a same-caster direct entity satisfied that check anyway, so a spell
     * hit silently masqueraded as a melee swing everywhere that pattern is used. Now takes the real
     * projectile ({@code directCause}, see {@code SparkOfLifeProjectile#onHitEntity}'s call site) as
     * the direct entity instead, same shape vanilla's own trident/arrow damage already uses.
     */
    public static final SpellEffect DAMAGE_ENEMY_ORGANIC_LIFE = new SpellEffect(
            "damage_enemy_organic_life", SpellEffect.TargetList.ENEMY,
            Set.of("damage_organic"), Set.of("life"), "damaged",
            (self, caster, target, magnitude, directCause) -> TaggedEffectDamage.receiveDamage(target,
                    target.damageSources().indirectMagic(directCause, caster), self.combinedTags(), magnitude));

    /**
     * Chain Lightning's only effect (design doc Section 29). No {@code damage_organic} tag -- lightning
     * isn't a life-magic effect, so unlike Spark of Life it is NOT hard-blocked against non-organic
     * targets; the {@code lightning} affinity has no {@code combat.TagEffectivenessTable} entry yet
     * (100% against everything), it's there so a future weakness/resistance or Rune can key off it.
     *
     * <p>{@code directCause} is {@code null} here (a lightning arc has no projectile entity) -- the
     * caster is still the causing entity, so player attribution (kill credit, Terrytories' Friendly
     * immunity, Huntsman) all work, while {@code getDirectEntity() != caster} keeps it from reading as
     * a melee swing -- the exact bug {@link #DAMAGE_ENEMY_ORGANIC_LIFE}'s doc describes. The target's
     * hurt-invulnerability window is cleared first: bounces are 10 ticks apart, inside vanilla's
     * 20-tick window, so a re-strike on the same target would otherwise be reduced or dropped.
     */
    public static final SpellEffect DAMAGE_ENEMY_LIGHTNING = new SpellEffect(
            "damage_enemy_lightning", SpellEffect.TargetList.ENEMY,
            Set.of(), Set.of("lightning"), "damaged",
            (self, caster, target, magnitude, directCause) -> {
                target.invulnerableTime = 0;
                return TaggedEffectDamage.receiveDamage(target,
                        target.damageSources().indirectMagic(directCause, caster), self.combinedTags(), magnitude);
            });

    /**
     * Fireball's only effect (design doc Section 31). Like Chain Lightning, no {@code damage_organic}
     * restriction; {@code fire} affinity has no {@code TagEffectivenessTable} entry yet. Caster-attributed
     * with the projectile as the direct entity, same shape as Spark of Life's. The fixed 2-second burn is
     * applied separately by {@code FireballProjectile} as vanilla fire (fire-immune mobs ignore it as usual).
     */
    public static final SpellEffect DAMAGE_ENEMY_FIRE = new SpellEffect(
            "damage_enemy_fire", SpellEffect.TargetList.ENEMY,
            Set.of(), Set.of("fire"), "damaged",
            (self, caster, target, magnitude, directCause) -> TaggedEffectDamage.receiveDamage(target,
                    target.damageSources().indirectMagic(directCause, caster), self.combinedTags(), magnitude));

    private SpellEffects() {
    }
}
