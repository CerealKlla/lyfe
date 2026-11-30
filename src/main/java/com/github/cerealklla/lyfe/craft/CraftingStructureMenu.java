package com.github.cerealklla.lyfe.craft;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.github.cerealklla.lyfe.api.Lyfe;
import com.github.cerealklla.lyfe.registration.ModAttachments;
import com.github.cerealklla.lyfe.research.PlayerResearch;
import com.github.cerealklla.lyfe.skill.Skills;
import com.github.cerealklla.lyfe.structure.FundingOption;
import com.github.cerealklla.lyfe.structure.StructureUpgradeFunding;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;

/**
 * A crafting structure's menu (design doc Section 19.6) -- **redesigned 2026-10-02 per explicit user
 * request** to mirror a villager-trade/recipe-book style UI instead of a manual ingredient-grid: the
 * player's known, tier-eligible recipes are listed (computed once here, server-side, and sent to the
 * client via {@code CraftingStructureBlockEntity#writeClientSideData}); selecting one shows its cost
 * on {@code CraftingStructureScreen}; "Craft" consumes directly from the player's own carried
 * inventory -- no manual ingredient placement, no output slot to manually collect from.
 */
public class CraftingStructureMenu extends AbstractContainerMenu {

    // Three funding options (2026-10-05, explicit user spec) -- see structure.FundingOption/
    // StructureUpgradeFunding for the actual cost rules. UPGRADE_BUTTON_ID kept as the original
    // name/id (now meaning "on-hand only") to minimize churn at existing call sites.
    public static final int UPGRADE_BUTTON_ID = 0;
    public static final int UPGRADE_MIX_BUTTON_ID = 1;
    public static final int UPGRADE_GOLD_BUTTON_ID = 2;
    private static final int CRAFT_RECIPE_BUTTON_BASE = 100;

    // Main-inventory-only crafting (2026-10-03, user request): confirmed via the real decompiled
    // Inventory.java that player.getInventory().getContainerSize() spans the hotbar (0-8) + main
    // inventory (9-35) AND equipped armor/offhand (36+, via EQUIPMENT_SLOT_MAPPING) all in one
    // transparent range -- scanning/consuming the full range (the old behavior) could silently eat a
    // sword sitting in the hotbar or the armor a player is wearing, and critically could also eat
    // the new upgrade-chain base-item requirement (see RecipeGenerator) right out of active use.
    // Scoped to just the 27 main-inventory slots.
    private static final int MAIN_INVENTORY_START = 9;
    private static final int MAIN_INVENTORY_END = 36;

    private final CraftingStructureBlockEntity structure;
    private final int tier;
    private final List<GeneratedRecipe> craftable;
    private final int inventoryY;
    private final boolean canUpgrade;
    private final Random random = new Random();

    /** Server-side: computes the known+eligible recipe list once, up front. */
    public CraftingStructureMenu(MenuType<?> type, int containerId, Inventory inventory, CraftingStructureBlockEntity structure, Player opener) {
        super(type, containerId);
        this.structure = structure;
        this.tier = structure.tier();
        this.craftable = computeCraftable(opener, tier);
        // Cosmetic only (Slot x/y never affects server-authoritative click handling) -- the real
        // per-client value is computed client-side, see the other constructor.
        this.inventoryY = BASE_INVENTORY_Y;
        this.canUpgrade = opener instanceof ServerPlayer serverOpener && structure.getLevel() instanceof ServerLevel serverLevel
                && StructureUpgradeFunding.canUpgrade(serverOpener, serverLevel, structure.getBlockPos(), tier);
        layoutSlots(inventory);
    }

    /**
     * Client-side reconstruction (see {@code registration.ModMenus}) -- {@code tier}/{@code craftable}/
     * {@code canUpgrade} (added 2026-10-09, gates the Upgrade button(s) -- see {@code
     * structure.StructureUpgradeFunding#canUpgrade}'s own doc) come from {@code
     * writeClientSideData}. {@code inventoryY} is computed by the client factory from the player's
     * real window size (2026-10-03 fix, see {@link #computeInventoryY}'s doc) -- {@code Slot.x}/
     * {@code Slot.y} are final in this version, so the layout must be correct at construction time;
     * it can't be shifted afterward the way a mutable field could.
     */
    public CraftingStructureMenu(MenuType<?> type, int containerId, Inventory inventory, int tier, List<GeneratedRecipe> craftable, int inventoryY, boolean canUpgrade) {
        super(type, containerId);
        this.structure = null;
        this.tier = tier;
        this.craftable = craftable;
        this.inventoryY = inventoryY;
        this.canUpgrade = canUpgrade;
        layoutSlots(inventory);
    }

