package com.github.cerealklla.lyfe.magician.aspect;

import net.minecraft.world.entity.player.Player;

/**
 * The only class in Spell Aspects that references Yconomics (an optional dependency) -- only ever
 * reached behind {@code ModList.isLoaded("yconomics")}, same isolation rule as the Merchant skill.
 */
final class YconomicsGoldBridge {

    private YconomicsGoldBridge() {
    }

    static int balance(Player player) {
        return com.github.cerealklla.yconomics.api.Yconomics.getNuggetBalance(player);
    }

    static boolean withdraw(Player player, int amount) {
        return com.github.cerealklla.yconomics.api.Yconomics.withdrawNuggets(player, amount);
    }
}
