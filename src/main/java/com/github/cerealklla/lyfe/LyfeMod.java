package com.github.cerealklla.lyfe;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import com.github.cerealklla.lyfe.combat.AssistTracker;
import com.github.cerealklla.lyfe.combat.CombatSkillListener;
import com.github.cerealklla.lyfe.cook.VanillaFoodRecipeStripper;
import com.github.cerealklla.lyfe.craft.EquipmentDefaultComponents;
import com.github.cerealklla.lyfe.craft.ProficiencyDurabilityListener;
import com.github.cerealklla.lyfe.craft.VanillaRecipeStripper;
import com.github.cerealklla.lyfe.gathering.ExcavatorListener;
import com.github.cerealklla.lyfe.debug.DebugCommands;
import com.github.cerealklla.lyfe.durability.UnbreakableArmorListener;
import com.github.cerealklla.lyfe.durability.UnbreakableToolListener;
import com.github.cerealklla.lyfe.fishing.FishermanListener;
import com.github.cerealklla.lyfe.fishing.ShipwreckMarkerListener;
import com.github.cerealklla.lyfe.fishing.LockedChestUnlockListener;
import com.github.cerealklla.lyfe.fishing.LuckySpotPayload;
import com.github.cerealklla.lyfe.farming.FarmerListener;
import com.github.cerealklla.lyfe.gathering.GatheringListener;
import com.github.cerealklla.lyfe.gathering.LeafDecayAccelerator;
import com.github.cerealklla.lyfe.gathering.SaplingAutoReplant;
import com.github.cerealklla.lyfe.heartiness.HeartinessListener;
import com.github.cerealklla.lyfe.hunger.HungerListener;
import com.github.cerealklla.lyfe.huntsman.HuntsmanListener;
import com.github.cerealklla.lyfe.huntsman.HuntsmanLootBonusListener;
import com.github.cerealklla.lyfe.huntsman.QuarryKnowledgeProgressPayload;
import com.github.cerealklla.lyfe.huntsman.client.ClientHuntsmanBarState;
import com.github.cerealklla.lyfe.location.ClientLocationState;
import com.github.cerealklla.lyfe.location.LocationPayload;
import com.github.cerealklla.lyfe.location.LocationTracker;
import com.github.cerealklla.lyfe.map.ClientMapState;
import com.github.cerealklla.lyfe.map.ClientQuestWaypointState;
import com.github.cerealklla.lyfe.map.MapDataListener;
import com.github.cerealklla.lyfe.map.MapSettlementsPayload;
import com.github.cerealklla.lyfe.map.QuestWaypointPayload;
import com.github.cerealklla.lyfe.map.RequestMapDataPayload;
import com.github.cerealklla.lyfe.minimap.ClientMinimapState;
import com.github.cerealklla.lyfe.minimap.ClientWyrldPieceState;
import com.github.cerealklla.lyfe.minimap.MinimapEntitiesPayload;
import com.github.cerealklla.lyfe.minimap.MinimapTracker;
import com.github.cerealklla.lyfe.minimap.WyrldPieceSyncPayload;
import com.github.cerealklla.lyfe.minimap.WyrldPieceTracker;
import com.github.cerealklla.lyfe.repair.RepairInteractionListener;
import com.github.cerealklla.lyfe.socket.GemDropListener;
import com.github.cerealklla.lyfe.socket.PreSocketedGearInjector;
import com.github.cerealklla.lyfe.socket.RuneDropListener;
import com.github.cerealklla.lyfe.socket.RuneLootInjector;
import com.github.cerealklla.lyfe.socket.RunewordBootstrap;
import com.github.cerealklla.lyfe.socket.RunewordEffectListener;
import com.github.cerealklla.lyfe.socket.SocketDiscoveryListener;
import com.github.cerealklla.lyfe.knowledge.ClientWritingRequest;
import com.github.cerealklla.lyfe.knowledge.KnowledgeProximityTicker;
import com.github.cerealklla.lyfe.knowledge.OpenWritingScreenPayload;
import com.github.cerealklla.lyfe.knowledge.RequestWritingScreenPayload;
import com.github.cerealklla.lyfe.knowledge.SignListener;
import com.github.cerealklla.lyfe.knowledge.SubmitWritingPayload;
import com.github.cerealklla.lyfe.loot.RecipeNoteLootInjector;
import com.github.cerealklla.lyfe.loot.ResearchNoteLootInjector;
import com.github.cerealklla.lyfe.merchant.MerchantListener;
import com.github.cerealklla.lyfe.recallcinite.ConfirmRecallciniteBindPayload;
import com.github.cerealklla.lyfe.recallcinite.OpenRecallciniteBindConfirmPayload;
import com.github.cerealklla.lyfe.recallcinite.RecallciniteChannelProgressPayload;
import com.github.cerealklla.lyfe.recallcinite.RecallciniteListener;
import com.github.cerealklla.lyfe.recallcinite.client.ClientRecallciniteState;
import com.github.cerealklla.lyfe.research.PassiveDurabilityResearchListener;
import com.github.cerealklla.lyfe.research.ResearchProgressPayload;
import com.github.cerealklla.lyfe.research.client.ClientResearchBarState;
import com.github.cerealklla.lyfe.reincarnation.ReincarnationListener;
import com.github.cerealklla.lyfe.registration.ModAttachments;
import com.github.cerealklla.lyfe.registration.ModAttributes;
import com.github.cerealklla.lyfe.registration.ModBlockEntities;
import com.github.cerealklla.lyfe.registration.ModBlocks;
import com.github.cerealklla.lyfe.registration.ModEntities;
import com.github.cerealklla.lyfe.registration.ModFoodItems;
import com.github.cerealklla.lyfe.registration.ModItems;
import com.github.cerealklla.lyfe.registration.ModMenus;
import com.github.cerealklla.lyfe.registration.ModMobEffects;
import com.github.cerealklla.lyfe.registration.ModRecipes;
import com.github.cerealklla.lyfe.rest.BedRestListener;
import com.github.cerealklla.lyfe.skill.Skills;
import com.github.cerealklla.lyfe.swim.SwimmerListener;
import com.github.cerealklla.lyfe.xpbar.XpGainPayload;
import com.github.cerealklla.lyfe.xpbar.client.ClientXpBarState;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.LootTableLoadEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

