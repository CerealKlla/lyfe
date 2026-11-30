package com.github.cerealklla.lyfe.magician.aspect;

import java.util.ArrayList;
import java.util.List;

import com.github.cerealklla.lyfe.magician.MagicianListener;
import com.github.cerealklla.lyfe.magician.SpellCasting;
import com.github.cerealklla.lyfe.magician.SpellIds;
import com.github.cerealklla.lyfe.magician.SpellProficiencyCurve;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;

/**
 * Server side of the player's Spell Aspects actions (design doc Section 30): unlocking the next
 * Aspect by resetting a mastery-25 spell, and Saving a new mix. Every request is re-validated here --
 * the client only sends intent.
 */
public final class SpellAspectService {

    private SpellAspectService() {
    }

    /**
     * "Reset mastery to zero by unlocking an additional 'Aspect' of the spell" (30): only at mastery 25,
     * and only while the spell has a next Aspect defined. Everything mastery-driven resets with it (30.1,
     * 30.7); Magician's level is unaffected (see MagicianListener#syncLevelToProficiencySum).
     */
    public static void unlockNext(ServerPlayer player, int targetEntityId, Identifier spellId) {
        net.minecraft.world.entity.LivingEntity target = CompanionAspects.resolveTarget(player, targetEntityId);
        if (target == null || !SpellIds.ALL.contains(spellId)) {
            return;
        }
        var proficiency = target.getData(ModAttachments.PLAYER_SPELL_PROFICIENCY);
        var aspects = target.getData(ModAttachments.SPELL_ASPECTS);
        String name = SpellIds.displayName(spellId);
        if (SpellCasting.proficiencyLevel(target, spellId) < SpellProficiencyCurve.MAX_LEVEL) {
            player.sendSystemMessage(Component.literal(name + " must reach mastery " + SpellProficiencyCurve.MAX_LEVEL + " first."));
            return;
        }
        if (!SpellAspectDefinitions.hasNextAspect(spellId, aspects.level(spellId))) {
            player.sendSystemMessage(Component.literal(name + " has no further Aspects."));
            return;
        }
        aspects.unlockNext(spellId);
        proficiency.reset(spellId);
        target.syncData(ModAttachments.SPELL_ASPECTS);
        target.syncData(ModAttachments.PLAYER_SPELL_PROFICIENCY);
        if (target == player) {
            MagicianListener.resyncMagician(player);
        }
        CompanionSpellState.syncToOwnerItem(player, target);
        player.sendSystemMessage(Component.literal(name + " is now " + SpellIds.displayName(spellId, aspects.level(spellId))
                + " -- mastery reset to 0."));
    }

    /**
     * Saves a new mix ("a 'Save' button which locks in the changes", 30.2). Free at +1; from +2 a
     * 1-hour real-time cooldown between Saves; from +3 also 500 x 2^(N-3) gold nuggets, taken from the
     * Coin Purse/loose nuggets when Yconomics is installed, otherwise loose nuggets only. An unchanged
     * mix costs nothing and does nothing.
     */
    public static void saveMix(ServerPlayer player, int targetEntityId, Identifier spellId, List<Double> requested) {
        net.minecraft.world.entity.LivingEntity target = CompanionAspects.resolveTarget(player, targetEntityId);
        if (target == null) {
            return;
        }
        var aspects = target.getData(ModAttachments.SPELL_ASPECTS);
        SpellAspects.Entry entry = aspects.get(spellId);
        String name = SpellIds.displayName(spellId, entry.level());
        if (entry.level() <= 0 || requested.size() != entry.level() + 1) {
            return;
        }
        List<Double> weights = normalize(requested);
        if (weights == null) {
            return;
        }
        if (sameMix(weights, entry.weights())) {
            return;
        }
        long now = System.currentTimeMillis();
        long wait = AspectSaveCost.remainingCooldownMillis(entry.level(), entry.lastSaveMillis(), now);
        if (wait > 0) {
            long minutes = (wait + 59_999) / 60_000;
            player.sendSystemMessage(Component.literal(name + " can be re-mixed again in " + minutes + " min."));
            return;
        }
        int gold = AspectSaveCost.goldNuggets(entry.level());
        if (gold > 0 && !withdrawGold(player, gold)) {
            player.sendSystemMessage(Component.literal("Saving this mix costs " + gold + " gold nuggets."));
            return;
        }
        aspects.saveMix(spellId, weights, now);
        target.syncData(ModAttachments.SPELL_ASPECTS);
        CompanionSpellState.syncToOwnerItem(player, target);
        player.sendSystemMessage(Component.literal(name + " mix saved" + (gold > 0 ? " (" + gold + " gold nuggets)." : ".")));
    }

    /** Clamps negatives and rescales to sum 1; {@code null} if the request is unusable. */
    static List<Double> normalize(List<Double> requested) {
        double sum = 0;
        List<Double> out = new ArrayList<>(requested.size());
        for (Double w : requested) {
            // Review fix 2026-11-29: anything non-finite (NaN, Infinity) rejects the whole request -- an
            // Infinity used to normalize to NaN, and NaN damage makes a mob unkillable.
            if (w == null || !Double.isFinite(w)) {
                return null;
            }
            double v = Math.max(0.0, w);
            out.add(v);
            sum += v;
        }
        if (sum <= 1e-9) {
            return null;
        }
        for (int i = 0; i < out.size(); i++) {
            out.set(i, out.get(i) / sum);
        }
        return out;
    }

    private static boolean sameMix(List<Double> a, List<Double> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (Math.abs(a.get(i) - b.get(i)) > 1e-4) {
                return false;
            }
        }
        return true;
    }

    private static boolean withdrawGold(Player player, int amount) {
        if (ModList.get().isLoaded("yconomics")) {
            return YconomicsGoldBridge.balance(player) >= amount && YconomicsGoldBridge.withdraw(player, amount);
        }
        var inventory = player.getInventory();
        int have = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.is(Items.GOLD_NUGGET)) {
                have += stack.getCount();
            }
        }
        if (have < amount) {
            return false;
        }
        int left = amount;
        for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.is(Items.GOLD_NUGGET)) {
                int take = Math.min(left, stack.getCount());
                stack.shrink(take);
                left -= take;
            }
        }
        return true;
    }
}