    public boolean canUpgrade() {
        return canUpgrade;
    }

    public int inventoryY() {
        return inventoryY;
    }

    /**
     * Gated only by the station's own tier and whether the recipe is known -- Crafter level no
     * longer limits what can be *crafted* at all (removed 2026-10-03, explicit user correction: the
     * level-based tier gate was only ever meant to apply to *researching* a real item at the Research
     * Bench, not to crafting -- "If you have the recipe, you can craft it at the appropriate crafting
     * station." See {@code research.ResearchMenu}/{@code CrafterConstants#researchUnlockedTier} for
     * the gate that actually does apply, and {@code research.ResearchNoteItem} for the one way to
     * bypass it. Tier 0 (Wood for tools, Leather for armor) is always includable regardless of
     * {@code PlayerResearch} state -- auto-known, per the user's explicit decision (confirmed again
     * 2026-10-05 after a brief reversal -- see decisions.md).
     */
    private static List<GeneratedRecipe> computeCraftable(Player player, int tier) {
        PlayerResearch research = player.getData(ModAttachments.PLAYER_RESEARCH);

        return java.util.stream.Stream.of(
                        EquipmentTierLadder.allGeneratedItemIds().stream(),
                        EquipmentTierLadder.allGeneratedArmorItemIds().stream(),
                        EquipmentTierLadder.allGeneratedRangedWeaponIds().stream(),
                        NatureStaffLadder.allStaffIds().stream(),
                        FocusLadder.allIds().stream(),
                        com.github.cerealklla.lyfe.socket.SocketToolRegistry.allIds().stream(),
                        MiscRecipes.allIds().stream())
                .flatMap(s -> s)
                .map(ServerRecipeStore::get)
                .flatMap(java.util.Optional::stream)
                .filter(r -> r.tier() <= tier && (r.tier() == 0 || research.isLearned(r.resultId())))
                .toList();
    }

    public List<GeneratedRecipe> craftable() {
        return craftable;
    }

    public int tier() {
        return tier;
    }

    // Default/server-side inventory-row Y -- see the client constructor's doc. Kept as the fallback
    // baseline that CraftingStructureScreen's own PREFERRED_IMAGE_HEIGHT (300) was designed against.
    public static final int BASE_INVENTORY_Y = 210;

    // Pure int math, no client API calls -- shared by ModMenus' client-only menu factory (which
    // passes the result into the constructor above) and CraftingStructureScreen's own layout, so
    // there's exactly one source of truth for the "shrink to fit" formula (2026-10-03 fix: a fixed
    // 300-tall panel overflowed some players' screens at Auto-GUI-Scale resolutions where the chosen
    // scale left a logical window height between vanilla's guaranteed 240 floor and this panel's 300
    // design height). PREFERRED_IMAGE_HEIGHT/INVENTORY_BLOCK_HEIGHT/the two margins mirror
    // CraftingStructureScreen's own layout constants exactly -- keep them in sync if either changes.
    public static final int PREFERRED_IMAGE_HEIGHT = 300;
    public static final int INVENTORY_BLOCK_HEIGHT = 76;
    private static final int SCREEN_EDGE_MARGIN = 20;
    private static final int BOTTOM_MARGIN = 14;
    // Mirrors the screen's GRID_Y (26) + one ICON_CELL (26) -- the smallest content area that still
    // shows at least one row of recipes above the inventory block.
    private static final int MIN_CONTENT_HEIGHT = 52;

    public static int computeImageHeight(int windowHeight) {
        int minImageHeight = MIN_CONTENT_HEIGHT + INVENTORY_BLOCK_HEIGHT + BOTTOM_MARGIN;
        return Math.max(minImageHeight, Math.min(PREFERRED_IMAGE_HEIGHT, windowHeight - SCREEN_EDGE_MARGIN));
    }

    public static int computeInventoryY(int windowHeight) {
        return computeImageHeight(windowHeight) - INVENTORY_BLOCK_HEIGHT - BOTTOM_MARGIN;
    }

