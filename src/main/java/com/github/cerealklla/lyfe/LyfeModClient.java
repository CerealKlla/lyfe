package com.github.cerealklla.lyfe;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;

import com.github.cerealklla.lyfe.api.Lyfe;
import com.github.cerealklla.lyfe.cook.client.CookingStructureScreen;
import com.github.cerealklla.lyfe.craft.client.CraftingStructureScreen;
import com.github.cerealklla.lyfe.expeditionist.ExpeditionistConstants;
import com.github.cerealklla.lyfe.fishing.CatchBagTooltip;
import com.github.cerealklla.lyfe.fishing.FixedLootTooltip;
import com.github.cerealklla.lyfe.fishing.client.ClientCatchBagTooltip;
import com.github.cerealklla.lyfe.fishing.client.ClientFixedLootTooltip;
import com.github.cerealklla.lyfe.fishing.client.ClientLuckySpotState;
import com.github.cerealklla.lyfe.hunger.HungerOverlay;
import com.github.cerealklla.lyfe.knowledge.ClientWritingRequest;
import com.github.cerealklla.lyfe.knowledge.RequestWritingScreenPayload;
import com.github.cerealklla.lyfe.fishing.client.FishCleaningScreen;
import com.github.cerealklla.lyfe.knowledge.WritingScreen;
import com.github.cerealklla.lyfe.knowledge.WritingTarget;
import com.github.cerealklla.lyfe.location.LocationOverlay;
import com.github.cerealklla.lyfe.map.ClientWaypointState;
import com.github.cerealklla.lyfe.map.cache.TerrainCache;
import com.github.cerealklla.lyfe.map.cache.TerrainCachePassiveSampler;
import com.github.cerealklla.lyfe.minimap.ClientMinimapState;
import com.github.cerealklla.lyfe.minimap.MinimapOverlay;
import com.github.cerealklla.lyfe.recallcinite.client.ClientRecallciniteState;
import com.github.cerealklla.lyfe.recallcinite.client.RecallciniteBindConfirmScreen;
import com.github.cerealklla.lyfe.recallcinite.client.RecallciniteChannelOverlay;
import com.github.cerealklla.lyfe.recallcinite.client.RecallciniteHotbarCooldownOverlay;
import com.github.cerealklla.lyfe.summoning.client.SummoningStoneCooldownDecorator;
import com.github.cerealklla.lyfe.skill.Skills;
import com.github.cerealklla.lyfe.client.FloatingIconRenderer;
import com.github.cerealklla.lyfe.cook.CookingStructureBlockEntity;
import com.github.cerealklla.lyfe.cook.FoodTierLadder;
import com.github.cerealklla.lyfe.craft.CraftingStructureBlockEntity;
import com.github.cerealklla.lyfe.craft.EquipmentTierLadder;
import com.github.cerealklla.lyfe.craft.client.EquipmentSkillWarningOverlay;
import com.github.cerealklla.lyfe.durability.client.EquipmentStatusOverlay;
import com.github.cerealklla.lyfe.registration.ModBlockEntities;
import com.github.cerealklla.lyfe.registration.ModEntities;
import com.github.cerealklla.lyfe.registration.ModMenus;
import com.github.cerealklla.lyfe.repair.client.RepairStructureScreen;
import com.github.cerealklla.lyfe.research.client.ResearchScreen;
import com.github.cerealklla.lyfe.socket.RunewordCatalog;
import com.github.cerealklla.lyfe.socket.RunewordDefinition;
import com.github.cerealklla.lyfe.socket.SocketTooltip;
import com.github.cerealklla.lyfe.socket.client.ClientSocketTooltip;
import com.github.cerealklla.lyfe.socket.client.ExtractingScreen;
import com.github.cerealklla.lyfe.socket.client.SocketingScreen;
import com.github.cerealklla.lyfe.registration.ModItems;
import com.github.cerealklla.lyfe.rest.client.SeatEntityRenderer;
import com.github.cerealklla.lyfe.swim.SwimmerOverlay;
import com.github.cerealklla.lyfe.huntsman.client.ClientHuntsmanBarState;
import com.github.cerealklla.lyfe.huntsman.client.HuntsmanBarOverlay;
import com.github.cerealklla.lyfe.magician.client.ClientSpellProficiencyBarState;
import com.github.cerealklla.lyfe.magician.client.SpellProficiencyBarOverlay;
import com.github.cerealklla.lyfe.research.client.ClientResearchBarState;
import com.github.cerealklla.lyfe.research.client.ResearchBarOverlay;
import com.github.cerealklla.lyfe.xpbar.client.ClientXpBarState;
import com.github.cerealklla.lyfe.xpbar.client.XpBarOverlay;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import com.github.cerealklla.lyfe.summoning.RequestMountBindPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import net.minecraft.client.renderer.RenderPipelines;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = LyfeMod.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = LyfeMod.MODID, value = Dist.CLIENT)
public class LyfeModClient {

