package com.github.cerealklla.lyfe.summoning;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.github.cerealklla.lyfe.LyfeMod;
import com.github.cerealklla.lyfe.registration.ModAttachments;
import com.mojang.serialization.Codec;

import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Closes the summon-duplication bug (Lyfe decisions.md, open since 2026-11-03: "it's still incredibly
 * easy to dupe companions/horses by traveling between dimensions").
 *
 * <p>Root cause, found 2026-11-29: every summon lookup ({@code SummoningDistanceTicker#resolveTracked})
 * only sees entities in currently loaded chunks, and Minecraft loads a chunk's entities a moment after
 * the chunk itself. So when a summoned mount/Allay/Companion still existed but wasn't loaded -- left in
 * another dimension, after a relog or restart, or just not streamed in yet -- the code treated it as gone:
 * cleared the item's binding, or (right-clicking the item) summoned a second one. The original then loaded
 * back in next to its copy.
 *
 * <p>Fix: whenever a binding moves off an entity UUID without that entity having been discarded or killed
 * right there, the UUID is recorded here (persisted, since the original can load in days later). If an
 * entity carrying a summon-owner attachment ever joins a level with a recorded UUID, it is refused and
 * the UUID dropped -- the item's current summon is the only real one. Recording a UUID whose entity really
 * is gone is harmless (it just never loads again). Summons from before this fix aren't recorded, so
 * nothing existing is removed.
 */
public final class OrphanedSummons extends SavedData {

    private static final Codec<OrphanedSummons> CODEC = UUIDUtil.CODEC.listOf()
            .xmap(list -> new OrphanedSummons(new HashSet<>(list)), s -> java.util.List.copyOf(s.ids));

    public static final SavedDataType<OrphanedSummons> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(LyfeMod.MODID, "orphaned_summons"), OrphanedSummons::new, CODEC);

    private final Set<UUID> ids;

    public OrphanedSummons() {
        this(new HashSet<>());
    }

    private OrphanedSummons(Set<UUID> ids) {
        this.ids = ids;
    }

    private static OrphanedSummons get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Records {@code previousId} (if any) as no longer the item's real summon. */
    public static void mark(MinecraftServer server, Optional<UUID> previousId) {
        if (server == null || previousId.isEmpty()) {
            return;
        }
        OrphanedSummons data = get(server);
        if (data.ids.add(previousId.get())) {
            data.setDirty();
        }
    }

    private static boolean isSummon(Entity entity) {
        return entity.getExistingData(ModAttachments.SUMMONED_MOUNT_OWNER).isPresent()
                || entity.getExistingData(ModAttachments.SUMMONED_ALLAY_OWNER).isPresent()
                || entity.getExistingData(ModAttachments.SUMMONED_COMPANION_OWNER).isPresent();
    }

    /** Refuses a stale summon copy as it loads back into the world. */
    @SubscribeEvent
    public void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !isSummon(event.getEntity())) {
            return;
        }
        MinecraftServer server = event.getEntity().level().getServer();
        if (server == null) {
            return;
        }
        OrphanedSummons data = get(server);
        if (data.ids.remove(event.getEntity().getUUID())) {
            data.setDirty();
            LyfeMod.LOGGER.info("Removed a duplicate summon ({}) as it loaded back in -- its item already has a newer summon.",
                    event.getEntity().getUUID());
            event.setCanceled(true);
        }
    }
}
