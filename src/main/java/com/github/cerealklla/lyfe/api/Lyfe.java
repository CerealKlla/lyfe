package com.github.cerealklla.lyfe.api;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import com.github.cerealklla.lyfe.LyfeMod;
import com.github.cerealklla.lyfe.fishing.CatchBagContents;
import com.github.cerealklla.lyfe.fishing.CatchBagItem;
import com.github.cerealklla.lyfe.knowledge.KnowledgeFactor;
import com.github.cerealklla.lyfe.map.QuestWaypointPayload;
import com.github.cerealklla.lyfe.merchant.MerchantListener;
import com.github.cerealklla.lyfe.registration.ModAttachments;
import com.github.cerealklla.lyfe.registration.ModAttributes;
import com.github.cerealklla.lyfe.registration.ModItems;
import com.github.cerealklla.lyfe.registration.ModMobEffects;
import com.github.cerealklla.lyfe.rest.RestConstants;
import com.github.cerealklla.lyfe.skill.SkillDefinition;
import com.github.cerealklla.lyfe.skill.SkillId;
import com.github.cerealklla.lyfe.skill.SkillRegistry;
import com.github.cerealklla.lyfe.skill.Skills;
import com.github.cerealklla.lyfe.xpbar.XpGainPayload;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.PlayerDataStorage;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The stable public entry point for a player's skill data. Other mods (and Lyfe's own skill
 * implementations) should call these rather than touch {@code PlayerSkills}/the attachment
 * directly, so internal storage changes never require dependents to rewrite their integration —
 * same pattern as Cartographyr's {@code Cartography} facade.
 */
public final class Lyfe {

    private Lyfe() {
    }

    public static long getXp(Player player, SkillId skillId) {
        return player.getData(ModAttachments.PLAYER_SKILLS).getXp(skillId);
    }

    /**
     * Adds XP for a skill and returns the new total. Amounts that would take XP below 0 are clamped.
     * Doubled while the player has Well Rested active (design doc, 2026-10-03 user request) --
     * centralized here, same reasoning as the XP bar/sync below, so every skill benefits uniformly
     * rather than each listener needing its own check.
     */
    public static long addXp(Player player, SkillId skillId, long amount) {
        if (amount > 0 && player.hasEffect(ModMobEffects.WELL_RESTED)) {
            amount *= RestConstants.WELL_RESTED_XP_MULTIPLIER;
        }
        long oldXp = getXp(player, skillId);
        long newXp = player.getData(ModAttachments.PLAYER_SKILLS).addXp(skillId, amount);
        // Mutating the attachment object in place does NOT trigger a client resync on its own --
        // NeoForge's IAttachmentHolder only syncs from setData()/removeData(), never from an
        // external caller mutating an already-fetched instance (confirmed against the decompiled
        // AttachmentHolder source, 2026-09-24). Without this, effects that depend on a synced level
        // client-side (e.g. GatheringListener's SpeedMultiplier) would silently use stale data.
        player.syncData(ModAttachments.PLAYER_SKILLS);

        // Centralized here (not per-skill-listener) so every current and future skill gets the
        // transient XP bar HUD for free -- mirrors syncData/isMaxLevel already being centralized in
        // this one method. Replaces the old per-listener chat-message announcements (2026-10-02).
        // Suppressed once already at max level, same as those announcements always were.
        if (player instanceof ServerPlayer serverPlayer && !isMaxLevel(player, skillId)) {
            PacketDistributor.sendToPlayer(serverPlayer, new XpGainPayload(skillId, oldXp, newXp));
        }
        return newXp;
    }

