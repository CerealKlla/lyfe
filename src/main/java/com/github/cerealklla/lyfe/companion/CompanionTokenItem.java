package com.github.cerealklla.lyfe.companion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import com.github.cerealklla.lyfe.registration.ModItems;
import com.github.cerealklla.lyfe.summoning.SummoningDistanceTicker;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/**
 * Tavern Companion Token (Settlemynts' design-document.md Section 17) -- "hiring one of these NPCs
 * will give the player a companion summoning token, same concept to how Allays work." Mirrors {@code
 * summoning.AllayBottleItem}'s right-click summon/dispel shape, including its Shift+Right-click GUI
 * -- the first pass left this out on the (wrong, 2026-10-31 real user correction) assumption that a
 * Tavern Companion's gear needed no separate way to change it after hiring. {@link CompanionTokenMenu}
 * is the real equivalent, 6 equipment slots instead of Allay's flat equip/gather pair.
 *
 * <p><b>Rebuilt 2026-10-31</b> to resolve the companion's {@code EntityType} by registry id and
 * apply its equipment/attributes/name directly, instead of a captured-NBT {@code
 * EntityType#loadEntityRecursive} round-trip -- see {@link CompanionTokenData}'s own doc for why.
 */
public final class CompanionTokenItem extends Item {

    public static final long COOLDOWN_MILLIS = 5L * 60L * 1000L; // 5 minutes, same default as Allay in a Bottle.
    private static final double SUMMON_BACK_OFFSET_BLOCKS = 2.0;

    /**
     * Explicit user spec, 2026-11-02: "the base mana regen of hired companions needs to be a
     * minimum of .1/s." A Tavern Companion's entity type ({@code settlemynts:tavern_npc}) gets no
     * per-type {@code MANA_REGEN} default override in {@code registration.ModAttributes} the way
     * {@code EntityType.ALLAY} already does -- it falls through to the attribute's own unmodified
     * 0.0 default. Applied here, generically, at summon time instead of adding a per-type default
     * for a specific Settlemynts entity type, which would need a new reverse Lyfe -> Settlemynts
     * compile dependency this suite doesn't otherwise have (Settlemynts depends on Lyfe via bridges,
     * never the other way around). Matches {@code ALLAY_BASE_MANA_REGEN}'s own floor value for
     * consistency. Only raises the *base* value -- gear/Rune bonuses still stack on top normally.
     */
    private static final double MIN_COMPANION_BASE_MANA_REGEN = 0.1;