    // The Equipment Status overlay's solid-color item-silhouette draw (durability.client.
    // EquipmentStatusOverlay) reuses vanilla's own rendertype_outline shader/vertex-format (same one
    // behind the Glowing-effect entity outline, via RenderPipelines.OUTLINE_SNIPPET) but needs its
    // own pipeline rather than OUTLINE_CULL/OUTLINE_NO_CULL directly: those inherit whatever cull/
    // depth-test state is active for the (unrelated) separate entity-outline target they're normally
    // used against, which isn't safe to assume when drawing directly into the main framebuffer from
    // a GuiLayer. Explicit here instead: no culling (a flipped-Y icon transform would otherwise have
    // its winding order reversed and get silently backface-culled) and an always-pass, no-write depth
    // test (so it draws regardless of whatever's left in the depth buffer from 3D world rendering).
    public static final RenderPipeline ITEM_SILHOUETTE_PIPELINE = RenderPipeline.builder(RenderPipelines.OUTLINE_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "pipeline/item_silhouette"))
            .withCull(false)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .build();

    @SubscribeEvent
    static void onRegisterRenderPipelines(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(ITEM_SILHOUETTE_PIPELINE);
    }

    // AbstractSignEditScreen#sign is protected, and this vanilla screen has no public accessor for
    // it -- a one-off reflective read (cached, looked up once at class-load) is simpler and lower-
    // risk than an access transformer for a single field this class only reads on GUI init, not a
    // hot path. Null if the lookup ever fails (a future MC version renaming the field), in which
    // case the button injection below just silently no-ops rather than crashing the client.
    private static final Field SIGN_FIELD;

    static {
        Field field;
        try {
            field = AbstractSignEditScreen.class.getDeclaredField("sign");
            field.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            LyfeMod.LOGGER.warn("Could not access AbstractSignEditScreen#sign -- the Cartographyr sign button will not appear", e);
            field = null;
        }
        SIGN_FIELD = field;
    }

    // AbstractMountInventoryMenu#mount is protected with no public getter (confirmed against the
    // real decompiled source before reaching for this) -- same reflective-read precedent as
    // SIGN_FIELD above, for the Summoning Stone bind button (design doc Section 26).
    private static final Field MOUNT_FIELD;

    static {
        Field field;
        try {
            field = net.minecraft.world.inventory.AbstractMountInventoryMenu.class.getDeclaredField("mount");
            field.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            LyfeMod.LOGGER.warn("Could not access AbstractMountInventoryMenu#mount -- the Summoning Stone bind button will not appear", e);
            field = null;
        }
        MOUNT_FIELD = field;
    }

    // Real report, 2026-10-21 (screenshot): the bind button's original Y (a guessed
    // "screen.height / 4 + 110" formula, not the panel's own real position) overlapped the player's
    // inventory grid. AbstractContainerScreen#topPos (the panel's real top-left, confirmed against
    // the real decompiled source: `yo = (height - imageHeight) / 2`, identical to this field) is
    // protected with no public getter -- same reflective-read precedent as MOUNT_FIELD above.
    private static final Field TOP_POS_FIELD;

    static {
        Field field;
        try {
            field = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("topPos");
            field.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            LyfeMod.LOGGER.warn("Could not access AbstractContainerScreen#topPos -- the Summoning Stone bind button will use a fallback position", e);
            field = null;
        }
        TOP_POS_FIELD = field;
    }

    // Auto-Rotate toggle, wired up 2026-09-29 for a live test -- see ClientMinimapState's own doc.
    private static final KeyMapping MINIMAP_TOGGLE_ROTATION = new KeyMapping(
            "key.lyfe.minimap_toggle_rotation", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, KeyMapping.Category.MISC);

    // Waypoint auto-removal distance (design spec: "within ~10 blocks").
    private static final double WAYPOINT_AUTO_REMOVE_DISTANCE = 10.0;

    // TerrainCache dirty-region flush cadence -- roughly 15 real seconds, cheap enough to not matter
    // at this interval but frequent enough that a crash/forced-quit doesn't lose much exploration
    // progress (a normal disconnect also flushes immediately, see onLoggingOut below).
    private static final int TERRAIN_CACHE_FLUSH_INTERVAL_TICKS = 300;
    private static int ticksSinceLastTerrainCacheFlush = 0;

    public LyfeModClient(ModContainer container) {
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        LyfeMod.LOGGER.info("Lyfe client setup");
        // Menu consolidation (2026-10-17) -- K (formerly Lyfe's own Skills/Map keybinds, now
        // Nuclyus') opens the shared menu; this is how Lyfe contributes its own tabs to it. See
        // com.github.cerealklla.nuclyus.menu.client.MenuContributor's own doc.
        com.github.cerealklla.nuclyus.menu.client.NuclyusMenuRegistry.registerContributor(
                () -> List.of(
                        new com.github.cerealklla.lyfe.menu.client.CharacterInfoTab(),
                        new com.github.cerealklla.lyfe.menu.client.MapTab(),
                        new com.github.cerealklla.lyfe.menu.client.SkillsTab(),
                        new com.github.cerealklla.lyfe.menu.client.HunterJournalTab(),
                        new com.github.cerealklla.lyfe.menu.client.CraftingGuideTab(),
                        new com.github.cerealklla.lyfe.menu.client.RuneCodexTab(),
                        new com.github.cerealklla.lyfe.menu.client.SpellsTab()));
    }

    @SubscribeEvent
    static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(MINIMAP_TOGGLE_ROTATION);
    }

    // Registered unconditionally, same reasoning as LyfeMod#registerPayloads -- harmless if
    // Cartographyr isn't loaded (LocationOverlay just never has anything to show, since nothing
    // ever calls ClientLocationState.set(...) in that case; MinimapOverlay still renders real
    // terrain regardless -- that part needs no Cartographyr data at all, only the nearby-plot/
    // settlement outlines do, and those are simply an empty list without it).
    @SubscribeEvent
    static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "minimap_overlay"), new MinimapOverlay());
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "location_overlay"), new LocationOverlay());
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "xp_bar_overlay"), new XpBarOverlay());
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "research_bar_overlay"), new ResearchBarOverlay());
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "huntsman_bar_overlay"), new HuntsmanBarOverlay());
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "spell_proficiency_bar_overlay"), new SpellProficiencyBarOverlay());
        // Recallcinite Totem's 10-second recall channel progress bar, 2026-10-09.
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "recallcinite_channel_overlay"), new RecallciniteChannelOverlay());
        // The custom vanilla-style hotbar swipe for the totem's own cooldown, 2026-10-09 -- see
        // that class's own doc for why this can't just be vanilla's real ItemCooldowns.
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "recallcinite_hotbar_cooldown_overlay"), new RecallciniteHotbarCooldownOverlay());
        // Red-caution "not enough skill level for this tool/weapon" warning, 2026-10-06 user
        // request -- same above-hotbar placement convention as Settlemynts' PlotValidityOverlay.
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "equipment_skill_warning_overlay"), new EquipmentSkillWarningOverlay());
        // Left-edge equipment status panel, 2026-10-07 user request -- the only visual signal that
        // something has gone critically low now that Unbreakable Equipment stops items from
        // actually breaking outright.
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "equipment_status_overlay"), new EquipmentStatusOverlay());
        // Mana HUD, design doc 2026-10-20 -- a brand-new layer (no vanilla bar to replace), mirrored
        // onto the left side of the Health bar, see ManaOverlay's own doc.
        event.registerAboveAll(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "mana_overlay"), new com.github.cerealklla.lyfe.mana.client.ManaOverlay());
        // Design doc Section 10.0: replaces vanilla's hunger bar outright rather than supplementing
        // it, so there's one consistent bar showing the true (up to 30-icon) value, not two.
        event.replaceLayer(VanillaGuiLayers.FOOD_LEVEL, new HungerOverlay());
        // Design doc Section 5: same reasoning, replaces vanilla's hardcoded 10-bubble air bar with
        // one that can show up to 30 as Swimmer levels.
        event.replaceLayer(VanillaGuiLayers.AIR_LEVEL, new SwimmerOverlay());
        // Real live-test bug, 2026-10-26 (Caryvan Wagon/Carriage health system) -- vanilla's own
        // mount-health layer renders at the same position as the custom food bar above; see
        // MountHealthOverlay's own doc for the full real-source writeup.
        event.replaceLayer(VanillaGuiLayers.VEHICLE_HEALTH, new com.github.cerealklla.lyfe.client.MountHealthOverlay());
        // Disables vanilla's sleep fade-to-black entirely (2026-10-03 user request) -- there's no
        // removeLayer, so a true no-op replacement is the way to disable a vanilla layer outright,
        // same mechanism as the two replacements above. Requested alongside rest.BedRestListener's
        // own fix for the forced-wake-every-5-seconds bug, whose workaround re-triggers this fade on
        // every resume -- see that class's doc for the full story.
        event.replaceLayer(VanillaGuiLayers.SLEEP_OVERLAY, (graphics, deltaTracker) -> {
        });
    }

    /**
     * Real user report, 2026-10-25: "even in my inventory it's not visually wiping" -- see {@code
     * summoning.client.SummoningStoneCooldownDecorator}'s own doc for why vanilla's real cooldown
     * overlay never renders for this item on its own, and why the generic {@link IItemDecorator}
     * hook (works in any inventory screen, not just the hotbar) is the real fix.
     */
    @SubscribeEvent
    static void onRegisterItemDecorations(RegisterItemDecorationsEvent event) {
        event.register(ModItems.SUMMONING_STONE.get(), new SummoningStoneCooldownDecorator());
    }

    // Catch Bag needs its own pounds-based progress bar, not vanilla's item-count-based one -- see
    // fishing.CatchBagTooltip's own doc for the live bug this replaced.
    @SubscribeEvent
    static void onRegisterTooltipComponents(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(CatchBagTooltip.class, ClientCatchBagTooltip::new);
        event.register(FixedLootTooltip.class, ClientFixedLootTooltip::new);
        event.register(SocketTooltip.class, ClientSocketTooltip::new);
    }

    // Character-count word wrap, not a real pixel-width Font#split (explicit simplification -- this
    // class could safely call Minecraft.getInstance().font here, but Font#split returns
    // List<FormattedCharSequence>, not the List<Component> ItemTooltipEvent#getToolTip() wants, and
    // converting between the two isn't worth it for one cosmetic wrap). Good enough to match the
    // user's own mockup's general line-break feel, not pixel-perfect.
    private static final int RUNEWORD_DESCRIPTION_WRAP_CHARS = 32;

    /** An active Runeword's name (quoted, right under the item title) and its real effect description (wrapped, at the end) -- explicit user mockup, 2026-10-18. */
    @SubscribeEvent
    static void onSocketTooltip(ItemTooltipEvent event) {
        String runewordName = event.getItemStack().get(ModItems.ACTIVE_RUNEWORD_NAME.get());
        if (runewordName == null) {
            return;
        }
        RunewordDefinition def = RunewordCatalog.findByName(runewordName);
        if (def == null) {
            return;
        }
        List<Component> tooltip = event.getToolTip();
        int insertAt = Math.min(1, tooltip.size());
        tooltip.add(insertAt, Component.literal("\"" + def.name() + "\"").withStyle(net.minecraft.ChatFormatting.GRAY));
        for (String line : wordWrap(def.description(), RUNEWORD_DESCRIPTION_WRAP_CHARS)) {
            tooltip.add(Component.literal(line).withStyle(net.minecraft.ChatFormatting.GREEN));
        }
        // Real report, 2026-10-30: nothing on the tooltip said this Runeword only ever matches on a
        // Weapon/Armor/Tool socket (RunewordDefinition#category, already hard-enforced by
        // ServerRunewordStore#definitionsFor -- the same Rune sequence socketed into the wrong
        // category simply never matches at all), so a player could easily socket the right runes
        // into the wrong item and see nothing happen with no clue why. Appended as its own line
        // rather than folded into the description text itself, since every RunewordCatalog entry's
        // description already reads naturally without it.
        tooltip.add(Component.literal(def.category().displayLabel() + " Only").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    }

    private static List<String> wordWrap(String text, int maxCharsPerLine) {
        List<String> lines = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            if (current.length() > 0 && current.length() + 1 + word.length() > maxCharsPerLine) {
                lines.add(current.toString());
                current = new StringBuilder();
            }
            if (current.length() > 0) {
                current.append(' ');
            }
            current.append(word);
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return lines;
    }

    // Weak (plain 60-minute base, or unbound) up to Supreme (bound at a Tier 5 Recallcinite Stone) --
    // 2026-10-09 user request. Index is RecallciniteData#boundPlotTier (0-5), which already IS the
    // Recallcinite Stone Tier (0 = not on one) that RecallciniteListener#cooldownTicksFor uses for
    // the real cooldown-reduction formula -- this is purely a human-readable label for that number.
    private static final String[] RECALLCINITE_STRENGTH_LABELS = {"Weak", "Modest", "Steady", "Potent", "Mighty", "Supreme"};

    /**
     * The Recallcinite Totem's dynamic tooltip lines (Strength + live cooldown countdown) -- MUST
     * live here, not in {@code RecallciniteTotemItem#appendHoverText} itself, after a real confirmed
     * Production crash (2026-10-09): referencing {@code net.minecraft.client.Minecraft} from that
     * common-sourceset class, even behind a runtime {@code Dist.isClient()} check, still crashed
     * dedicated-server mod loading with {@code NoClassDefFoundError:
     * net/minecraft/client/player/LocalPlayer} -- NeoForge's registry-event dispatch eagerly
     * verifies every method in a registered Item's class regardless of whether that branch would
     * ever run on this physical side. This class is genuinely {@code dist = Dist.CLIENT}-gated, the
     * only safe place for this, and {@link ItemTooltipEvent#getEntity()} conveniently hands over the
     * viewing {@code Player} directly, with no {@code Minecraft.getInstance()} call needed at all.
     */
    @SubscribeEvent
    static void onItemTooltip(ItemTooltipEvent event) {
        if (!(event.getItemStack().getItem() instanceof com.github.cerealklla.lyfe.recallcinite.RecallciniteTotemItem)
                || event.getEntity() == null) {
            return;
        }
        var data = event.getEntity().getData(com.github.cerealklla.lyfe.registration.ModAttachments.RECALLCINITE_DATA);

        if (data.boundLocation().isPresent()) {
            event.getToolTip().add(Component.literal("Strength: " + RECALLCINITE_STRENGTH_LABELS[data.boundPlotTier()])
                    .withStyle(net.minecraft.ChatFormatting.AQUA));
        }

        long nowMillis = System.currentTimeMillis();
        if (data.onCooldown(nowMillis)) {
            long millisLeft = data.cooldownEndEpochMillis() - nowMillis;
            long totalSeconds = Math.max(1, millisLeft / 1000);
            long minutes = totalSeconds / 60;
            long seconds = totalSeconds % 60;
            event.getToolTip().add(Component.literal(String.format(java.util.Locale.ROOT, "Recall cooldown: %d:%02d", minutes, seconds))
                    .withStyle(net.minecraft.ChatFormatting.RED));
        }
    }

    @SubscribeEvent
    static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.SEAT.get(), SeatEntityRenderer::new);
        // Spark of Life -- "a small ball of light," rendered as a spinning full-bright Glowstone
        // Dust via vanilla's own ThrownItemRenderer, no new client rendering code needed.
        event.registerEntityRenderer(ModEntities.SPARK_OF_LIFE_PROJECTILE.get(),
                context -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(context, 0.5F, true));
        // Fireball -- a vanilla Fire Charge, full-bright (design doc Section 31).
        event.registerEntityRenderer(ModEntities.FIREBALL_PROJECTILE.get(),
                context -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(context, 0.75F, true));

        // Shipwreck-proximity buff marker (design doc Section 28) -- always renders as nothing
        // visible (Blocks.BARRIER), by design.
        event.registerEntityRenderer(ModEntities.SHIPWRECK_MARKER.get(),
                com.github.cerealklla.lyfe.fishing.client.ShipwreckMarkerRenderer::new);

        // Floating structure icons (2026-10-05 user request, extended same day to every custom
        // crafting/cooking/research/fish-cleaning structure, not just the crafting ladder) -- one
        // generic FloatingIconRenderer per block type, parameterized by how that type's icon is
        // resolved. Crafting structures: that tier's own Sword (tier IS the highest equipment tier
        // craftable there). Cooking structures: that tier's own unique signature dish (Track B).
        // Research Bench/Fish Cleaning Station: untiered, one fixed icon each.
        event.registerBlockEntityRenderer(ModBlockEntities.CRAFTING_STATION.get(), context -> new FloatingIconRenderer<>(LyfeModClient::craftingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.CRAFTING_MAT.get(), context -> new FloatingIconRenderer<>(LyfeModClient::craftingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.TINKER_BENCH.get(), context -> new FloatingIconRenderer<>(LyfeModClient::craftingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.CRAFTING_TABLE_LYFE.get(), context -> new FloatingIconRenderer<>(LyfeModClient::craftingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.ENGINEERS_BENCH.get(), context -> new FloatingIconRenderer<>(LyfeModClient::craftingStructureIcon));

        event.registerBlockEntityRenderer(ModBlockEntities.COOKING_STATION.get(), context -> new FloatingIconRenderer<>(LyfeModClient::cookingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.GRILL.get(), context -> new FloatingIconRenderer<>(LyfeModClient::cookingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.STOVE.get(), context -> new FloatingIconRenderer<>(LyfeModClient::cookingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.OVEN.get(), context -> new FloatingIconRenderer<>(LyfeModClient::cookingStructureIcon));
        event.registerBlockEntityRenderer(ModBlockEntities.CHEF_SET.get(), context -> new FloatingIconRenderer<>(LyfeModClient::cookingStructureIcon));

        event.registerBlockEntityRenderer(ModBlockEntities.RESEARCH_BENCH.get(),
                context -> new FloatingIconRenderer<>(be -> new ItemStack(Items.BOOK)));
        event.registerBlockEntityRenderer(ModBlockEntities.FISH_CLEANING_STATION.get(),
                context -> new FloatingIconRenderer<>(be -> new ItemStack(Items.COD)));
    }

    private static ItemStack craftingStructureIcon(CraftingStructureBlockEntity structure) {
        Identifier itemId = EquipmentTierLadder.structureIconItemId(structure.tier());
        return new ItemStack(BuiltInRegistries.ITEM.getValue(itemId));
    }

    private static ItemStack cookingStructureIcon(CookingStructureBlockEntity structure) {
        Identifier itemId = FoodTierLadder.trackB(structure.tier());
        return new ItemStack(BuiltInRegistries.ITEM.getValue(itemId));
    }

    // Polls the zero-Cartographyr-refs bridge (see ClientWritingRequest's own class doc) for a
    // pending "open the writing dialog" request -- this is the one place allowed to touch
    // Minecraft/Screen for it, since this whole class is already client-dist-gated.
    @SubscribeEvent
    static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.RESEARCH_BENCH.get(), ResearchScreen::new);
        event.register(ModMenus.FISH_CLEANING_STATION.get(), FishCleaningScreen::new);
        event.register(ModMenus.CRAFTING_STRUCTURE.get(), CraftingStructureScreen::new);
        event.register(ModMenus.COOKING_STRUCTURE.get(), CookingStructureScreen::new);
        event.register(ModMenus.REPAIR_STRUCTURE.get(), RepairStructureScreen::new);
        event.register(ModMenus.SOCKETING.get(), SocketingScreen::new);
        event.register(ModMenus.EXTRACTING.get(), ExtractingScreen::new);
        event.register(ModMenus.ALLAY_BOTTLE.get(), com.github.cerealklla.lyfe.summoning.client.AllayBottleScreen::new);
        event.register(ModMenus.COMPANION_TOKEN.get(), com.github.cerealklla.lyfe.companion.client.CompanionTokenScreen::new);
    }

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        ClientXpBarState.tick();
        ClientResearchBarState.tick();
        ClientHuntsmanBarState.tick();
        ClientSpellProficiencyBarState.tick();
        ClientLuckySpotState.tick();
        ClientRecallciniteState.tick();
        com.github.cerealklla.lyfe.hunger.ClientSprintLock.tick();

        ClientWritingRequest.takePending().ifPresent(request -> {
            if (Minecraft.getInstance().screen == null) {
                Minecraft.getInstance().setScreen(new WritingScreen(request.target(), request.knownPlaces()));
            }
        });
        com.github.cerealklla.lyfe.summoning.ClientMountBindNameRequest.takePending().ifPresent(mountEntityId ->
                Minecraft.getInstance().setScreen(new com.github.cerealklla.lyfe.summoning.client.MountBindNameScreen(mountEntityId)));
        com.github.cerealklla.lyfe.summoning.ClientAllayBindRequest.takePending().ifPresent(allayEntityId ->
                Minecraft.getInstance().setScreen(new com.github.cerealklla.lyfe.summoning.client.AllayBindNameScreen(allayEntityId)));
        if (ClientRecallciniteState.takePendingOpenBindConfirm() && Minecraft.getInstance().screen == null) {
            Minecraft.getInstance().setScreen(new RecallciniteBindConfirmScreen());
        }

        // Real bug found live, 2026-10-08: "pressing M should toggle the map on and off" appeared to
        // do nothing at all. Root cause: `while (key.consumeClick())` drains and acts on EVERY queued
        // click in one tick -- if two clicks ever land in the same client tick (a real, documented
        // Minecraft keybind quirk, not exotic), a toggle fires twice and cancels itself out, which
        // looks from the player's side exactly like "nothing happened." A plain open/close action is
        // naturally idempotent against this (opening twice is a no-op), but a TOGGLE must act at most
        // once per tick regardless of how many clicks queued -- drain the clicks first, act once.
        boolean rotationClicked = false;
        while (MINIMAP_TOGGLE_ROTATION.consumeClick()) {
            rotationClicked = true;
        }
        if (rotationClicked) {
            var togglePlayer = Minecraft.getInstance().player;
            // Locked below this level (2026-10-15 re-shuffle) -- orientation stays Fixed until then
            // regardless of what's stored, so there's nothing meaningful to toggle yet.
            if (togglePlayer != null && Lyfe.getLevel(togglePlayer, Skills.EXPEDITIONIST_ID) >= ExpeditionistConstants.ORIENTATION_TOGGLE_UNLOCK_LEVEL) {
                ClientMinimapState.setAutoRotate(!ClientMinimapState.autoRotate());
            }
        }
        // Waypoint auto-removal (design spec: "within ~10 blocks ... automatically removed") -- see
        // ClientWaypointState's own doc. Also cleared outright on a dimension change, same
        // simplification that class's doc already flags.
        var player = Minecraft.getInstance().player;
        if (player != null && ClientWaypointState.isSet()) {
            if (!ClientWaypointState.dimension().equals(Optional.of(player.level().dimension()))) {
                ClientWaypointState.clear();
            } else {
                var waypoint = ClientWaypointState.pos().orElseThrow();
                // Horizontal (X/Z) distance only -- a real bug found live, 2026-10-07: the waypoint's
                // own Y is just whatever the player's Y happened to be *when they clicked the map*
                // (the Map has no real elevation data to target), not the actual ground height at the
                // target. A full 3D distanceTo() against that bogus Y could stay well over 10 even
                // while standing exactly on the right X/Z (e.g. clicked from a hill, target was at a
                // lower elevation), so the waypoint would never clear. "Within ~10 blocks" of a map
                // waypoint should mean horizontal proximity, not a literal 3D sphere around a
                // meaningless Y.
                double dx = player.getX() - (waypoint.getX() + 0.5);
                double dz = player.getZ() - (waypoint.getZ() + 0.5);
                if (Math.hypot(dx, dz) <= WAYPOINT_AUTO_REMOVE_DISTANCE) {
                    ClientWaypointState.clear();
                }
            }
        }

        // Passively fills map.cache.TerrainCache as the player walks around -- see that class's own
        // doc. A no-op once the current chunk and its ring are already cached, so this is cheap on
        // every tick it doesn't actually have new terrain to sample.
        var level = Minecraft.getInstance().level;
        if (player != null && level != null) {
            TerrainCachePassiveSampler.tick(level, player);
        }

        ticksSinceLastTerrainCacheFlush++;
        if (ticksSinceLastTerrainCacheFlush >= TERRAIN_CACHE_FLUSH_INTERVAL_TICKS) {
            ticksSinceLastTerrainCacheFlush = 0;
            TerrainCache.flushDirty();
        }
    }

    // Waypoint is purely client-side/ephemeral (see ClientWaypointState's own doc) and must not
    // survive a relog into a different world -- the static field otherwise persists across the
    // disconnect. TerrainCache is flushed to disk here too (a normal disconnect shouldn't lose the
    // last few seconds of exploration since the periodic flush) and then cleared from memory so a
    // different world/server joined afterward starts clean rather than inheriting stale regions.
    @SubscribeEvent
    static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientWaypointState.clear();
        TerrainCache.flushDirty();
        TerrainCache.clearAll();
        com.github.cerealklla.lyfe.map.cache.ClientServerAddressOverride.clear();
    }

    /**
     * Purely diagnostic, 2026-10-23 -- see {@code map.cache.ReportServerAddressPayload}'s own doc.
     * Reports the real, raw {@code ServerData#ip} the client just resolved for a multiplayer server
     * (no-op for singleplayer, where {@link MapStorageKey} never reads this field at all), so a real
     * "Map keeps getting wiped every server update" report can be checked for address-string drift
     * across sessions directly from server logs.
     */
    @SubscribeEvent
    static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        var currentServer = Minecraft.getInstance().getCurrentServer();
        if (currentServer == null) {
            return;
        }
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ServerboundCustomPayloadPacket(
                    new com.github.cerealklla.lyfe.map.cache.ReportServerAddressPayload(currentServer.ip)));
        }
    }

    /**
     * Injects a "Cartographyr" button into vanilla's own {@code SignEditScreen} (2026-09-25, see
     * decisions.md) -- rides on vanilla's real sign-placement flow entirely instead of a special
     * trigger item. Only shown for a sign placed directly on a fence post ({@link BlockTags#FENCES}
     * below it) whose front text is still completely blank -- a practical proxy for "this is the
     * screen vanilla auto-opened right after initial placement," which is the only time this
     * screen naturally opens without the player deliberately re-editing. Clicking it closes the
     * vanilla screen (its own {@code removed()} submits whatever blank/partial text is currently
     * in the fields, same as any other vanilla sign edit) and asks the server for the known-places
     * picker via {@link RequestWritingScreenPayload}; declining (typing normal text and hitting
     * Done instead) leaves a completely ordinary vanilla sign.
     */
    @SubscribeEvent
    static void onScreenInit(ScreenEvent.Init.Post event) {
        if (SIGN_FIELD == null || !ModList.get().isLoaded("cartographyr")) {
            return;
        }
        if (!(event.getScreen() instanceof SignEditScreen screen)) {
            return;
        }
        SignBlockEntity sign;
        try {
            sign = (SignBlockEntity) SIGN_FIELD.get(screen);
        } catch (IllegalAccessException e) {
            return;
        }
        if (sign == null) {
            return;
        }
        var pos = sign.getBlockPos();
        var level = Minecraft.getInstance().level;
        if (level == null || !level.getBlockState(pos.below()).is(BlockTags.FENCES)) {
            return;
        }
        boolean blank = true;
        for (Component message : sign.getText(true).getMessages(false)) {
            if (!message.getString().isEmpty()) {
                blank = false;
                break;
            }
        }
        if (!blank) {
            return;
        }

        int centerX = screen.width / 2;
        int buttonY = screen.height / 4 + 144 - 24;
        event.addListener(Button.builder(Component.literal("Cartographyr"), b -> {
            Minecraft.getInstance().setScreen(null);
            var connection = Minecraft.getInstance().getConnection();
            if (connection != null) {
                connection.send(new ServerboundCustomPayloadPacket(new RequestWritingScreenPayload(WritingTarget.sign(pos))));
            }
        }).bounds(centerX - 100, buttonY, 200, 20).build());
    }

    /**
     * Injects a "Bind to Summoning Stone" button into vanilla's own {@code HorseInventoryScreen}
     * (design doc Section 26) -- the one single screen/menu pair every rideable mount with an
     * inventory opens through (Horse, Donkey, Mule, Llama, Camel, Skeleton/Zombie Horse -- confirmed
     * against the decompiled source: no per-species subclasses exist), so this needs no per-entity-
     * type special-casing at all. Sends {@link RequestMountBindPayload} on click; the server does
     * all real validation (never trusts this button was clicked honestly) -- see
     * {@code MountBindListener}'s own doc.
     */
    @SubscribeEvent
    static void onMountScreenInit(ScreenEvent.Init.Post event) {
        if (MOUNT_FIELD == null) {
            return;
        }
        if (!(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.HorseInventoryScreen screen)) {
            return;
        }
        if (!(screen.getMenu() instanceof net.minecraft.world.inventory.AbstractMountInventoryMenu menu)) {
            return;
        }
        net.minecraft.world.entity.LivingEntity mount;
        try {
            mount = (net.minecraft.world.entity.LivingEntity) MOUNT_FIELD.get(menu);
        } catch (IllegalAccessException e) {
            return;
        }
        if (mount == null) {
            return;
        }
        // Real report, 2026-10-21: re-binding an already-summoned mount let a player duplicate it
        // (see SUMMONED_MOUNT_OWNER's own doc in ModAttachments for the full exploit). Its presence
        // (now synced) means this mount is currently out from some Summoning Stone -- don't offer
        // the button at all in that case. MountBindListener rejects it server-side too regardless.
        if (mount.getExistingData(com.github.cerealklla.lyfe.registration.ModAttachments.SUMMONED_MOUNT_OWNER).isPresent()) {
            return;
        }
        int mountEntityId = mount.getId();
        // Real report, 2026-10-21 (second screenshot): the previous fix still overlapped the
        // inventory, because it centered a 200-wide button across the whole screen -- almost
        // double the panel's own 176px width (AbstractContainerScreen's real default, confirmed
        // against the decompiled source's 3-arg constructor overload: `this(menu, inventory,
        // title, 176, 166)`, which AbstractMountInventoryScreen never overrides). The actual empty
        // area the user pointed at is the real "chest slot" zone AbstractMountInventoryScreen's own
        // extractBackground reserves at `xo + 79, yo + 17`, 54 tall -- rendered empty here only
        // because a Skeleton Horse has no chest (HorseInventoryScreen#shouldRenderArmorSlot is also
        // false for it, so only the saddle slot shows on the left). `centerX` already lines up with
        // the panel's own horizontal center (the panel itself is screen-centered), so the panel's
        // left edge is `centerX - 88`; the empty zone's left edge is 79px right of that.
        int centerX = screen.width / 2;
        int panelLeft = centerX - 88;
        int buttonX = panelLeft + 81; // 79 (zone start) + 2px breathing room.
        int buttonWidth = 86; // zone is 90px wide (79 to 169); leaves a couple px margin each side.
        int buttonY;
        if (TOP_POS_FIELD != null) {
            try {
                int topPos = (int) TOP_POS_FIELD.get(screen);
                buttonY = topPos + 34; // vertically centers a 20-tall button in the 54-tall zone.
            } catch (IllegalAccessException e) {
                buttonY = screen.height / 2 - 49; // equivalent to topPos + 34 when topPos = height/2 - 83.
            }
        } else {
            buttonY = screen.height / 2 - 49;
        }
        event.addListener(Button.builder(Component.literal("Bind"), b -> {
            var connection = Minecraft.getInstance().getConnection();
            if (connection != null) {
                connection.send(new ServerboundCustomPayloadPacket(new RequestMountBindPayload(mountEntityId)));
            }
        }).tooltip(Tooltip.create(Component.literal("Bind to Summoning Stone")))
                .bounds(buttonX, buttonY, buttonWidth, 20).build());
    }
}