    /**
     * Adds XP for a skill to a player by UUID, whether or not they're currently online (added
     * 2026-09-25, see decisions.md -- e.g. crediting a sign/map's writer when someone else reads
     * it, even if the writer logged off ages ago). If the target is online, this is exactly {@link
     * #addXp(Player, SkillId, long)}. If offline, it loads their saved player data directly from
     * disk via {@code PlayerDataStorage} (bypassing {@code PlayerList}, whose own save/load methods
     * are connection-gated) into a scratch {@code FakePlayer} used purely as an {@code
     * AttachmentHolder} vessel -- NeoForge attachments round-trip through a player's normal saved
     * NBT under the {@code "neoforge:attachments"} key, the same codec path as the online case, so
     * this isn't a separate/simplified serialization. A no-op if the UUID has never played on this
     * server (no save file exists yet).
     *
     * <p><b>Deliberately re-checks online status first, rather than always going through disk</b> --
     * touching another player's save file directly while they're actually connected risks a lost
     * update (their own in-memory state overwriting this write on their next save) or, worse,
     * writing a `FakePlayer`'s empty position/inventory/etc. over their real data. Only ever touch
     * the disk path when confirmed offline.
     */
    public static void addXp(MinecraftServer server, UUID playerId, SkillId skillId, long amount) {
        ServerPlayer online = server.getPlayerList().getPlayer(playerId);
        if (online != null) {
            addXp(online, skillId, amount);
            return;
        }

        PlayerDataStorage playerIo = server.getPlayerList().getPlayerIo();
        Optional<CompoundTag> saved = playerIo.load(new NameAndId(playerId, "Unknown"));
        if (saved.isEmpty()) {
            return;
        }

        FakePlayer fake = new FakePlayer(server.overworld(), new GameProfile(playerId, "Unknown"));
        try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(fake.problemPath(), LyfeMod.LOGGER)) {
            ValueInput input = TagValueInput.create(reporter, server.registryAccess(), saved.get());
            fake.load(input);
        }
        fake.getData(ModAttachments.PLAYER_SKILLS).addXp(skillId, amount);
        playerIo.save(fake);
    }

    /** The player's current level in a skill, per that skill's own XP curve (design doc Section 3). Unregistered skills report level 0. */
    public static int getLevel(Player player, SkillId skillId) {
        long xp = getXp(player, skillId);
        return getSkillDefinition(skillId)
                .map(def -> def.xpCurve().levelForXp(xp))
                .orElse(0);
    }

    /**
     * Reads a skill level for a player by UUID, whether or not they're currently online -- added
     * 2026-10-09 for the Mayor skill (a settlement's Town Hall-tier zone-type gate needs the
     * founder's own Mayor level even if they're logged off). Read-only mirror of {@link
     * #addXp(MinecraftServer, UUID, SkillId, long)}'s own offline-disk-load path -- see that method's
     * doc for why this goes through {@code PlayerDataStorage}/a scratch {@code FakePlayer} rather
     * than any simplified/cached approach. Returns 0 if the UUID has never played on this server.
     */
    public static int getLevel(MinecraftServer server, UUID playerId, SkillId skillId) {
        ServerPlayer online = server.getPlayerList().getPlayer(playerId);
        if (online != null) {
            return getLevel(online, skillId);
        }

        PlayerDataStorage playerIo = server.getPlayerList().getPlayerIo();
        Optional<CompoundTag> saved = playerIo.load(new NameAndId(playerId, "Unknown"));
        if (saved.isEmpty()) {
            return 0;
        }

        FakePlayer fake = new FakePlayer(server.overworld(), new GameProfile(playerId, "Unknown"));
        try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(fake.problemPath(), LyfeMod.LOGGER)) {
            ValueInput input = TagValueInput.create(reporter, server.registryAccess(), saved.get());
            fake.load(input);
        }
        return getLevel(fake, skillId);
    }

    /**
     * The Mayor skill's per-plot-upgrade XP reward and per-Zone-Type unlock level -- exposed here
     * (2026-10-09) so Settlemynts can grant/gate against them without a direct dependency on this
     * mod's internal {@code mayor} package. See {@code mayor.MayorConstants}'s own doc for the
     * reasoning behind the actual numbers (both explicitly flagged as tunable placeholders).
     */
    public static int mayorXpForPlotUpgrade(int newTier) {
        return com.github.cerealklla.lyfe.mayor.MayorConstants.xpForPlotUpgrade(newTier);
    }

    /** "Mayor should also gain xp for every 10 gold taxed" -- not called by anything yet, Settlemynts has no tax system to call it from (explicit user note); ready for whenever that exists. */
    public static int mayorXpForGoldTaxed(int goldTaxed) {
        return com.github.cerealklla.lyfe.mayor.MayorConstants.xpForGoldTaxed(goldTaxed);
    }

    public static int minMayorLevelForZoneType(Identifier zoneTypeId) {
        return com.github.cerealklla.lyfe.mayor.MayorConstants.minMayorLevelForZoneType(zoneTypeId.getPath());
    }

    /**
     * The Merchant skill's per-player buy/sell price bonus, as a fraction (0.0-0.20) -- exposed here
     * (2026-10-08) so other mods can apply the exact same formula {@code merchant.MerchantListener}
     * already uses for vanilla NPC trades to their own trading systems (Settlemynts' Settlement Shop
     * buy/sell pricing), without duplicating or re-deriving it. Safe to call even on a server without
     * Yconomics loaded -- the Merchant skill's XP/level tracking itself has no dependency on Yconomics,
     * only {@code MerchantListener}'s own trade-granting/Coin-Purse-tier logic does.
     */
    public static double getMerchantPriceBonusFraction(Player player) {
        return MerchantListener.bonusFraction(getLevel(player, Skills.MERCHANT_ID));
    }

    /**
     * The exact (unrounded) icons value baked into {@code stack} by {@code
     * cook.CookingListener#bakeIcons}, or empty if it's not a crafted-food item at all -- for
     * Settlemynts' per-quality Shop listings (2026-10-10), which need the real value rather than
     * the lossy rounded nutrition or the display-text approximation.
     */
    public static java.util.Optional<Double> getCraftedFoodIcons(net.minecraft.world.item.ItemStack stack) {
        return java.util.Optional.ofNullable(stack.get(com.github.cerealklla.lyfe.registration.ModItems.CRAFTED_FOOD_ICONS.get()));
    }

    /**
     * The flat Shop-value bonus {@code stack} earns from its empty/filled sockets (explicit user
     * spec, 2026-10-17: "the presence of empty sockets... increases the value baseline... 1 -> 5
     * sockets, value should go from base + 20 -> base + 200") -- {@code 0} for an unsocketed item.
     * For Settlemynts/Yconomics pricing to add on top of whatever base price it already derives.
     */
    public static int getSocketValueBonus(net.minecraft.world.item.ItemStack stack) {
        com.github.cerealklla.lyfe.socket.SocketData data = stack.getOrDefault(
                com.github.cerealklla.lyfe.registration.ModItems.SOCKET_DATA.get(), com.github.cerealklla.lyfe.socket.SocketData.EMPTY);
        return com.github.cerealklla.lyfe.socket.SocketData.valueBonusForSocketCount(data.socketCount());
    }

    /**
     * Whether the player has already hit {@code skillId}'s max level -- every "+N XP (Level M)"
     * chat message caller should check this first and skip the message once true, since XP earned
     * past max level still gets added (see {@code PlayerSkills#addXp}, uncapped) but no longer
     * changes anything the player can see, so announcing it is just noise. Unregistered skills
     * report {@code false} (level 0 is never max).
     */
    public static boolean isMaxLevel(Player player, SkillId skillId) {
        return getSkillDefinition(skillId)
                .map(def -> getLevel(player, skillId) >= def.xpCurve().maxLevel())
                .orElse(false);
    }

    public static Optional<SkillDefinition> getSkillDefinition(SkillId skillId) {
        return SkillRegistry.get(skillId);
    }

    /** Every registered skill visible right now — excludes skills whose required mod isn't loaded (design doc Section 8). */
    public static Collection<SkillDefinition> getAvailableSkills() {
        return SkillRegistry.available(ModList.get()::isLoaded);
    }

    /**
     * Every concrete item id a generic crafting-recipe ingredient group (e.g. "Any Log") accepts --
     * added 2026-10-09 so Settlemynts' NPC plot crafting (a plot autonomously converting raw
     * materials into finished goods, no live player/menu involved) can resolve {@code
     * craft.GeneratedRecipe#genericComponents} the same way a real player's own crafting already
     * does, without needing its own copy of this group data. Forwards to {@code
     * craft.ComponentGroups#membersOf}; an unknown group name returns an empty list.
     */
    public static java.util.List<Identifier> componentGroupMembers(String groupName) {
        return com.github.cerealklla.lyfe.craft.ComponentGroups.membersOf(groupName);
    }

    /**
     * Sets the player's quest-origin waypoint (added 2026-10-10 for Myssions' design doc item 2) --
     * shows as an arrow on the minimap and a vague circle on the full Map screen (see {@code
     * map.ClientQuestWaypointState}'s own doc). {@code radiusBlocks} is the vagueness circle's own
     * size, entirely the caller's responsibility to compute (e.g. from {@link #getKnownFactorCount}).
     * Always private to the one targeted player.
     */
    public static void setQuestWaypoint(ServerPlayer player, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                         net.minecraft.core.BlockPos pos, double radiusBlocks) {
        PacketDistributor.sendToPlayer(player, new QuestWaypointPayload(Optional.of(pos), dimension.identifier(), radiusBlocks));
    }

    public static void clearQuestWaypoint(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new QuestWaypointPayload(Optional.empty(),
                Identifier.fromNamespaceAndPath("minecraft", "overworld"), 0));
    }

    /**
     * Directly grants {@code factors} toward the player's {@code knowledge.PlayerKnowledge} of
     * {@code placeId} -- added 2026-10-10 alongside the quest waypoint system, for a quest to be
     * able to simulate "someone described the place to you" (DIRECTION/DISTANCE) without the player
     * needing to have physically visited anywhere yet. {@code placeId} doesn't need to correspond to
     * a real Cartographyr entity -- {@code PlayerKnowledge} is just keyed by a stable long, nothing
     * validates it against Cartographyr's own registry.
     */
    public static void grantKnowledgeFactors(ServerPlayer player, long placeId, Set<KnowledgeFactor> factors) {
        player.getData(ModAttachments.PLAYER_KNOWLEDGE).learnLocationFactors(placeId, factors);
    }

    /** How many of the 3 {@link KnowledgeFactor}s the player has for {@code placeId} (0 if no entry at all). */
    public static int getKnownFactorCount(ServerPlayer player, long placeId) {
        return player.getData(ModAttachments.PLAYER_KNOWLEDGE).get(placeId)
                .map(entry -> entry.locationFactors().size())
                .orElse(0);
    }

    /**
     * Every settlement {@code player} has personal knowledge of (visited, or partially known via
     * {@link KnowledgeFactor}s) within {@code radiusBlocks} of {@code origin} -- added 2026-10-13 for
     * Settlemynts' Establish Highway quest, explicit user spec: "every settlement the Mayor knows
     * about (including partially known settlements)." Real logic lives in {@code
     * map.KnownSettlementsQuery} (already hard-dependent on Cartographyr, same as {@code
     * map.MapDataListener}) -- this method is just the {@code ModList}-guarded entry point, empty if
     * Cartographyr isn't loaded.
     */
    public static java.util.List<com.github.cerealklla.lyfe.map.KnownSettlementsQuery.Result> getKnownSettlementsNear(
            ServerPlayer player, net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos origin, double radiusBlocks) {
        if (!ModList.get().isLoaded("cartographyr")) {
            return java.util.List.of();
        }
        return com.github.cerealklla.lyfe.map.KnownSettlementsQuery.find(player, level, origin, radiusBlocks);
    }

    /**
     * The actual {@link KnowledgeFactor} set the player has for {@code placeId} (empty set if no
     * entry at all) -- added 2026-10-11 for Myssions' road-connection quest, which needs to copy a
     * specific OTHER player's (the posting Mayor's) real knowledge of the destination settlement
     * onto whoever accepts the quest, not just a count. Only works while that other player is
     * online (a real, accepted simplification -- no offline-attachment-read path exists yet); the
     * caller falls back to a flat grant when they aren't.
     */
    public static Set<KnowledgeFactor> getKnownFactors(ServerPlayer player, long placeId) {
        return player.getData(ModAttachments.PLAYER_KNOWLEDGE).get(placeId)
                .map(entry -> (Set<KnowledgeFactor>) java.util.EnumSet.copyOf(entry.locationFactors()))
                .orElse(java.util.EnumSet.noneOf(KnowledgeFactor.class));
    }

    /**
     * Grants {@code factors} toward {@code placeId} (same union-merge {@link #grantKnowledgeFactors}
     * already does) plus records *where this hint came from* -- added 2026-10-12, the real missing
     * half a caller needs for {@link #resolveLocationText} to be able to say "to the northeast, 2
     * days' journey from Bramton" instead of a bare, unanchored "somewhere." {@code referencePos}
     * is wherever the hint was given from (e.g. the issuing NPC's plot), not the target itself.
     * {@code grantsName} separately marks the place's real name as known, independent of direction/
     * distance (an NPC might say "there's trouble near Bramton" -- naming the place with no bearing
     * at all, or vice versa).
     */
    public static void grantPartialLocationKnowledge(ServerPlayer player, long placeId,
                                                       net.minecraft.core.BlockPos referencePos, String referenceDimensionId, String referenceDisplayName,
                                                       boolean grantsName, boolean grantsDirection, boolean grantsDistance) {
        var pk = player.getData(ModAttachments.PLAYER_KNOWLEDGE);
        java.util.Set<KnowledgeFactor> factors = java.util.EnumSet.noneOf(KnowledgeFactor.class);
        if (grantsDirection) {
            factors.add(KnowledgeFactor.DIRECTION);
        }
        if (grantsDistance) {
            factors.add(KnowledgeFactor.DISTANCE);
        }
        pk.learnLocationFactorsWithReference(placeId, factors, referencePos, referenceDimensionId, referenceDisplayName);
        if (grantsName) {
            pk.markNamed(placeId);
        }
    }

    /**
     * The single, canonical "what should this player see for {@code placeId} right now" text --
     * added 2026-10-12 to replace equivalent logic that used to live duplicated in Myssions (its own
     * {@code QuestWaypointTicker} re-implementing the same "is this upgraded yet" decision {@code
     * api.Lyfe} already had the real inputs for). {@code realName}/{@code targetPos} are the
     * caller's own already-known facts about the place itself (not persisted here -- only *how much
     * of them to reveal* is this mod's call). See {@code knowledge.PlayerKnowledge#resolveDisplayText}
     * for the actual phrasing algorithm.
     */
    public static String resolveLocationText(ServerPlayer player, long placeId, String realName, net.minecraft.core.BlockPos targetPos) {
        return player.getData(ModAttachments.PLAYER_KNOWLEDGE).resolveDisplayText(placeId, realName, targetPos);
    }

    /**
     * Every player credited toward killing {@code deadMob} right now, via the General "assist
     * marker" system (explicit user spec, 2026-10-16 -- see {@code combat.AssistTracker}'s own doc):
     * every player who dealt real damage to this mob within the last 15 seconds, not just whoever
     * landed the killing blow. Exposed here so Myssions' quest-kill tracking can give every assisting
     * player equal credit toward a kill-type quest milestone instead of only the one player the
     * {@code LivingDeathEvent}'s own damage source names. Despite the name, the returned set may
     * also include non-player attacker ids since 2026-10-23 (see {@code combat.AssistTracker}'s own
     * doc) -- harmless for this method's existing callers, which already resolve ids through the
     * online player list and skip anything that doesn't resolve.
     */
    public static Set<UUID> getAssistCredit(net.minecraft.world.entity.LivingEntity deadMob) {
        return com.github.cerealklla.lyfe.combat.AssistTracker.creditedPlayers(deadMob);
    }

    /**
     * Every attacker id (player, NPC, or summoned companion) currently credited toward killing
     * {@code deadMob}, unlike {@link #getAssistCredit} which existing player-only callers rely on
     * returning a mixed set unfiltered by caller convention. Added 2026-10-23 for Settlemynts' Guard
     * kill-payment feature, which needs to find a non-player (Guard) attacker specifically -- see
     * {@code bridge.LyfeAssistBridge} on that side.
     */
    public static Set<UUID> getAssistedAttackerIds(net.minecraft.world.entity.LivingEntity deadMob) {
        return com.github.cerealklla.lyfe.combat.AssistTracker.creditedPlayers(deadMob);
    }

    /**
     * Sum of {@code ModAttributes#MAGIC_FIND} across every currently-credited attacker on {@code
     * deadMob} (2026-10-23, explicit user spec: "if multiple people with % magic find kill
     * something, the loot pool should be enhanced by both player's stats... extend further to
     * include NPCs and Minions/Mercs"). A plain 0-100+ percentage, same convention {@link
     * ModAttributes#MAGIC_FIND}'s own doc describes -- the caller decides how to apply it.
     */
    public static double getAssistedMagicFindBonus(net.minecraft.world.entity.LivingEntity deadMob) {
        return com.github.cerealklla.lyfe.combat.AssistTracker.sumAttribute(deadMob, ModAttributes.MAGIC_FIND);
    }

    /** Same as {@link #getAssistedMagicFindBonus} but for {@code ModAttributes#GOLD_FIND}. */
    public static double getAssistedGoldFindBonus(net.minecraft.world.entity.LivingEntity deadMob) {
        return com.github.cerealklla.lyfe.combat.AssistTracker.sumAttribute(deadMob, ModAttributes.GOLD_FIND);
    }

    /** {@code entity}'s live current Mana (design doc, 2026-10-20) -- any {@code LivingEntity}, not just a player. */
    public static double getCurrentMana(net.minecraft.world.entity.LivingEntity entity) {
        return entity.getData(ModAttachments.ENTITY_MANA).getCurrentMana();
    }

    /** {@code entity}'s live max Mana -- the real {@link ModAttributes#MAX_MANA} Attribute value, grown by Magician level/Nature Staff tier/Crafting Quality/Runes. 0 if this entity type was never given the Attribute at all. */
    public static double getMaxMana(net.minecraft.world.entity.LivingEntity entity) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance instance = entity.getAttribute(ModAttributes.MAX_MANA);
        return instance == null ? 0.0 : instance.getValue();
    }

    /**
     * Spends {@code amount} Mana from {@code entity} if (and only if) that much is currently
     * available, returning whether the spend succeeded -- the gate a spell-casting item should check
     * before actually casting. Handles the mandatory {@code syncData} call itself (see {@link
     * #addXp}'s own comment for why mutating the attachment object in place never auto-syncs).
     */
    public static boolean spendMana(net.minecraft.world.entity.LivingEntity entity, double amount) {
        boolean spent = entity.getData(ModAttachments.ENTITY_MANA).spend(amount);
        if (spent) {
            entity.syncData(ModAttachments.ENTITY_MANA);
        }
        return spent;
    }

    /**
     * Is {@code stack} a Nature Staff, any tier (design doc Section 24) -- a read-only predicate so
     * Settlemynts' Guard AI (an NPC spell caster, "very important" per explicit user spec) can decide
     * whether to swap in spell-casting behavior without referencing Lyfe's concrete {@code
     * magician.NatureStaffItem} class directly, same facade discipline as every other cross-mod call
     * site in this suite.
     */
    public static boolean isNatureStaff(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof com.github.cerealklla.lyfe.magician.NatureStaffItem;
    }

    /** Whether {@code stack} is an Allay in a Bottle or Summoning Stone -- {@code bridge.LyfeSummoningBridge}'s own entry point, see {@code summoning.GuardCompanionSupport}'s own doc. */
    public static boolean isCompanionItem(net.minecraft.world.item.ItemStack stack) {
        return com.github.cerealklla.lyfe.summoning.GuardCompanionSupport.isCompanionItem(stack);
    }

    /** Guard-held companion upkeep (summon once, re-summon once off cooldown after death) -- see {@code summoning.GuardCompanionSupport#tick}'s own doc for the full behavior. */
    public static void tickGuardCompanion(net.minecraft.server.level.ServerLevel level, net.minecraft.world.item.ItemStack stack,
            java.util.UUID ownerId, double x, double y, double z, float yRot) {
        com.github.cerealklla.lyfe.summoning.GuardCompanionSupport.tick(level, stack, ownerId, x, y, z, yRot);
    }

    /**
     * {@code companion}'s owning player, if {@link com.github.cerealklla.lyfe.companion.SummonedCompanionOwner}
     * is actually set on it -- lets Settlemynts' own {@code tavern.CompanionFollowPlayerGoal} resolve
     * who a summoned Tavern Companion should follow without needing to know this attachment type
     * exists at all, same facade discipline as every other cross-mod call site in this suite.
     * {@code hasData} is checked first since the attachment's own default value is a zero-UUID
     * sentinel, not a real "no owner" state a caller could mistake for a genuine player.
     */
    public static java.util.Optional<java.util.UUID> resolveCompanionOwner(net.minecraft.world.entity.LivingEntity companion) {
        if (!companion.hasData(com.github.cerealklla.lyfe.registration.ModAttachments.SUMMONED_COMPANION_OWNER)) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(companion.getData(com.github.cerealklla.lyfe.registration.ModAttachments.SUMMONED_COMPANION_OWNER).playerId());
    }

    /**
     * Whether {@code stack} is specifically a Summoning Stone (a bound *mount*), not the broader
     * {@link #isCompanionItem} set which also includes the Allay Bottle -- for Caryvan's Phase 2
     * mount-slot mechanic (2026-10-25), which only ever wants a rideable/pullable mount, never a
     * gathering Allay.
     */
    public static boolean isMountSummoningStone(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof com.github.cerealklla.lyfe.summoning.SummoningStoneItem;
    }

    /**
     * Whether {@code stack} is specifically an Allay in a Bottle, not the broader {@link
     * #isCompanionItem} set which also includes a Summoning Stone -- the mirror-image predicate of
     * {@link #isMountSummoningStone}, added 2026-10-26 for Caryvan's own real Companion inventory
     * slots (design-document.md §8 point 6), which only ever want a non-mount companion, never a
     * rideable/pullable mount.
     */
    public static boolean isAllayBottleItem(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof com.github.cerealklla.lyfe.summoning.AllayBottleItem;
    }

    /**
     * The UUID of {@code stack}'s currently-summoned Allay, if any is out right now -- the mirror-
     * image accessor of {@link #getSummonedMountId}, same "caller still needs to resolve this
     * against a real {@code ServerLevel}" caveat.
     */
    public static java.util.Optional<java.util.UUID> getSummonedAllayId(net.minecraft.world.item.ItemStack stack) {
        com.github.cerealklla.lyfe.summoning.AllayBottleData data = stack.get(com.github.cerealklla.lyfe.registration.ModItems.ALLAY_BOTTLE_DATA.get());
        return data == null ? java.util.Optional.empty() : data.summonedAllayId();
    }

    /**
     * The UUID of {@code stack}'s currently-summoned mount, if any is out right now -- the caller
     * still needs to resolve this against a real {@code ServerLevel} (e.g. {@code
     * ServerLevel#getEntity}) to get a live reference, since a dead/despawned mount's id can briefly
     * linger here until the next {@link #tickGuardCompanion} call notices and clears it.
     */
    public static java.util.Optional<java.util.UUID> getSummonedMountId(net.minecraft.world.item.ItemStack stack) {
        com.github.cerealklla.lyfe.summoning.SummoningStoneData data = stack.get(com.github.cerealklla.lyfe.registration.ModItems.SUMMONING_STONE_DATA.get());
        return data == null ? java.util.Optional.empty() : data.summonedMountId();
    }

    /**
     * Properly despawns {@code stack}'s currently-summoned mount, if any -- recaptures its live state
     * back into the stack and clears {@code summonedMountId}, exactly like {@code
     * summoning.SummoningDistanceTicker}'s own "walked too far away" despawn already does, and
     * deliberately untouched cooldown-wise. Added 2026-10-26 for Caryvan's Mount slots: real user
     * report, "removing a summon stone from the wagon is killing it and putting it on cooldown" --
     * {@code entity.discard()}'d directly by the wagon's own stale-claim cleanup the instant the item
     * left its slot, leaving the item (now elsewhere, out of the wagon's reach) with a dangling
     * {@code summonedMountId} pointing at nothing -- the next time anything (a Guard/wagon re-tick, a
     * future re-placement) noticed, {@code summoning.GuardCompanionSupport#tick}'s own "entity gone ->
     * must have died" logic has no other branch, so it always imposes the 5-minute cooldown
     * regardless of why the entity is actually gone. The real fix is for the *removal itself* to
     * leave the stack in an already-clean "nothing summoned" state before it ever leaves Caryvan's
     * hands, the same way a voluntary dispel already does -- see {@code menu.MountSlot#onTake}.
     */
    /**
     * Real bug fix, 2026-10-30 -- live report: "it's not letting me summon my allay," traced to the
     * bottle's {@code saved_state} ending up a genuinely empty NBT tag after "moving it into and out
     * of a wagon companion slot a few times." This method (and {@link #despawnCompanionCleanly})
     * used a plain dimension-scoped {@code level.getEntity(id)} lookup with no {@code isAlive()}
     * check -- the exact bug class already found and fixed everywhere else in the summoning system
     * tonight (see {@code summoning.SummonDimensionChangeListener}'s own doc for the fullest
     * write-up), just never caught here too. Now searches every loaded dimension via {@code
     * summoning.SummoningDistanceTicker#resolveTracked} and requires {@code isAlive()} before ever
     * trusting a capture. Also never lets an empty/invalid capture overwrite a real saved state --
     * {@code EntityType#loadEntityRecursive} needs a real {@code "id"} key to resolve anything from,
     * so a capture missing one is treated as a failed capture and the existing saved state is kept
     * instead, closing off this whole symptom regardless of the exact mechanism that produced it.
     */
    public static void despawnMountCleanly(net.minecraft.server.level.ServerLevel level, net.minecraft.world.item.ItemStack stack) {
        com.github.cerealklla.lyfe.summoning.SummoningStoneData data = stack.get(com.github.cerealklla.lyfe.registration.ModItems.SUMMONING_STONE_DATA.get());
        if (data == null || data.summonedMountId().isEmpty()) {
            return;
        }
        net.minecraft.world.entity.Entity mount = com.github.cerealklla.lyfe.summoning.SummoningDistanceTicker.resolveTracked(
                level.getServer(), data.summonedMountId().get());
        com.github.cerealklla.lyfe.summoning.SummoningStoneData updated = data.withSummonedMountId(java.util.Optional.empty());
        if (mount == null) {
            com.github.cerealklla.lyfe.summoning.OrphanedSummons.mark(level.getServer(), data.summonedMountId());
        }
        if (mount != null && mount.isAlive()) {
            net.minecraft.nbt.CompoundTag captured = com.github.cerealklla.lyfe.summoning.SummoningStoneData.capture(mount, level);
            if (captured.contains("id")) {
                updated = updated.withSavedState(captured);
            }
            mount.ejectPassengers();
            mount.discard();
        }
        stack.set(com.github.cerealklla.lyfe.registration.ModItems.SUMMONING_STONE_DATA.get(), updated);
    }

    /** Mirror-image of {@link #despawnMountCleanly}, for a Companion slot's bound Allay instead of a Summoning Stone's bound mount. */
    public static void despawnCompanionCleanly(net.minecraft.server.level.ServerLevel level, net.minecraft.world.item.ItemStack stack) {
        com.github.cerealklla.lyfe.summoning.AllayBottleData data = stack.get(com.github.cerealklla.lyfe.registration.ModItems.ALLAY_BOTTLE_DATA.get());
        if (data == null || data.summonedAllayId().isEmpty()) {
            return;
        }
        net.minecraft.world.entity.Entity allay = com.github.cerealklla.lyfe.summoning.SummoningDistanceTicker.resolveTracked(
                level.getServer(), data.summonedAllayId().get());
        com.github.cerealklla.lyfe.summoning.AllayBottleData updated = data.withSummonedAllayId(java.util.Optional.empty());
        if (allay == null) {
            com.github.cerealklla.lyfe.summoning.OrphanedSummons.mark(level.getServer(), data.summonedAllayId());
        }
        if (allay != null && allay.isAlive()) {
            net.minecraft.nbt.CompoundTag captured = com.github.cerealklla.lyfe.summoning.AllayCapture.capture(allay, level);
            if (captured.contains("id")) {
                updated = updated.withSavedState(captured);
            }
            allay.ejectPassengers();
            allay.discard();
        }
        stack.set(com.github.cerealklla.lyfe.registration.ModItems.ALLAY_BOTTLE_DATA.get(), updated);
    }

    /**
     * Whether {@code stack}'s bound mount/companion is genuinely dead right now -- i.e. its own
     * stored {@link com.github.cerealklla.lyfe.summoning.SummoningStoneData}/{@link
     * com.github.cerealklla.lyfe.summoning.AllayBottleData#onCooldown} says so. Added 2026-10-26 for
     * Caryvan's Wagon/Carriage "cargo locked until every companion/stone is actually dead" access
     * gate -- the real, already-existing signal for "dead" in this mod (set naturally by {@code
     * GuardCompanionSupport#tick}'s own "entity gone -> must have died" branch whenever a bound mount/
     * Allay is killed out in the world, completely independent of any menu interaction, so there's no
     * circularity in gating a menu open on this). Dispatches on whichever data component {@code
     * stack} actually carries (mount stone vs. Allay Bottle); returns {@code false} for an empty
     * stack or one with no stored data at all (nothing bound -- never "dead," just never summoned).
     */
    public static boolean isOnCooldown(net.minecraft.world.item.ItemStack stack, long nowEpochMillis) {
        if (isMountSummoningStone(stack)) {
            com.github.cerealklla.lyfe.summoning.SummoningStoneData data = stack.get(com.github.cerealklla.lyfe.registration.ModItems.SUMMONING_STONE_DATA.get());
            return data != null && data.onCooldown(nowEpochMillis);
        }
        if (isAllayBottleItem(stack)) {
            com.github.cerealklla.lyfe.summoning.AllayBottleData data = stack.get(com.github.cerealklla.lyfe.registration.ModItems.ALLAY_BOTTLE_DATA.get());
            return data != null && data.onCooldown(nowEpochMillis);
        }
        if (isCompanionToken(stack)) {
            com.github.cerealklla.lyfe.companion.CompanionTokenData data = stack.get(com.github.cerealklla.lyfe.registration.ModItems.COMPANION_TOKEN_DATA.get());
            return data != null && data.onCooldown(nowEpochMillis);
        }
        return false;
    }

    /**
     * Whether {@code stack} is specifically a Tavern Companion Token, not the broader {@link
     * #isCompanionItem} set (which is Guard-companion-specific and doesn't include this item at all
     * -- see {@code summoning.GuardCompanionSupport}'s own doc). Mirrors {@link #isAllayBottleItem}'s
     * own parity shape for whichever other mod (e.g. Settlemynts' {@code
     * plotsign.UnsellableItems}-style checks) needs to recognize this item type specifically.
     */
    public static boolean isCompanionToken(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof com.github.cerealklla.lyfe.companion.CompanionTokenItem;
    }

    /**
     * Mints a brand-new Tavern Companion Token (Settlemynts' design-document.md Section 17) bound to
     * {@code hiredNpc}'s current equipment/stats, read directly (not a captured-NBT round-trip --
     * see {@code companion.CompanionTokenData}'s own doc for why) -- and hands the new token
     * directly to {@code player} (dropped at their feet if their inventory is full, same convention
     * as every other "craft/catch something, give it to the player" call site in this mod). The
     * token starts with nothing summoned and no cooldown, same as a freshly-bound Allay in a Bottle.
     * Doesn't discard {@code hiredNpc} itself -- the caller ({@code bridge.LyfeTavernBridge},
     * Settlemynts' side, the only caller) is responsible for that, same as every other "pick this
     * entity up into an item" flow in that mod.
     */
    public static void mintCompanionToken(net.minecraft.server.level.ServerPlayer player,
            net.minecraft.world.entity.LivingEntity hiredNpc, String displayName) {
        net.minecraft.resources.Identifier entityTypeId = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(hiredNpc.getType());
        java.util.List<com.github.cerealklla.lyfe.companion.CompanionTokenData.EquipmentEntry> equipment = new java.util.ArrayList<>();
        for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
            net.minecraft.world.item.ItemStack equipped = hiredNpc.getItemBySlot(slot);
            if (!equipped.isEmpty()) {
                equipment.add(new com.github.cerealklla.lyfe.companion.CompanionTokenData.EquipmentEntry(slot, equipped.copy()));
            }
        }
        double maxHealth = hiredNpc.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        double attackDamage = hiredNpc.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) != null
                ? hiredNpc.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) : 0.0;

        net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(
                com.github.cerealklla.lyfe.registration.ModItems.COMPANION_TOKEN.get());
        stack.set(com.github.cerealklla.lyfe.registration.ModItems.COMPANION_TOKEN_DATA.get(),
                new com.github.cerealklla.lyfe.companion.CompanionTokenData(
                        entityTypeId, equipment, maxHealth, attackDamage, 0L, java.util.Optional.empty(), displayName,
                        net.minecraft.world.item.ItemStack.EMPTY,
                        com.github.cerealklla.lyfe.magician.aspect.CompanionSpellState.capture(hiredNpc)));
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    /**
     * Attempts to cast Spark of Life from {@code caster} (any {@code LivingEntity} -- a player or,
     * per the explicit "very important" NPC-casting requirement, an AI-controlled mob). Returns
     * whether it actually fired (false on insufficient mana or still on cooldown) -- the caller
     * (an NPC AI goal) falls back to melee either way, so it doesn't need the finer-grained reason a
     * player's own chat feedback does.
     */
    public static boolean attemptCastSparkOfLife(net.minecraft.world.entity.LivingEntity caster) {
        return com.github.cerealklla.lyfe.magician.SparkOfLifeCasting.attemptCast(caster)
                == com.github.cerealklla.lyfe.magician.SparkOfLifeCasting.CastResult.SUCCESS;
    }

    /**
     * Whether {@code offhandStack} is a Focus (design doc Section 25) that rolled a granted spell
     * -- lets Settlemynts' Guard AI (see {@code bridge.LyfeMagicianBridge}) decide whether to swap
     * in spell-casting behavior off an off-hand item, the same way {@link #isNatureStaff} already
     * does for a mainhand one.
     */
    public static boolean hasOffhandSpell(net.minecraft.world.item.ItemStack offhandStack) {
        com.github.cerealklla.lyfe.magician.FocusData data = com.github.cerealklla.lyfe.magician.FocusItem.dataOf(offhandStack);
        return data != null && data.grantedSpellId().isPresent();
    }

    /**
     * Whether {@code caster} casting Spark of Life could affect {@code target} at all right now --
     * i.e. at least one of its effects' ally/enemy relationship matches AND isn't tag-blocked for
     * that target (e.g. a Caryvan Wagon blocks both of Spark of Life's effects). Cached per caster/
     * target pair (see {@code magician.SpellTargetCache}) so an AI goal re-checking the same nearby
     * target every tick doesn't redo the work -- mainly so AI stops repeatedly attempting a spell
     * against a target it can never affect.
     */
    public static boolean canSpellAffectEntity(net.minecraft.world.entity.LivingEntity caster, net.minecraft.world.entity.LivingEntity target) {
        return com.github.cerealklla.lyfe.magician.SpellTargetCache.canSpellAffectEntity(
                caster, com.github.cerealklla.lyfe.magician.Spells.SPARK_OF_LIFE, target);
    }

    /** Whether {@code caster} could cast Spark of Life right now without actually casting it -- lets an NPC AI goal decide "heal/ranged vs. melee fallback" without a wasted cast attempt. */
    public static boolean canCastSparkOfLife(net.minecraft.world.entity.LivingEntity caster) {
        if (!(caster.level() instanceof net.minecraft.world.level.Level level)) {
            return false;
        }
        long now = level.getGameTime();
        var cooldowns = caster.getData(ModAttachments.SPELL_COOLDOWNS);
        if (cooldowns.isOnCooldown(com.github.cerealklla.lyfe.magician.SpellIds.SPARK_OF_LIFE, now) || cooldowns.isGloballyOnCooldown(now)) {
            return false;
        }
        int proficiencyLevel = com.github.cerealklla.lyfe.magician.SparkOfLifeCasting.proficiencyLevel(caster);
        int manaCost = com.github.cerealklla.lyfe.magician.SpellProficiencyCurve.manaCost(proficiencyLevel);
        return getCurrentMana(caster) >= manaCost;
    }

    /**
     * Spell-generic NPC casting (added 2026-11-29 with Chain Lightning, design doc Section 29):
     * whether any spell {@code caster}'s held items grant (mainhand Nature Staff, offhand Focus)
     * could affect {@code target} at all -- ignoring cooldown/mana. An ally can only match a spell
     * that heals, an enemy only one that damages, so this doubles as "can I heal this ally" and
     * "can I attack this enemy" for {@code GuardSpellCastGoal}'s target filters.
     */
    public static boolean canAnySpellAffect(net.minecraft.world.entity.LivingEntity caster, net.minecraft.world.entity.LivingEntity target) {
        return com.github.cerealklla.lyfe.magician.SpellCasting.pickSpellFor(caster, target, false).isPresent();
    }

    /** As {@link #canAnySpellAffect}, but only counting spells that are off cooldown with enough mana right now. */
    public static boolean canCastAnySpellOn(net.minecraft.world.entity.LivingEntity caster, net.minecraft.world.entity.LivingEntity target) {
        return com.github.cerealklla.lyfe.magician.SpellCasting.pickSpellFor(caster, target, true).isPresent();
    }

    /**
     * Casts the best ready spell at {@code target} (see {@code magician.SpellCasting}'s class doc for
     * the pick order) -- returns whether something actually fired. Spark of Life still fires along the
     * caster's current look direction, so the caller aims first exactly as it always has.
     */
    public static boolean attemptCastAnySpellOn(net.minecraft.world.entity.LivingEntity caster, net.minecraft.world.entity.LivingEntity target) {
        var spell = com.github.cerealklla.lyfe.magician.SpellCasting.pickSpellFor(caster, target, true);
        return spell.isPresent() && com.github.cerealklla.lyfe.magician.SpellCasting.attemptCast(caster, spell.get(), target)
                == com.github.cerealklla.lyfe.magician.SparkOfLifeCasting.CastResult.SUCCESS;
    }

    /**
     * How far above {@code target}'s middle an NPC should aim its next spell at {@code horizontalDist}
     * blocks (review fix 2026-11-29: Guards and Allays used one lift tuned for Spark of Life's slow bolt,
     * so a 3.0-speed Fireball sailed far overhead). Spark of Life keeps that original lift; Fireball
     * compensates for its own small drop; Chain Lightning strikes its target instantly, so no lift.
     */
    public static double spellAimLift(net.minecraft.world.entity.LivingEntity caster, net.minecraft.world.entity.LivingEntity target,
                                      double horizontalDist) {
        var spell = com.github.cerealklla.lyfe.magician.SpellCasting.pickSpellFor(caster, target, true).orElse(null);
        if (com.github.cerealklla.lyfe.magician.SpellIds.CHAIN_LIGHTNING.equals(spell)) {
            return 0.0;
        }
        if (com.github.cerealklla.lyfe.magician.SpellIds.FIREBALL.equals(spell)) {
            // Thrown-projectile drop: 0.5 * gravity(0.03) * (distance / speed)^2.
            double ticks = horizontalDist / 3.0;
            return 0.5 * 0.03 * ticks * ticks;
        }
        return horizontalDist * 0.2;
    }

    /**
     * Sets an NPC's spell profile for Spell Aspects (design doc Sections 30.3/30.4) -- Guards: a fixed
     * mastery from their stand's Spell Mastery Training, and every spell at {@code aspectLevel} (capped
     * at each spell's own maximum) with a random, locked mix drawn from {@code seed}. Pass
     * {@code fixedMastery} &lt; 0 to keep the NPC's current fixed mastery (used when only the Aspect
     * level changes, e.g. a Guardhouse plot's Tier was raised -- "the new mix position will be
     * randomized again").
     */
    public static void setNpcSpellProfile(net.minecraft.world.entity.LivingEntity npc, int fixedMastery, int aspectLevel, long seed) {
        var aspects = npc.getData(ModAttachments.SPELL_ASPECTS);
        if (fixedMastery >= 0) {
            aspects.setFixedMastery(fixedMastery);
        }
        java.util.Random random = new java.util.Random(seed);
        for (net.minecraft.resources.Identifier spellId : com.github.cerealklla.lyfe.magician.SpellIds.ALL) {
            int level = Math.max(0, Math.min(aspectLevel,
                    com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions.maxAspectLevel(spellId)));
            aspects.set(spellId, level, com.github.cerealklla.lyfe.magician.aspect.RandomMix.weights(level + 1, random));
        }
    }

    /**
     * Rolls a Companion's starting Spell Aspects (design doc Section 30.3) -- Settlemynts calls this when
     * a Tavern NPC appears for hire, with its Tavern's Tier. Every Companion also starts tracking its own
     * spell mastery from 0 ("Companions DO gain spell mastery points just like the player"), so this is
     * worth calling at any Tier. A rolled spell's mix starts fully on its first stat; the hiring player
     * can re-mix it later. Does nothing if the NPC was already rolled.
     */
    public static void rollCompanionSpellAspects(net.minecraft.world.entity.LivingEntity npc, int tavernTier, long seed) {
        com.github.cerealklla.lyfe.magician.aspect.CompanionAspects.rollIfNew(npc, tavernTier, seed);
    }

    /**
     * Binds {@code player}'s Recallcinite Totem to {@code pos} directly -- for Arryval's new-player
     * starting-settlement feature, which already knows {@code pos} is a real, valid plot and doesn't
     * need the player to be physically standing there first. Wraps the same real logic {@code
     * recallcinite.RecallciniteListener#handleBindConfirmed} uses (tier freeze, once-per-settlement
     * XP, the mandatory attachment sync) minus its "are you standing in a plot right now" check,
     * which doesn't apply to this caller.
     */
    public static void bindRecallciniteTotem(net.minecraft.server.level.ServerPlayer player, net.minecraft.core.GlobalPos pos) {
        net.minecraft.server.MinecraftServer server = ((net.minecraft.server.level.ServerLevel) player.level()).getServer();
        if (!(server.getLevel(pos.dimension()) instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        com.github.cerealklla.lyfe.recallcinite.RecallciniteListener.bindAt(player, level, pos.pos());
    }

    /**
     * Where {@code player}'s Recallcinite Totem is currently bound, if anywhere -- for Arryval's
     * one-off remediation of {@code starttown.StartingSettlementCoreState} records that were left
     * permanently empty by a bind that predates that attachment's existence (see that class's own
     * doc). Not otherwise exposed before now since nothing else needed to read the bound location
     * back out, only ever recall to it.
     */
    public static java.util.Optional<net.minecraft.core.GlobalPos> getRecallciniteBoundLocation(net.minecraft.server.level.ServerPlayer player) {
        return player.getData(com.github.cerealklla.lyfe.registration.ModAttachments.RECALLCINITE_DATA).boundLocation();
    }

    /**
     * Total count of {@code item} currently stored inside any Catch Bag in {@code player}'s
     * inventory -- real live bug found 2026-11-16 (Myssions' "Fresh Catch" gather quest): every
     * caught fish carries its own per-catch weight/custom-name component, so it never stacks with
     * another catch of the same type, and a player actively fishing almost always keeps them in a
     * Catch Bag rather than letting 10 individually-unstackable fish eat up flat inventory slots --
     * a quest (or anything else) that only scans {@code player.getInventory()} directly never sees
     * them at all. See {@code fishing.CatchBagContents#countMatching} for why this is keyed on base
     * item type, ignoring those per-catch components.
     */
    public static int countFishInCatchBags(ServerPlayer player, Item item) {
        int total = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof CatchBagItem) {
                total += stack.getOrDefault(ModItems.CATCH_BAG_CONTENTS, CatchBagContents.EMPTY).countMatching(item);
            }
        }
        return total;
    }

    /** Removes up to {@code amount} of {@code item} from any Catch Bag in {@code player}'s inventory -- see {@link #countFishInCatchBags}'s own doc. Returns how many were actually removed (never more than {@code amount}, possibly fewer if that many weren't actually there). */
    public static int removeFishFromCatchBags(ServerPlayer player, Item item, int amount) {
        int removedTotal = 0;
        for (int i = 0; i < player.getInventory().getContainerSize() && removedTotal < amount; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.getItem() instanceof CatchBagItem) {
                CatchBagContents contents = stack.getOrDefault(ModItems.CATCH_BAG_CONTENTS, CatchBagContents.EMPTY);
                CatchBagContents.RemoveMatchingResult result = contents.removeMatching(item, amount - removedTotal);
                if (result.removed() > 0) {
                    stack.set(ModItems.CATCH_BAG_CONTENTS, result.contents());
                    removedTotal += result.removed();
                }
            }
        }
        return removedTotal;
    }
}