// The value here must match the modId entry in META-INF/neoforge.mods.toml (sourced from mod_id in gradle.properties)
@Mod(LyfeMod.MODID)
public class LyfeMod {
    public static final String MODID = "lyfe";
    public static final Logger LOGGER = LogUtils.getLogger();

    // The one real address players are meant to connect through -- see map.cache.MapStorageKey's own
    // doc for why the full Map's TerrainCache is keyed off this at all. Hardcoded to match the root
    // project's own established convention for Production's canonical hostname (its CLAUDE.md has
    // treated "kyngdoms.game-server.cc" as this suite's one true address since 2026-09-28).
    private static final String CANONICAL_SERVER_ADDRESS = "kyngdoms.game-server.cc";

    public LyfeMod(IEventBus modEventBus, ModContainer modContainer) {
        ModAttachments.ATTACHMENT_TYPES.register(modEventBus);
        ModItems.DATA_COMPONENTS.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModFoodItems.ITEMS.register(modEventBus);
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlocks.ITEMS.register(modEventBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        ModMenus.MENU_TYPES.register(modEventBus);
        ModMobEffects.MOB_EFFECTS.register(modEventBus);
        ModEntities.ENTITIES.register(modEventBus);
        ModAttributes.ATTRIBUTES.register(modEventBus);
        ModRecipes.RECIPE_SERIALIZERS.register(modEventBus);
        Skills.bootstrap();

        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::registerPayloads);
        modEventBus.addListener(EquipmentDefaultComponents::onModifyDefaultComponents);
        modEventBus.addListener(ModAttributes::onEntityAttributeModification);

        NeoForge.EVENT_BUS.register(new GatheringListener());
        NeoForge.EVENT_BUS.register(new LeafDecayAccelerator());
        NeoForge.EVENT_BUS.register(new SaplingAutoReplant());
        NeoForge.EVENT_BUS.register(new FarmerListener());
        NeoForge.EVENT_BUS.register(new HungerListener());
        NeoForge.EVENT_BUS.register(new ReincarnationListener());
        NeoForge.EVENT_BUS.register(new RecallciniteListener());
        NeoForge.EVENT_BUS.register(new SwimmerListener());
        NeoForge.EVENT_BUS.register(new HeartinessListener());
        NeoForge.EVENT_BUS.register(new BedRestListener());
        NeoForge.EVENT_BUS.register(new VanillaRecipeStripper());
        NeoForge.EVENT_BUS.register(new VanillaFoodRecipeStripper());
        NeoForge.EVENT_BUS.register(new FishermanListener());
        NeoForge.EVENT_BUS.register(new ShipwreckMarkerListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.AllayInteractionListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.AllayGoalInjectionListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.AllayCombatEventListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.AllayDeathListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.companion.CompanionDeathListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.companion.CompanionMountTicker());
        NeoForge.EVENT_BUS.register(new LockedChestUnlockListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.cook.FoodStarterPackListener());
        NeoForge.EVENT_BUS.register(new CombatSkillListener());
        NeoForge.EVENT_BUS.register(new AssistTracker());
        NeoForge.EVENT_BUS.register(new HuntsmanListener());
        // Huntsman's first real level-based perk, 2026-10-28 -- see that class's own doc.
        NeoForge.EVENT_BUS.register(new HuntsmanLootBonusListener());
        NeoForge.EVENT_BUS.register(new ExcavatorListener());
        NeoForge.EVENT_BUS.register(new ProficiencyDurabilityListener());
        NeoForge.EVENT_BUS.register(new PassiveDurabilityResearchListener());
        NeoForge.EVENT_BUS.register(new UnbreakableToolListener());
        NeoForge.EVENT_BUS.register(new UnbreakableArmorListener());
        NeoForge.EVENT_BUS.register(new RepairInteractionListener());
        NeoForge.EVENT_BUS.register(new RunewordBootstrap());
        NeoForge.EVENT_BUS.register(new RunewordEffectListener());
        NeoForge.EVENT_BUS.register(new RuneDropListener());
        NeoForge.EVENT_BUS.register(new GemDropListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.loot.GoldFindDropListener());
        NeoForge.EVENT_BUS.register(new SocketDiscoveryListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.socket.RuneBackfillListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.combat.CombatStateTracker());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.mana.ManaListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.magician.MagicianListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.magician.ChainLightningCasting()); // bounce scheduler, design doc Section 29
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.OrphanedSummons()); // summon-dupe guard
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.magician.BoSkillListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.SummoningDistanceTicker());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.SummonedMountDeathListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.summoning.SummonDimensionChangeListener());
        NeoForge.EVENT_BUS.addListener((LootTableLoadEvent event) -> RuneLootInjector.onLootTableLoad(event));
        NeoForge.EVENT_BUS.addListener((LootTableLoadEvent event) -> PreSocketedGearInjector.onLootTableLoad(event));
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.socket.MobEquipmentSocketListener());
        NeoForge.EVENT_BUS.register(new com.github.cerealklla.lyfe.craft.GoldSpawnEquipmentListener());
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> DebugCommands.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((LootTableLoadEvent event) -> ResearchNoteLootInjector.onLootTableLoad(event));
        NeoForge.EVENT_BUS.addListener((LootTableLoadEvent event) -> RecipeNoteLootInjector.onLootTableLoad(event));

        // Soft dependency (design doc Section 8): LocationTracker and SignListener both compile
        // against Cartographyr's real API (a compileOnly dependency, see build.gradle), but are
        // only ever constructed/registered -- and so only ever actually call that API -- when
        // Cartographyr is confirmed loaded at runtime. The sign/map items themselves (ModItems)
        // stay registered unconditionally, same as PlayerSkills et al -- only the interaction
        // logic that reads Cartographyr's data needs the gate.
        if (ModList.get().isLoaded("cartographyr")) {
            NeoForge.EVENT_BUS.register(new LocationTracker());
            NeoForge.EVENT_BUS.register(new SignListener());
            NeoForge.EVENT_BUS.register(new KnowledgeProximityTicker());
            // Minimap plot/settlement outlines (see MinimapTracker's own doc) -- the minimap's
            // terrain itself needs no Cartographyr data at all (pure client-side world sampling),
            // only this outline half does.
            NeoForge.EVENT_BUS.register(new MinimapTracker());
        }

        // Merchant skill (design doc / decisions.md, 2026-09-26): gated on Yconomics being loaded,
        // same soft-dependency shape as the Cartographyr-gated skills above -- the whole point of
        // this skill is Coin Purse tier integration, so there's no meaningful standalone mode.
        if (ModList.get().isLoaded("yconomics")) {
            NeoForge.EVENT_BUS.register(new MerchantListener());
        }

        // The old unconditional-on-login debug item grant (removed 2026-10-02, see decisions.md)
        // was replaced with a Dev Kyt contribution (/kyt getDev) the same day, but as of 2026-10-05
        // every item that contribution ever listed now has a real crafting recipe of its own (see
        // decisions.md's full remove-by-remove history) -- Research Bench and Fish Cleaning Station,
        // the last two, just gained theirs.

        // Re-added 2026-10-25, explicit user request -- a ready-to-use Summoning Stone, already
        // bound to a synthetic tamed/saddled horse, so testing Caryvan's new animal-drawn carts
        // doesn't require first manually taming/saddling/binding a real one. See
        // summoning.DevSummoningStoneContribution's own doc.
        if (ModList.get().isLoaded("kyt")) {
            com.github.cerealklla.kyt.api.Kyt.registerDevKytContribution(
                    com.github.cerealklla.lyfe.summoning.DevSummoningStoneContribution::build);
        }

        // Shop auto-seeding (design doc Section 19.9, 2026-10-05) -- registers this mod's own Zone
        // Types' Shop catalogs (Armorer/Blacksmith/Grocer/Restaurant) with Settlemynts' open
        // registry. See structure.ShopSeedCatalogs' own doc for why these four specifically live
        // here, not Blueprynts.
        if (ModList.get().isLoaded("settlemynts")) {
            com.github.cerealklla.lyfe.structure.ShopSeedCatalogs.registerAll();
        }

        // Minimap Wyrld Space special case (explicit user request, 2026-11-12) -- the terrain
        // sampling/rendering side needs no TinyWyrlds data at all (same "pure client-side" shape
        // as the rest of the minimap), only this tracker, which resolves which real piece a player
        // is standing inside. See minimap.TinyWyrldsMinimapBridge's own doc for why the minimap's
        // dimension-id CHECK itself still doesn't need this dependency at all.
        if (ModList.get().isLoaded("tinywyrlds")) {
            NeoForge.EVENT_BUS.register(new WyrldPieceTracker());
        }
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("Lyfe common setup");
        com.github.cerealklla.nuclyus.statbar.StatBarRegistry.register(new com.github.cerealklla.lyfe.mana.ManaStatBarProvider());
        // Real design correction, 2026-10-28 -- see BoStaffClassification's own doc: Nature Staff is
        // the first (not the only) Bo Staff-classified weapon. Tiers match NatureStaffLadder's own
        // 1-5 Stone-Diamond numbering exactly, already on the same universal scale ToolTierUnlocks
        // uses -- no conversion needed.
        com.github.cerealklla.lyfe.magician.BoStaffClassification.register(com.github.cerealklla.lyfe.registration.ModItems.NATURE_STAFF_T1.get(), 1);
        com.github.cerealklla.lyfe.magician.BoStaffClassification.register(com.github.cerealklla.lyfe.registration.ModItems.NATURE_STAFF_T2.get(), 2);
        com.github.cerealklla.lyfe.magician.BoStaffClassification.register(com.github.cerealklla.lyfe.registration.ModItems.NATURE_STAFF_T3.get(), 3);
        com.github.cerealklla.lyfe.magician.BoStaffClassification.register(com.github.cerealklla.lyfe.registration.ModItems.NATURE_STAFF_T4.get(), 4);
        com.github.cerealklla.lyfe.magician.BoStaffClassification.register(com.github.cerealklla.lyfe.registration.ModItems.NATURE_STAFF_T5.get(), 5);
        // Spark/Ember Staves (2026-11-29) are Nature Staff copies, Bo included -- register every staff item by its own Tier.
        for (net.minecraft.world.item.Item item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
            if (item instanceof com.github.cerealklla.lyfe.magician.NatureStaffItem staff
                    && staff.kind() != com.github.cerealklla.lyfe.craft.StaffKind.NATURE) {
                com.github.cerealklla.lyfe.magician.BoStaffClassification.register(staff, staff.tier());
            }
        }
    }

    // Registered unconditionally (not gated on Cartographyr being loaded): harmless to register
    // the schema even if it's never used, and it must happen from a single call site regardless --
    // RegisterPayloadHandlersEvent shares one global network registry per modid, so a second
    // registration call anywhere else throws "already registered" (a mistake already made and
    // fixed once in Cartographyr's own version of this feature; see that mod's decisions.md).
    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(LocationPayload.TYPE, LocationPayload.STREAM_CODEC,
                (payload, context) -> ClientLocationState.set(payload.kingdomLine(), payload.line1(), payload.line2()));

        // Drives the transient XP bar HUD (replaces the old per-skill chat announcements,
        // 2026-10-02) -- sent centrally from api.Lyfe#addXp, so this handler covers every skill.
        event.registrar("1").playToClient(XpGainPayload.TYPE, XpGainPayload.STREAM_CODEC,
                (payload, context) -> ClientXpBarState.onXpGain(payload.skillId(), payload.oldXp(), payload.newXp()));

        // Fisherman's one-player-visible "lucky spot" bonus (design doc Section D) -- never
        // broadcast to anyone but the casting player, rendered client-side as a particle effect.
        event.registrar("1").playToClient(LuckySpotPayload.TYPE, LuckySpotPayload.STREAM_CODEC,
                (payload, context) -> com.github.cerealklla.lyfe.fishing.client.ClientLuckySpotState.set(payload.pos()));

        // Drives the transient research-progress HUD (2026-10-03, user request) -- sent from both
        // ResearchMenu (a real Research Bench attempt) and ResearchNoteItem (a note), so this one
        // handler covers both research paths.
        event.registrar("1").playToClient(ResearchProgressPayload.TYPE, ResearchProgressPayload.STREAM_CODEC,
                (payload, context) -> ClientResearchBarState.onProgress(
                        payload.resultId(), payload.oldPoints(), payload.newPoints(), payload.threshold()));

        // Quarry Knowledge progress HUD (Huntsman skill, 2026-10-16) -- same shape as the Research
        // progress payload just above.
        event.registrar("1").playToClient(QuarryKnowledgeProgressPayload.TYPE, QuarryKnowledgeProgressPayload.STREAM_CODEC,
                (payload, context) -> ClientHuntsmanBarState.onProgress(
                        payload.mobType(), payload.oldKills(), payload.newKills()));

        // Spell Proficiency progress HUD (Magician/Spark of Life, 2026-10-21) -- same shape as the
        // Quarry Knowledge progress payload just above.
        event.registrar("1").playToClient(com.github.cerealklla.lyfe.magician.SpellProficiencyProgressPayload.TYPE,
                com.github.cerealklla.lyfe.magician.SpellProficiencyProgressPayload.STREAM_CODEC,
                (payload, context) -> com.github.cerealklla.lyfe.magician.client.ClientSpellProficiencyBarState.onProgress(
                        payload.spellId(), payload.oldProgress(), payload.newProgress()));

        // Spell Aspects (design doc Section 30, 2026-11-29) -- Save mix / unlock next Aspect.
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.magician.aspect.SaveSpellAspectMixPayload.TYPE,
                com.github.cerealklla.lyfe.magician.aspect.SaveSpellAspectMixPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.github.cerealklla.lyfe.magician.aspect.SpellAspectService.saveMix(serverPlayer, payload.targetEntityId(), payload.spellId(), payload.weights());
                    }
                });
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.magician.aspect.UnlockSpellAspectPayload.TYPE,
                com.github.cerealklla.lyfe.magician.aspect.UnlockSpellAspectPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.github.cerealklla.lyfe.magician.aspect.SpellAspectService.unlockNext(serverPlayer, payload.targetEntityId(), payload.spellId());
                    }
                });

        // Summoning Stone bind flow (design doc Section 26) -- mirrors Recallcinite's own
        // validate -> open-confirm -> re-validate-and-finalize shape.
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.summoning.RequestMountBindPayload.TYPE,
                com.github.cerealklla.lyfe.summoning.RequestMountBindPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.github.cerealklla.lyfe.summoning.MountBindListener.requestBind(serverPlayer, payload);
                    }
                });
        // Server-to-client: written into the zero-client-ref ClientMountBindNameRequest bridge, same
        // reasoning as OpenWritingScreenPayload's own handler -- this method must stay harmless to
        // class-load on a dedicated server.
        event.registrar("1").playToClient(com.github.cerealklla.lyfe.summoning.OpenMountBindNameScreenPayload.TYPE,
                com.github.cerealklla.lyfe.summoning.OpenMountBindNameScreenPayload.STREAM_CODEC,
                (payload, context) -> com.github.cerealklla.lyfe.summoning.ClientMountBindNameRequest.request(payload.mountEntityId()));
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.summoning.ConfirmMountBindPayload.TYPE,
                com.github.cerealklla.lyfe.summoning.ConfirmMountBindPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.github.cerealklla.lyfe.summoning.MountBindListener.confirmBind(serverPlayer, payload);
                    }
                });

        // Allay in a Bottle bind flow (design doc Section 27) -- triggered by a direct world
        // interaction (see AllayInteractionListener), not a GUI button, so there's no separate
        // "request" payload -- only the open-naming-screen push and the real confirm.
        event.registrar("1").playToClient(com.github.cerealklla.lyfe.summoning.OpenAllayBindNameScreenPayload.TYPE,
                com.github.cerealklla.lyfe.summoning.OpenAllayBindNameScreenPayload.STREAM_CODEC,
                (payload, context) -> com.github.cerealklla.lyfe.summoning.ClientAllayBindRequest.request(payload.allayEntityId()));
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.summoning.ConfirmAllayBindPayload.TYPE,
                com.github.cerealklla.lyfe.summoning.ConfirmAllayBindPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.github.cerealklla.lyfe.summoning.AllayBindListener.confirmBind(serverPlayer, payload);
                    }
                });
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.summoning.RenameAllayBottlePayload.TYPE,
                com.github.cerealklla.lyfe.summoning.RenameAllayBottlePayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.github.cerealklla.lyfe.summoning.AllayBindListener.renameBottle(serverPlayer, payload);
                    }
                });
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.companion.RenameCompanionTokenPayload.TYPE,
                com.github.cerealklla.lyfe.companion.RenameCompanionTokenPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.github.cerealklla.lyfe.companion.CompanionTokenItem.renameToken(serverPlayer, payload);
                    }
                });

        // Registered unconditionally, same reasoning as LocationPayload above -- MinimapTracker is
        // only ever constructed (and so only ever actually sends this) when Cartographyr is loaded,
        // but the handler itself must exist regardless (one global network registry per modid).
        event.registrar("1").playToClient(MinimapEntitiesPayload.TYPE, MinimapEntitiesPayload.STREAM_CODEC,
                (payload, context) -> {
                    ClientMinimapState.setOutlines(payload.outlines());
                    ClientMinimapState.setPriorityMarkers(payload.priorityMarkers());
                });

        // Registered unconditionally, same reasoning as MinimapEntitiesPayload above -- WyrldPieceTracker
        // is only ever constructed (and so only ever actually sends this) when TinyWyrlds is loaded.
        event.registrar("1").playToClient(WyrldPieceSyncPayload.TYPE, WyrldPieceSyncPayload.STREAM_CODEC,
                (payload, context) -> ClientWyrldPieceState.set(payload.present(), payload.min(), payload.maxExclusive()));

        // Client-side handler writes into the zero-Cartographyr-refs ClientWritingRequest bridge
        // (see its own class doc) rather than opening the Screen directly here -- this method must
        // stay harmless to class-load on a dedicated server, and Screen/Minecraft are client-only.
        event.registrar("1").playToClient(OpenWritingScreenPayload.TYPE, OpenWritingScreenPayload.STREAM_CODEC,
                (payload, context) -> ClientWritingRequest.request(
                        new ClientWritingRequest.Request(payload.target(), payload.knownPlaces())));

        // Guarded even though SignListener is only ever registered as a listener when Cartographyr
        // is loaded -- this handler could otherwise still be invoked by a stray/malicious packet on
        // a Cartographyr-less server, and this keeps that path an explicit no-op rather than relying
        // solely on the listener-registration gate.
        event.registrar("1").playToServer(SubmitWritingPayload.TYPE, SubmitWritingPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (ModList.get().isLoaded("cartographyr") && context.player() instanceof ServerPlayer serverPlayer) {
                        SignListener.handleSubmit(serverPlayer, payload);
                    }
                });

        // Client-initiated: sent when a player clicks the "Cartographyr" button injected into
        // vanilla's own SignEditScreen (see LyfeModClient) -- see SignListener#requestSignWritingScreen.
        event.registrar("1").playToServer(RequestWritingScreenPayload.TYPE, RequestWritingScreenPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (ModList.get().isLoaded("cartographyr") && context.player() instanceof ServerPlayer serverPlayer) {
                        SignListener.requestSignWritingScreen(serverPlayer, payload.target());
                    }
                });

        // map.client.MapScreen's settlement-dot data (2026-10-07) -- same Cartographyr-loaded guard
        // as every other handler here; without Cartographyr, the client simply never gets a reply
        // and the Map just shows no dots, same as "no settlements known yet."
        event.registrar("1").playToServer(RequestMapDataPayload.TYPE, RequestMapDataPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (ModList.get().isLoaded("cartographyr") && context.player() instanceof ServerPlayer serverPlayer) {
                        MapDataListener.handleRequest(serverPlayer);
                    }
                });
        event.registrar("1").playToClient(MapSettlementsPayload.TYPE, MapSettlementsPayload.STREAM_CODEC,
                (payload, context) -> ClientMapState.setSettlements(payload.settlements()));

        // Real report, 2026-10-23: "their Map keeps getting wiped every time we do a server update."
        // See map.cache.MapStorageKey's own doc for the root cause (ServerData#ip not being
        // perfectly stable across the forced reconnect every AutoModpack mod update triggers). If a
        // client's reported address genuinely disagrees with this server's own canonical one (after
        // normalizing away harmless case/port variation), log it for later debugging and correct the
        // client immediately rather than letting it keep reading/writing the wrong on-disk key for
        // the rest of the session.
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.map.cache.ReportServerAddressPayload.TYPE,
                com.github.cerealklla.lyfe.map.cache.ReportServerAddressPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                        return;
                    }
                    String reportedNormalized = com.github.cerealklla.lyfe.map.cache.ServerAddressNormalizer.normalize(payload.rawAddress());
                    String canonicalNormalized = com.github.cerealklla.lyfe.map.cache.ServerAddressNormalizer.normalize(CANONICAL_SERVER_ADDRESS);
                    if (!reportedNormalized.equals(canonicalNormalized)) {
                        LOGGER.warn("TerrainCache address drift detected: player={} reported='{}' expected='{}'",
                                serverPlayer.getGameProfile().name(), payload.rawAddress(), CANONICAL_SERVER_ADDRESS);
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(serverPlayer,
                                new com.github.cerealklla.lyfe.map.cache.CorrectServerAddressPayload(CANONICAL_SERVER_ADDRESS));
                    }
                });
        event.registrar("1").playToClient(com.github.cerealklla.lyfe.map.cache.CorrectServerAddressPayload.TYPE,
                com.github.cerealklla.lyfe.map.cache.CorrectServerAddressPayload.STREAM_CODEC,
                (payload, context) -> {
                    com.github.cerealklla.lyfe.map.cache.ClientServerAddressOverride.set(payload.correctAddress());
                    // Same flush-then-clear shape LyfeModClient#onLoggingOut already uses -- anything
                    // explored during the brief window before this correction arrived gets written
                    // out under the (wrong) key it was actually read/written through, then dropped
                    // from memory so the very next read naturally pulls from the now-correct one.
                    com.github.cerealklla.lyfe.map.cache.TerrainCache.flushDirty();
                    com.github.cerealklla.lyfe.map.cache.TerrainCache.clearAll();
                });

        // Rune Codex's "Runewords Discovered" sub-tab (2026-10-17) -- the fixed RunewordCatalog
        // definitions need no sync at all (identical static data both sides already); only each
        // one's real server-rolled sequence is genuinely server-specific.
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.socket.RequestRunewordRollsPayload.TYPE,
                com.github.cerealklla.lyfe.socket.RequestRunewordRollsPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        java.util.List<com.github.cerealklla.lyfe.socket.RunewordRollsPayload.Entry> entries =
                                com.github.cerealklla.lyfe.socket.RunewordCatalog.all().stream()
                                        .map(def -> new com.github.cerealklla.lyfe.socket.RunewordRollsPayload.Entry(
                                                def.name(), com.github.cerealklla.lyfe.socket.ServerRunewordStore.sequenceFor(def.name())))
                                        .toList();
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(serverPlayer, new com.github.cerealklla.lyfe.socket.RunewordRollsPayload(entries));
                    }
                });
        event.registrar("1").playToClient(com.github.cerealklla.lyfe.socket.RunewordRollsPayload.TYPE,
                com.github.cerealklla.lyfe.socket.RunewordRollsPayload.STREAM_CODEC,
                (payload, context) -> com.github.cerealklla.lyfe.menu.client.RuneCodexTab.setRolls(payload.rolls()));

        // Crafting Guide tab's ingredient-cost tooltip (2026-10-17) -- same request/response shape
        // as the Rune Codex's roll request just above.
        event.registrar("1").playToServer(com.github.cerealklla.lyfe.craft.RequestCraftingRecipesPayload.TYPE,
                com.github.cerealklla.lyfe.craft.RequestCraftingRecipesPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        java.util.List<com.github.cerealklla.lyfe.craft.GeneratedRecipe> recipes =
                                java.util.List.copyOf(com.github.cerealklla.lyfe.craft.ServerRecipeStore.all().values());
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(serverPlayer, new com.github.cerealklla.lyfe.craft.CraftingRecipesPayload(recipes));
                    }
                });
        event.registrar("1").playToClient(com.github.cerealklla.lyfe.craft.CraftingRecipesPayload.TYPE,
                com.github.cerealklla.lyfe.craft.CraftingRecipesPayload.STREAM_CODEC,
                (payload, context) -> com.github.cerealklla.lyfe.menu.client.CraftingGuideTab.setRecipes(payload.recipes()));

        // Quest-origin waypoint (2026-10-10, for Myssions' own design doc item 2) -- see
        // map.ClientQuestWaypointState's own doc.
        event.registrar("1").playToClient(QuestWaypointPayload.TYPE, QuestWaypointPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (payload.pos().isPresent()) {
                        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension =
                                net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, payload.dimensionId());
                        ClientQuestWaypointState.set(payload.pos().get(), dimension, payload.radiusBlocks());
                    } else {
                        ClientQuestWaypointState.clear();
                    }
                });

        // Recallcinite Totem (2026-10-09) -- open the bind-confirmation screen, server-to-client,
        // sent directly from a server-side interaction (same shape as OpenWritingScreenPayload's map
        // case, no request round trip needed).
        event.registrar("1").playToClient(OpenRecallciniteBindConfirmPayload.TYPE, OpenRecallciniteBindConfirmPayload.STREAM_CODEC,
                (payload, context) -> ClientRecallciniteState.requestOpenBindConfirm());
        // "Yes" clicked on that screen.
        event.registrar("1").playToServer(ConfirmRecallciniteBindPayload.TYPE, ConfirmRecallciniteBindPayload.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        RecallciniteListener.handleBindConfirmed(serverPlayer);
                    }
                });
        // Drives the channel progress bar HUD, sent every server tick while channeling.
        event.registrar("1").playToClient(RecallciniteChannelProgressPayload.TYPE, RecallciniteChannelProgressPayload.STREAM_CODEC,
                (payload, context) -> ClientRecallciniteState.onChannelProgress(payload.fraction()));
    }

}