    public CompanionTokenItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> builder, TooltipFlag tooltipFlag) {
        CompanionTokenData data = stack.get(ModItems.COMPANION_TOKEN_DATA.get());
        if (data != null) {
            long now = System.currentTimeMillis();
            if (data.summonedCompanionId().isPresent()) {
                builder.accept(Component.literal("Right-click: Dispel " + data.displayName()).withStyle(ChatFormatting.AQUA));
                return;
            }
            if (data.onCooldown(now)) {
                long secondsLeft = (data.cooldownEndEpochMillis() - now) / 1000L + 1L;
                builder.accept(Component.literal("Recovering (" + secondsLeft + "s left)").withStyle(ChatFormatting.RED));
                return;
            }
        }
        builder.accept(Component.literal("Right-click: Summon " + (data != null ? data.displayName() : "the bound companion"))
                .withStyle(ChatFormatting.AQUA));
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide()) {
            return InteractionResult.CONSUME;
        }
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);
        CompanionTokenData data = stack.get(ModItems.COMPANION_TOKEN_DATA.get());
        if (data == null) {
            return InteractionResult.FAIL;
        }

        if (player.isShiftKeyDown()) {
            serverPlayer.openMenu(new net.minecraft.world.SimpleMenuProvider(
                    (windowId, inventory, opener) -> new CompanionTokenMenu(
                            com.github.cerealklla.lyfe.registration.ModMenus.COMPANION_TOKEN.get(), windowId, inventory),
                    Component.literal(data.displayName())));
            return InteractionResult.SUCCESS_SERVER;
        }

        if (data.summonedCompanionId().isPresent()) {
            Entity existing = SummoningDistanceTicker.resolveTracked(serverLevel.getServer(), data.summonedCompanionId().get());
            if (existing instanceof LivingEntity companion && companion.isAlive() && companion.level() instanceof ServerLevel companionLevel) {
                dispel(companionLevel, stack, data, companion);
                return InteractionResult.SUCCESS;
            }
        }

        long now = System.currentTimeMillis();
        if (data.onCooldown(now)) {
            long secondsLeft = (data.cooldownEndEpochMillis() - now) / 1000L + 1L;
            player.sendSystemMessage(Component.literal(data.displayName() + " is recovering (" + secondsLeft + "s left)."));
            return InteractionResult.FAIL;
        }

        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(data.entityTypeId()).orElse(null);
        if (type == null || !(type.create(serverLevel, EntitySpawnReason.MOB_SUMMONED) instanceof LivingEntity companion)) {
            player.sendSystemMessage(Component.literal("Something went wrong summoning " + data.displayName() + "."));
            return InteractionResult.FAIL;
        }

        var back = player.getLookAngle().scale(-SUMMON_BACK_OFFSET_BLOCKS);
        companion.snapTo(player.getX() + back.x, player.getY(), player.getZ() + back.z, player.getYRot(), 0.0F);
        applyLoadout(companion, data);
        // Spell Aspects (design doc 30.3): bring back its Aspects and earned mastery. A token from before
        // this existed has none -- it still starts tracking mastery from 0 from now on.
        com.github.cerealklla.lyfe.magician.aspect.CompanionSpellState.restore(companion, data.spellState());
        if (!companion.hasData(com.github.cerealklla.lyfe.registration.ModAttachments.PLAYER_SPELL_PROFICIENCY)) {
            companion.setData(com.github.cerealklla.lyfe.registration.ModAttachments.PLAYER_SPELL_PROFICIENCY,
                    new com.github.cerealklla.lyfe.magician.PlayerSpellProficiency());
        }
        var manaRegen = companion.getAttribute(com.github.cerealklla.lyfe.registration.ModAttributes.MANA_REGEN);
        if (manaRegen != null && manaRegen.getBaseValue() < MIN_COMPANION_BASE_MANA_REGEN) {
            manaRegen.setBaseValue(MIN_COMPANION_BASE_MANA_REGEN);
        }
        serverLevel.addFreshEntity(companion);
        companion.setData(com.github.cerealklla.lyfe.registration.ModAttachments.SUMMONED_COMPANION_OWNER,
                new SummonedCompanionOwner(player.getUUID()));
        companion.setCustomName(Component.literal(data.displayName()));

        com.github.cerealklla.lyfe.summoning.OrphanedSummons.mark(serverLevel.getServer(), data.summonedCompanionId()); // an unfound previous summon is now a stale copy
        stack.set(ModItems.COMPANION_TOKEN_DATA.get(), data.withSummonedCompanionId(Optional.of(companion.getUUID())));
        return InteractionResult.SUCCESS;
    }

    private static void applyLoadout(LivingEntity companion, CompanionTokenData data) {
        for (CompanionTokenData.EquipmentEntry entry : data.equipment()) {
            companion.setItemSlot(entry.slot(), entry.stack().copy());
        }
        if (companion instanceof net.minecraft.world.entity.Mob mob) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                mob.setDropChance(slot, 0.0F);
            }
        }
        var maxHealthAttr = companion.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealthAttr != null) {
            maxHealthAttr.setBaseValue(data.maxHealth());
        }
        companion.setHealth((float) data.maxHealth());
        var attackAttr = companion.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackAttr != null) {
            attackAttr.setBaseValue(data.attackDamage());
        }
    }

    /** "Rename" on {@code client.CompanionTokenScreen}. Re-resolves the token from whichever hand the player is actually holding it in -- same discipline as {@link CompanionTokenMenu} itself. */
    public static void renameToken(ServerPlayer player, RenameCompanionTokenPayload payload) {
        if (payload.name().isBlank()) {
            return;
        }
        ItemStack main = player.getMainHandItem();
        ItemStack token = main.getItem() instanceof CompanionTokenItem ? main : player.getOffhandItem();
        if (!(token.getItem() instanceof CompanionTokenItem) || !(token.get(ModItems.COMPANION_TOKEN_DATA.get()) instanceof CompanionTokenData data)) {
            return;
        }
        token.set(ModItems.COMPANION_TOKEN_DATA.get(), data.withDisplayName(payload.name()));
        if (data.summonedCompanionId().isPresent() && player.level() instanceof ServerLevel level
                && level.getEntity(data.summonedCompanionId().get()) instanceof LivingEntity companion && companion.isAlive()) {
            companion.setCustomName(Component.literal(payload.name()));
        }
    }

    /**
     * Real live-test report, 2026-11-01: "When I put away the companion the horse stayed behind."
     * Root cause: {@link CompanionMountTicker}'s own ticker only ever drives a token's Mount slot
     * while {@code data.summonedCompanionId()} is present -- the very first thing both dispel AND a
     * companion's death used to do was clear that id, so the mount's own death/cooldown bookkeeping
     * ({@code summoning.GuardCompanionSupport#tick}'s "existing entity gone -> clear id, start
     * cooldown" self-heal) could never run again for an orphaned mount; it would just stand there
     * forever. Shared by {@link #dispel} and {@link CompanionDeathListener} -- both end a companion's
     * life the same way, so both need to clean up its mount the same way.
     */
    static ItemStack despawnMount(ServerLevel level, ItemStack mountItem) {
        if (mountItem.isEmpty()) {
            return mountItem;
        }
        com.github.cerealklla.lyfe.summoning.SummoningStoneData mountData =
                mountItem.get(ModItems.SUMMONING_STONE_DATA.get());
        if (mountData == null || mountData.summonedMountId().isEmpty()) {
            return mountItem;
        }
        Entity mount = SummoningDistanceTicker.resolveTracked(level.getServer(), mountData.summonedMountId().get());
        if (mount != null) {
            mount.discard();
        }
        ItemStack updated = mountItem.copy();
        updated.set(ModItems.SUMMONING_STONE_DATA.get(), mountData.withSummonedMountId(Optional.empty()));
        return updated;
    }

    private void dispel(ServerLevel level, ItemStack stack, CompanionTokenData data, LivingEntity companion) {
        List<CompanionTokenData.EquipmentEntry> equipment = new ArrayList<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack equipped = companion.getItemBySlot(slot);
            if (!equipped.isEmpty()) {
                equipment.add(new CompanionTokenData.EquipmentEntry(slot, equipped.copy()));
            }
        }
        double maxHealth = companion.getAttributeValue(Attributes.MAX_HEALTH);
        double attackDamage = companion.getAttribute(Attributes.ATTACK_DAMAGE) != null
                ? companion.getAttributeValue(Attributes.ATTACK_DAMAGE) : 0.0;

        stack.set(ModItems.COMPANION_TOKEN_DATA.get(), data
                .withEquipmentAndStats(equipment, maxHealth, attackDamage)
                .withSummonedCompanionId(Optional.empty())
                .withSpellState(com.github.cerealklla.lyfe.magician.aspect.CompanionSpellState.capture(companion))
                .withMountItem(despawnMount(level, data.mountItem())));
        companion.discard();
    }
}
