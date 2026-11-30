package com.github.cerealklla.lyfe.magician.aspect;

import java.util.List;

import com.github.cerealklla.lyfe.magician.SpellCasting;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

/**
 * A caster's live Aspect bonus for one spell at cast time: each corner's full-weight value (from
 * {@link SpellAspectDefinitions}) times the dot's weight on it. Everything is 0 for a +0 spell or a
 * caster with no Aspect data, so spells can add these unconditionally.
 */
public final class AspectBonuses {

    private static final AspectBonuses NONE = new AspectBonuses(0, new double[0]);

    private final int aspectLevel;
    private final double[] bonus;

    private AspectBonuses(int aspectLevel, double[] bonus) {
        this.aspectLevel = aspectLevel;
        this.bonus = bonus;
    }

    public static AspectBonuses of(LivingEntity caster, Identifier spellId) {
        SpellAspects data = caster.getExistingData(ModAttachments.SPELL_ASPECTS).orElse(null);
        if (data == null) {
            return NONE;
        }
        SpellAspects.Entry entry = data.get(spellId);
        if (entry.level() <= 0) {
            return NONE;
        }
        int mastery = SpellCasting.proficiencyLevel(caster, spellId);
        List<SpellAspectDefinitions.Corner> corners = SpellAspectDefinitions.corners(spellId);
        double[] out = new double[corners.size()];
        for (int i = 0; i < corners.size() && i <= entry.level(); i++) {
            out[i] = entry.weight(i) * corners.get(i).value(entry.level(), mastery);
        }
        return new AspectBonuses(entry.level(), out);
    }

    public int aspectLevel() {
        return aspectLevel;
    }

    /** Bonus for corner {@code index} (0 if locked or out of range). */
    public double get(int index) {
        return index < bonus.length ? bonus[index] : 0.0;
    }
}