    /**
     * The inverse of {@link #computeInventoryY} -- used by {@code CraftingStructureScreen} to derive
     * its own {@code imageHeight} from the menu's already-fixed {@code inventoryY} (set once at
     * construction, since {@code Slot.y} is final) rather than recomputing independently from the
     * window's CURRENT size. That distinction matters if the player resizes their window while the
     * menu is still open: {@code inventoryY} can't change after construction either way, so deriving
     * imageHeight from it instead of from a possibly-since-changed window size keeps the two always
     * self-consistent (never overflowing), at the cost of the panel simply not resizing live -- an
     * accepted, documented limitation, not a bug.
     */
    public static int imageHeightForInventoryY(int inventoryY) {
        return inventoryY + INVENTORY_BLOCK_HEIGHT + BOTTOM_MARGIN;
    }

    private void layoutSlots(Inventory inventory) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, inventoryY + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 8 + col * 18, inventoryY + 58));
        }
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (structure == null || !(player instanceof ServerPlayer serverPlayer)) {
            return false;
        }
        if (id == UPGRADE_BUTTON_ID) {
            return upgradeStructure(serverPlayer, FundingOption.ON_HAND);
        }
        if (id == UPGRADE_MIX_BUTTON_ID) {
            return upgradeStructure(serverPlayer, FundingOption.MIX);
        }
        if (id == UPGRADE_GOLD_BUTTON_ID) {
            return upgradeStructure(serverPlayer, FundingOption.GOLD_ONLY);
        }
        if (id >= CRAFT_RECIPE_BUTTON_BASE) {
            return attemptCraft(serverPlayer, id - CRAFT_RECIPE_BUTTON_BASE);
        }
        return false;
    }

    public static int craftButtonId(int recipeIndex) {
        return CRAFT_RECIPE_BUTTON_BASE + recipeIndex;
    }

    private boolean attemptCraft(ServerPlayer player, int recipeIndex) {
        if (recipeIndex < 0 || recipeIndex >= craftable.size()) {
            return false;
        }
        GeneratedRecipe recipe = craftable.get(recipeIndex);

        Map<Identifier, Integer> available = new HashMap<>();
        var inventory = player.getInventory();
        for (int i = MAIN_INVENTORY_START; i < MAIN_INVENTORY_END; i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) {
                available.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()), stack.getCount(), Integer::sum);
            }
        }
        for (var entry : recipe.specificComponents().entrySet()) {
            if (available.getOrDefault(entry.getKey(), 0) < entry.getValue()) {
                player.sendSystemMessage(Component.literal("You don't have the components for this."));
                return false;
            }
        }
        for (var entry : recipe.genericComponents().entrySet()) {
            int haveTotal = ComponentGroups.membersOf(entry.getKey()).stream()
                    .mapToInt(id -> available.getOrDefault(id, 0))
                    .sum();
            if (haveTotal < entry.getValue()) {
                player.sendSystemMessage(Component.literal("You don't have the components for this."));
                return false;
            }
        }

        // Real report, 2026-10-20: "the charcoal recipe is only using 63/64 of the leaves." Turned
        // out to be the Crafter skill's material-save chance working exactly as designed -- real
        // confirmation from the user: "that is valid and what it was designed for." The actual gap
        // was visibility, not behavior -- a save happening with zero feedback reads as a bug. Fixed
        // by announcing it (see savedMessages below) instead of excluding anything from the roll.
        //
        // Selection fairness, same day ("on a recipe that requires multiple different items, how are
        // you choosing which item is saved?") -- the original version rolled each component
        // independently in whatever order the recipe's component map happened to iterate, stopping
        // once MAX_COMPONENTS_SAVED_PER_CRAFT succeeded; a component later in that (arbitrary, not
        // insertion-order) iteration never even got its own roll once the cap was already hit by
        // earlier ones. Fixed by collecting every component (specific + generic) into one list,
        // shuffling it fresh each craft, THEN rolling in that randomized order -- every component has
        // an equal chance of being tried first, not a structural bias from map iteration order.
        record SaveCandidate(boolean specific, Identifier itemId, String groupName, int required) {
        }
        int crafterLevel = Lyfe.getLevel(player, Skills.CRAFTER_ID);
        double saveChance = CrafterConstants.componentSaveChance(crafterLevel, Skills.MAX_LEVEL);

        List<SaveCandidate> candidates = new java.util.ArrayList<>();
        for (var entry : recipe.specificComponents().entrySet()) {
            candidates.add(new SaveCandidate(true, entry.getKey(), null, entry.getValue()));
        }
        for (var entry : recipe.genericComponents().entrySet()) {
            candidates.add(new SaveCandidate(false, null, entry.getKey(), entry.getValue()));
        }
        java.util.Collections.shuffle(candidates, random);

        Map<Identifier, Integer> specificSaved = new HashMap<>();
        Map<String, Integer> genericSaved = new HashMap<>();
        List<String> savedMessages = new java.util.ArrayList<>();
        int saved = 0;
        for (SaveCandidate candidate : candidates) {
            if (saved >= CrafterConstants.MAX_COMPONENTS_SAVED_PER_CRAFT) {
                break;
            }
            if (random.nextDouble() >= saveChance) {
                continue;
            }
            int amountSaved = CrafterConstants.amountSaved(candidate.required());
            saved++;
            if (candidate.specific()) {
                specificSaved.put(candidate.itemId(), amountSaved);
                savedMessages.add(amountSaved + " " + com.github.cerealklla.nuclyus.ItemDisplayNames.of(candidate.itemId()));
            } else {
                genericSaved.put(candidate.groupName(), amountSaved);
                savedMessages.add(amountSaved + " " + candidate.groupName());
            }
        }

        for (var entry : recipe.specificComponents().entrySet()) {
            int toConsume = Math.max(0, entry.getValue() - specificSaved.getOrDefault(entry.getKey(), 0));
            consumeFromInventory(player, entry.getKey(), toConsume);
        }
        for (var entry : recipe.genericComponents().entrySet()) {
            int toConsume = Math.max(0, entry.getValue() - genericSaved.getOrDefault(entry.getKey(), 0));
            for (Identifier memberId : ComponentGroups.membersOf(entry.getKey())) {
                if (toConsume <= 0) {
                    break;
                }
                int haveOfMember = available.getOrDefault(memberId, 0);
                int take = Math.min(toConsume, haveOfMember);
                if (take > 0) {
                    consumeFromInventory(player, memberId, take);
                    toConsume -= take;
                }
            }
        }
        if (!savedMessages.isEmpty()) {
            player.sendSystemMessage(Component.literal(
                    "Efficient Crafting -- saved " + String.join(", ", savedMessages) + "."));
        }

        double quality = CrafterConstants.qualityFromLevel(crafterLevel, Skills.MAX_LEVEL)
                + CrafterConstants.structureBonus(tier);
        // outputCount is 1 for every real equipment recipe (unchanged); only MiscRecipes' fixed,
        // non-equipment conversions (e.g. Leaf Litter -> Charcoal) ever set it higher -- see that
        // class's own doc for why QualityApplier/the durability-override/armor-rebalance blocks
        // below don't need any extra gating to stay correct for one of those.
        int rolledOutputCount = recipe.outputCountMax() > recipe.outputCount()
                ? recipe.outputCount() + random.nextInt(recipe.outputCountMax() - recipe.outputCount() + 1)
                : recipe.outputCount();
        ItemStack result = new ItemStack(BuiltInRegistries.ITEM.getValue(recipe.resultId()), rolledOutputCount);
        var armorType = EquipmentTierLadder.armorTypeOf(recipe.resultId());
        int focusTier = FocusLadder.tierOfItem(recipe.resultId());
        if (armorType == null && focusTier < 0 && !com.github.cerealklla.lyfe.socket.SocketToolRegistry.isSocketTool(recipe.resultId())
                && !MiscRecipes.allIds().contains(recipe.resultId())) {
            // Tool/weapon only -- custom base-durability override (2026-10-06), applied before
            // Quality's own % bonus so Quality boosts off the custom base, not vanilla's raw value.
            // Excludes the Die Grinder/Pry Bar (see SocketToolRegistry's own doc) -- their "Tier 4"
            // is a recipe-weighting number only, not a real ladder membership, so they must keep
            // their own registered 1000 durability instead of Gold's rebalanced 900. Excludes Focus
            // too (2026-10-21, design doc Section 25) -- it's deliberately not damageable at all, so
            // this generic tier-keyed override must never give it a MAX_DAMAGE component.
            //
            // Real bug found 2026-10-21: MiscRecipes' outputs (Charcoal, Flint, Cobblestone) were
            // never excluded either, despite being Tier 0 raw-material conversions, not tools -- a
            // crafted Flint silently got a bogus MAX_DAMAGE=200 component real vanilla Flint never
            // has, which also meant it could never stack with naturally-mined Flint (ItemStacks only
            // stack when every component matches). Excluded the same way the others already are.
            int baseDurabilityOverride = EquipmentTierLadder.baseDurabilityOverride(recipe.tier());
            if (baseDurabilityOverride > 0) {
                result.set(net.minecraft.core.component.DataComponents.MAX_DAMAGE, baseDurabilityOverride);
            }
        }
        QualityApplier.apply(result, quality);
        if (armorType != null) {
            net.minecraft.world.item.component.ItemAttributeModifiers armorModifiers =
                    ArmorRebalance.attributesFor(armorType, recipe.tier());
            result.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, armorModifiers);
            // Stashed so socket.SocketApplier can rebuild "base + socket stats" instead of silently
            // replacing this with socket stats alone the first time this piece is socketed -- see
            // that component's own doc.
            result.set(com.github.cerealklla.lyfe.registration.ModItems.BASE_ATTRIBUTE_MODIFIERS.get(), armorModifiers);
        }
        int natureStaffTier = NatureStaffLadder.tierOfItem(recipe.resultId());
        if (natureStaffTier > 0) {
            // Quality further buffs the Mana/ManaRegen bonus (design doc Section 24: "similar to how
            // Durability is buffed") -- rebuilds the item's default modifiers with the same quality
            // score Durability was just scaled by above.
            net.minecraft.world.item.component.ItemAttributeModifiers staffModifiers =
                    com.github.cerealklla.lyfe.magician.NatureStaffItem.attributesFor(natureStaffTier, quality);
            result.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, staffModifiers);
            result.set(com.github.cerealklla.lyfe.registration.ModItems.BASE_ATTRIBUTE_MODIFIERS.get(), staffModifiers);
        }
        if (focusTier > 0) {
            // Focus (design doc Section 25): "their stats will be randomized at time of crafting" --
            // rolled once here, stored on the stack, and never touched again. Quality nudges each
            // rolled stat toward its own max (explicit user spec, 2026-10-21: "max quality should
            // result in say, 70% chance to be max roll on a per-stat basis," never guaranteed) -- see
            // magician.FocusStatType#roll's own doc for the exact curve.
            com.github.cerealklla.lyfe.magician.FocusData data =
                    com.github.cerealklla.lyfe.magician.FocusStatRoller.roll(focusTier, quality, random);
            result.set(com.github.cerealklla.lyfe.registration.ModItems.FOCUS_DATA.get(), data);
            // Real report, 2026-10-24: Quality's stat-roll effect on Focus was always real (see
            // FocusStatRoller.roll above), but QualityApplier.apply's generic call above does
            // nothing for a non-damageable item like Focus -- no QUALITY component, no named/colored
            // prefix -- making the whole mechanic look broken. Focus opts into the display half
            // explicitly instead of QualityApplier.apply gaining a blanket exception (which would
            // also wrongly give MiscRecipes' raw-material conversions a quality-tier name).
            QualityApplier.applyDisplay(result, quality);
            net.minecraft.world.item.component.ItemAttributeModifiers focusModifiers =
                    com.github.cerealklla.lyfe.magician.FocusItem.attributesFor(data);
            result.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, focusModifiers);
            result.set(com.github.cerealklla.lyfe.registration.ModItems.BASE_ATTRIBUTE_MODIFIERS.get(), focusModifiers);
            result.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA,
                    new net.minecraft.world.item.component.CustomModelData(List.of(), List.of(),
                            List.of(data.variant().name().toLowerCase(java.util.Locale.ROOT)), List.of()));
            // Real report, 2026-10-21: vanilla's own automatic attribute tooltip ("When in Off Hand:
            // +2 Max Health") was showing up right alongside FocusItem#appendHoverText's own friendlier
            // "+1 Heart"-style line for the exact same modifier -- the same bonus shown twice in two
            // different unit conventions. Hides vanilla's generated section entirely so only the
            // custom-worded line remains.
            result.set(net.minecraft.core.component.DataComponents.TOOLTIP_DISPLAY,
                    net.minecraft.world.item.component.TooltipDisplay.DEFAULT.withHidden(
                            net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, true));
        }
        if (!player.getInventory().add(result)) {
            player.drop(result, false);
        }
        // Optional second, always-fixed-quantity output alongside the primary one -- see
        // GeneratedRecipe's own class doc (MiscRecipes' Cobblestone -> Flint/Gravel conversion).
        if (recipe.secondaryResultId().isPresent() && recipe.secondaryOutputCount() > 0) {
            ItemStack secondaryResult = new ItemStack(BuiltInRegistries.ITEM.getValue(recipe.secondaryResultId().get()), recipe.secondaryOutputCount());
            if (!player.getInventory().add(secondaryResult)) {
                player.drop(secondaryResult, false);
            }
        }

        Lyfe.addXp(player, Skills.CRAFTER_ID, CrafterConstants.CRAFTER_XP_PER_CRAFT);
        return true;
    }

    private void consumeFromInventory(ServerPlayer player, Identifier itemId, int amount) {
        int remaining = amount;
        var inventory = player.getInventory();
        for (int i = MAIN_INVENTORY_START; i < MAIN_INVENTORY_END && remaining > 0; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(itemId)) {
                continue;
            }
            int take = Math.min(remaining, stack.getCount());
            stack.shrink(take);
            remaining -= take;
        }
    }

    /**
     * "Upgrade Station" (user request, 2026-10-02; given a real resource cost 2026-10-05, see
     * {@code structure.StructureUpgradeFunding}) -- replaces the placed block in-world with the
     * next tier up, preserving facing, once {@code option}'s funding requirement is met. Free and
     * instant if the structure isn't on a real Settlemynts plot at all (graceful degradation, see
     * {@code StructureUpgradeFunding#fund}'s own doc) -- otherwise instant once funded, no
     * construction-style time gate (deliberate simplification, not matching Blueprynts' plot-tier
     * timing model). Closes the menu afterward since the old {@code structure} reference is stale
     * the instant the block is replaced.
     */
    private boolean upgradeStructure(ServerPlayer player, FundingOption option) {
        // Compared against the STRUCTURE ladder's own max (2026-10-03 fix), not
        // EquipmentTierLadder.MAX_TIER -- those two counts coincidentally matched before Copper's
        // insertion made the equipment ladder longer than the 5 real physical structure blocks;
        // using the wrong one here would let a Tier 5 structure try to upgrade to a nonexistent
        // Tier 6 block and crash.
        if (tier >= CraftingStructureBlockEntity.MAX_STRUCTURE_TIER) {
            player.sendSystemMessage(Component.literal("This is already the highest tier."));
            return false;
        }
        if (!(structure.getLevel() instanceof ServerLevel level)) {
            return false;
        }
        var pos = structure.getBlockPos();
        int nextTier = tier + 1;

        StructureUpgradeFunding.Result funding = StructureUpgradeFunding.fund(player, level, pos, nextTier, option);
        if (!funding.success()) {
            player.sendSystemMessage(Component.literal(funding.message()));
            return false;
        }

        Direction facing = level.getBlockState(pos).getValue(HorizontalDirectionalBlock.FACING);
        var newState = CraftingStructureBlockEntity.blockForTier(nextTier).defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing);
        level.setBlockAndUpdate(pos, newState);

        player.sendSystemMessage(Component.literal("Station upgraded to Tier " + nextTier + "!"));
        player.closeContainer();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotIndex) {
        ItemStack clicked = ItemStack.EMPTY;
        Slot slot = slots.get(slotIndex);
        if (slot != null && slot.hasItem()) {
            ItemStack stack = slot.getItem();
            clicked = stack.copy();
            int mainInvSize = 27;
            if (slotIndex < mainInvSize) {
                if (!moveItemStackTo(stack, mainInvSize, slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else if (!moveItemStackTo(stack, 0, mainInvSize, false)) {
                return ItemStack.EMPTY;
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
        }
        return clicked;
    }

    @Override
    public boolean stillValid(Player player) {
        if (structure == null) {
            return true;
        }
        var level = structure.getLevel();
        var pos = structure.getBlockPos();
        if (level == null || level.getBlockEntity(pos) != structure) {
            return false;
        }
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }
}
