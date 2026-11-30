package com.github.cerealklla.lyfe.minimap;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import com.github.cerealklla.lyfe.api.Lyfe;
import com.github.cerealklla.lyfe.expeditionist.ExpeditionistConstants;
import com.github.cerealklla.lyfe.map.ClientQuestWaypointState;
import com.github.cerealklla.lyfe.map.ClientWaypointState;
import com.github.cerealklla.lyfe.skill.Skills;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * Persistent top-right minimap -- real terrain via asynchronous client-side sampling (see {@link
 * ClientTerrainSampler}), Fixed (north-up) or Auto-Rotate orientation -- **Auto-Rotate is the
 * default as of 2026-09-30**, per explicit request (toggleable either way via the {@code
 * key.lyfe.minimap_toggle_rotation} keybind, see {@link ClientMinimapState#autoRotate()}), a fixed
 * player marker at dead center, and thin outlines
 * for nearby known Settlemynts plots/settlements ({@link MinimapEntitiesPayload}, via {@link
 * ClientMinimapState}). {@code location.LocationOverlay} anchors directly beneath this one -- see
 * {@link #RESERVED_HEIGHT}.
 */
public final class MinimapOverlay implements GuiLayer {

    public static final int SIZE = 100;
    private static final int MARGIN = 6;
    private static final int BORDER_COLOR = 0xFFFFFFFF;
    private static final int BORDER_THICKNESS = 2;
    private static final int BACKGROUND_COLOR = 0xE0101010;
    private static final int PLAYER_MARKER_COLOR = 0xFFFF5555;

    /** Total vertical space this overlay occupies, including its own margin -- {@code location.LocationOverlay} anchors below this. */
    public static final int RESERVED_HEIGHT = SIZE + MARGIN * 2;

    // Lowered from 8/20 to 4/10 to 4/2 to 4/1, user request 2026-09-29 ("increase the refresh rate
    // of the minimap" -> "2 ticks" -> "let's try 1"). Safe to push this low because sampling is
    // entirely async and self-throttling -- maybeResample bails out immediately whenever
    // ClientMinimapState.isSampling() is already true (checked before the interval counter even
    // increments), so this interval can never cause more than one sample in flight regardless of its
    // value -- at 1 it just means a fresh sample starts the instant the previous one finishes, as
    // fast as Util.backgroundExecutor() (a shared background thread pool, not the render/client
    // thread) can go, trading a bit of continuous background CPU for max responsiveness.
    private static final int MOVE_RESAMPLE_THRESHOLD_BLOCKS = 4;
    private static final int RESAMPLE_INTERVAL_TICKS = 1;

    // Not-yet-finalized stakes -- see ClientGhostMarkerOutlines' own doc for why these need a
    // separate, purely client-side path instead of MinimapEntitiesPayload (they're never registered
    // with Cartographyr until Finalize succeeds).
    private static final Identifier GHOST_PLOT_STAKE_ID = Identifier.fromNamespaceAndPath("settlemynts", "ghost_plot_stake");
    private static final Identifier GHOST_PERIMETER_STAKE_ID = Identifier.fromNamespaceAndPath("settlemynts", "ghost_perimeter_stake");
    private static final int IN_PROGRESS_STAKE_COLOR = 0xFFFFDD44;
    private static final int MARKER_DOT_RADIUS = 2;

    // Building Locator preview markers (Blueprynts' construction.GhostBuildingPreviewEntity) --
    // color read directly off each marker's own floating block, not a fixed constant, so this stays
    // correct even if the mapping on that side changes; see ClientGhostMarkerOutlines' own doc for
    // why no compiled dependency is needed to do this.
    private static final Identifier GHOST_BUILDING_PREVIEW_ID = Identifier.fromNamespaceAndPath("blueprynts", "ghost_building_preview");
    private static final int BUILDING_ZONE_COLOR = 0xFFFFEE55;
    private static final int BUILDING_FIT_COLOR = 0xFF55FF55;
    private static final int BUILDING_NO_FIT_COLOR = 0xFFFF5555;

    // Settlemynts' Priority Locations ({@code guardhouse.PriorityLocationRegistry}) -- a fixed,
    // distinct "something's actively wrong here" red, deliberately not scaled/tinted by level: the
    // request was just to show where they are, not to encode the escalation level visually too.
    private static final int PRIORITY_LOCATION_COLOR = 0xFFFF2222;

    // North arrow -- gated behind ExpeditionistConstants.NORTH_INDICATOR_UNLOCK_LEVEL (level 5 as of
    // the 2026-10-15 re-shuffle, originally 10), added 2026-10-07 once the Expeditionist skill
    // existed to gate it with, per the user's own original design for this arrow ("this arrow can be
    // level blocked by a skill").
    private static final int NORTH_ARROW_COLOR = 0xFFFFFFFF;
    private static final int NORTH_ARROW_HALF_WIDTH = 4;
    private static final int NORTH_ARROW_HEIGHT = 6;
    // Gap between the arrow's apex and the circle's true edge, clearing the BORDER_THICKNESS ring
    // entirely -- the original placement put the arrow *outside* radius, which also meant outside the
    // outer render()-level enableScissor square (left/top/right/bottom, which only touches the circle
    // exactly at the 4 cardinal points): fine at diagonal rotation angles where the square has slack
    // past the circle, but clipped flat at cardinal-ish angles where the square and circle coincide
    // (user report, 2026-10-07, confirmed live). Moving the whole arrow inside the circle's own
    // perimeter avoids the square entirely, not just the border ring.
    private static final int NORTH_ARROW_INSET = BORDER_THICKNESS + 2;

    // Waypoint arrow -- 2026-10-07, the Map screen/waypoint pass. 90% the North arrow's own size per
    // spec ("so that if they overlap both are meaningfully visible"), own color, drawn after (so on
    // top of) the North arrow for the same reason. Gated behind ExpeditionistConstants#
    // CUSTOM_WAYPOINT_UNLOCK_LEVEL (2026-10-15 re-shuffle) -- placement itself already requires that
    // level via the Map screen, so this is really just defensive (a stale waypoint from before a
    // future re-balance, say), not something normally reachable any other way.
    private static final int WAYPOINT_ARROW_COLOR = 0xFF5588FF;
    private static final int WAYPOINT_ARROW_HALF_WIDTH = (int) Math.round(NORTH_ARROW_HALF_WIDTH * 0.9);
    private static final int WAYPOINT_ARROW_HEIGHT = (int) Math.round(NORTH_ARROW_HEIGHT * 0.9);

    // Quest waypoint arrow (2026-10-10, Myssions' design doc item 2) -- same sizing as the manual
    // waypoint arrow above, own color so the two are distinguishable when both are active at once.
    private static final int QUEST_WAYPOINT_ARROW_COLOR = 0xFFFF8800;

    // Wyrld Space special case, explicit user request 2026-11-12 (screenshot: "I don't like how
    // the mini-map works in TinyWyrlds... disable rotation, and show only the full room/connector/
    // entrance/tunnel room that we are inside... skip the topmost [block] and ignore solid blocks
    // until we see air again, and then show the next solid block" -- refined the same conversation
    // to seed that scan from the player's own Y specifically, so a room with multiple real floors
    // at different heights, e.g. a winding ramp tunnel, always shows whichever one the player is
    // currently on). Matched by a hardcoded Identifier, not a compiled dependency -- see {@code
    // minimap.TinyWyrldsMinimapBridge}'s own doc for why only the piece-lookup itself (not this
    // dimension check) goes through a real cross-mod call.
    private static final ResourceKey<Level> WYRLD_SPACE_DIMENSION =
            ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("tinywyrlds", "wyrld_space"));
    // How many extra blocks of margin to sample past a piece's own real footprint, so its walls
    // are visible rather than cropped exactly at the edge.
    private static final int WYRLD_ROOM_VIEW_MARGIN_BLOCKS = 3;
    // How much to visually zoom in on the Wyrld room view -- explicit user request 2026-11-13
    // ("zoom in maybe 2x"), the fit-the-whole-room default having looked too zoomed out live.
    // Applied as a display-time crop in drawTerrainTexture (see its own doc), NOT by shrinking the
    // real sampled radius -- an earlier attempt that divided the radius directly collided with
    // ClientTerrainSampler's scaleBlocksFor floor of 1 block/pixel against the fixed 128x128 image,
    // which made the room render as a tiny, mostly-black sliver instead of zoomed in (confirmed live).
    private static final int WYRLD_ROOM_VIEW_ZOOM = 2;
    // How far above the player's own feet the downward height-scan starts -- enough to clear a
    // standing player's own head inside a typically-sized authored room, so the scan begins in
    // real air rather than inside whatever block is at their exact eye level.
    private static final int WYRLD_ROOM_VIEW_START_Y_MARGIN = 4;

    private int ticksSinceLastSample = RESAMPLE_INTERVAL_TICKS;

    @Override
    public void render(GuiGraphicsExtractor guiGraphics, DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) {
            return;
        }
        // Expeditionist gate (2026-10-07 user request): the minimap doesn't exist at all below this
        // level -- not a greyed-out/disabled state, nothing renders.
        if (Lyfe.getLevel(player, Skills.EXPEDITIONIST_ID) < ExpeditionistConstants.MINIMAP_UNLOCK_LEVEL) {
            return;
        }

        maybeResample(level, player);

        int right = guiGraphics.guiWidth() - MARGIN;
        int top = MARGIN;
        int left = right - SIZE;
        int bottom = top + SIZE;
        int radius = SIZE / 2;
        int cx = left + radius;
        int cz = top + radius;

        // Genuinely circular now, not a square masked to look circular (user report, 2026-09-29,
        // after the masking version: "there are still black remnants of the UI behind the circle...
        // make that fully transparent"). A `fill()` with alpha 0 can't erase pixels another draw call
        // already wrote -- it just blends nothing on top, leaving whatever's there -- so the only way
        // to get real transparency in the corners is to never draw into them at all. Fixed via a real
        // per-row scissor clip (see drawTerrainTexture below) instead of a full-square background
        // fill; the circle's own interior backdrop is filled per-row here for the same reason (so it
        // still reads as a solid panel before the first terrain sample arrives, or through gaps in a
        // translucent texture) without ever touching the square's actual corners.
        guiGraphics.enableScissor(left, top, right, bottom);
        for (int row = 0; row < SIZE; row++) {
            int half = circleHalfWidthAt(radius, row - radius);
            if (half > 0) {
                guiGraphics.fill(cx - half, top + row, cx + half, top + row + 1, BACKGROUND_COLOR);
            }
        }

        // Auto-Rotate, wired up 2026-09-29 for a live test (see ClientMinimapState's own doc) --
        // everything except the player marker is rotated about the minimap's own center so "up" on
        // screen always matches the player's current facing, north-up's usual "up = north" only
        // recovered when facing north (yaw 180). Derivation: the default (unrotated) screen vector
        // for the player's own facing direction is (-sin(yaw), cos(yaw)) in this map's existing
        // (east=+x/right, south=+z/down) convention; solving for the rotation that sends that vector
        // to (0,-1) ("up") gives angle = 180 - yaw, applied directly since JOML's rotation matrix
        // convention matches this same unmodified (x, y-down) formula.
        //
        // Orientation is locked Fixed below ExpeditionistConstants#ORIENTATION_TOGGLE_UNLOCK_LEVEL
        // regardless of the player's own stored toggle state (2026-10-15 re-shuffle) -- the toggle
        // keybind itself is also a no-op below that level (see LyfeModClient), so the stored value
        // never actually changes until the player can reach this level, at which point it's already
        // ClientMinimapState's own default (true/Auto-Rotate) unless they've since toggled it off.
        // Rotation is always off inside Wyrld Space, regardless of the player's own stored toggle/
        // skill level -- see WYRLD_SPACE_DIMENSION's own doc.
        boolean inWyrldSpace = level.dimension().equals(WYRLD_SPACE_DIMENSION);
        boolean orientationToggleUnlocked = Lyfe.getLevel(player, Skills.EXPEDITIONIST_ID) >= ExpeditionistConstants.ORIENTATION_TOGGLE_UNLOCK_LEVEL;
        boolean autoRotate = !inWyrldSpace && orientationToggleUnlocked && ClientMinimapState.autoRotate();
        float rotationRadians = autoRotate ? (float) Math.toRadians(180.0 - player.getYRot()) : 0f;

        // Terrain gets its own per-row scissor+rotate+blit+unrotate+unscissor cycle (see
        // drawTerrainTexture's own doc for why the scissor for each row must be set *before* rotation
        // is pushed, scoped tightly around just that row's blit -- a real, intermittent bug found
        // live, 2026-09-29 ("sometimes it renders the terrain and sometimes it doesn't... look how
        // goofy this looks", a faceted non-circular shape): the earlier version pushed rotation once
        // for the whole content block and then issued each row's scissor *while already rotated*,
        // which is wrong -- a scissor rect is meant to be given in absolute screen space, not the
        // current (possibly rotated) local space.
        drawTerrainTexture(guiGraphics, left, top, autoRotate, rotationRadians, cx, cz, player, inWyrldSpace);

        // Outlines/stakes/the Building Locator preview don't need per-row scissoring at all -- a
        // single rotation block around all three (exactly like the terrain conceptually wants, but
        // scissor-free so there's no ordering trap to get wrong), combined with a plain
        // distance-from-center check before each individual pixel/dot fill (added to drawLine and
        // the two dot-fill call sites below) for the circular clipping itself. That check is valid
        // regardless of whether rotation is currently active: rotation about (cx, cz) never changes a
        // point's distance from (cx, cz), so testing the pre-rotation coordinates is exactly
        // equivalent to testing where the point ends up after rotation.
        if (autoRotate) {
            guiGraphics.pose().pushMatrix();
            guiGraphics.pose().rotateAbout(rotationRadians, cx, cz);
        }
        // Shrunk by MARKER_DOT_RADIUS, not just BORDER_THICKNESS -- a real gap found live, 2026-09-29
        // ("lines still extend maybe a few pixels outside the circle"): isWithinPanel only tests a
        // dot's own center point, so a dot centered right at the panel's edge still had its square
        // extent (+-MARKER_DOT_RADIUS) poking past it. Lines get the same, slightly more generous
        // margin for free -- harmless, they just stop a couple pixels earlier.
        int contentRadius = radius - BORDER_THICKNESS - MARKER_DOT_RADIUS;
        drawOutlines(guiGraphics, left, top, cx, cz, contentRadius, player);
        drawInProgressStakes(guiGraphics, left, top, level, player, cx, cz, contentRadius);
        drawBuildingLocatorPreview(guiGraphics, left, top, level, player, cx, cz, contentRadius);
        drawPriorityLocations(guiGraphics, left, top, cx, cz, contentRadius, player);
        // Drawn inside this same (conditionally rotated) block, not after it -- when Auto-Rotate is
        // on, the pose is rotated so "up" matches the player's facing, and north is wherever that
        // rotation now puts it; drawing the arrow at its default "straight up" position *inside* the
        // rotation swings it around the perimeter to the correct real-world-north angle for free, the
        // same trick drawOutlines/the stakes/the Building Locator preview already rely on.
        //
        // Only drawn at all when autoRotate is true -- corrected 2026-11-13 (explicit user report).
        // The original reasoning ("Fixed is already north-up, so the arrow just stays at the top") was
        // backwards: a north arrow only tells you anything when the map itself doesn't already show
        // north as "up" by definition. In Fixed mode (including every Wyrld Space view, where rotation
        // is always forced off -- see WYRLD_SPACE_DIMENSION's own doc) it would just sit pointing
        // straight up forever, redundant clutter rather than real information. Separate, higher
        // Expeditionist gate than the minimap's own (level 5 vs. 1) -- the minimap can be unlocked
        // without the North indicator yet.
        if (autoRotate && Lyfe.getLevel(player, Skills.EXPEDITIONIST_ID) >= ExpeditionistConstants.NORTH_INDICATOR_UNLOCK_LEVEL) {
            drawBearingArrow(guiGraphics, cx, cz, radius, 0f, NORTH_ARROW_HALF_WIDTH, NORTH_ARROW_HEIGHT, NORTH_ARROW_COLOR);
        }
        // Waypoint arrow, drawn after (on top of) the North arrow -- see WAYPOINT_ARROW_* doc.
        // Dimension-gated: a waypoint set in a different dimension than the player's current one is
        // never drawn (see ClientWaypointState's own doc for why it's cleared outright on a
        // dimension change rather than left stale).
        if (ClientWaypointState.isSet() && ClientWaypointState.dimension().equals(Optional.of(level.dimension()))
                && Lyfe.getLevel(player, Skills.EXPEDITIONIST_ID) >= ExpeditionistConstants.CUSTOM_WAYPOINT_UNLOCK_LEVEL) {
            BlockPos waypoint = ClientWaypointState.pos().orElseThrow();
            double dx = waypoint.getX() + 0.5 - player.getX();
            double dz = waypoint.getZ() + 0.5 - player.getZ();
            float bearingRadians = (float) Math.atan2(dx, -dz);
            drawBearingArrow(guiGraphics, cx, cz, radius, bearingRadians, WAYPOINT_ARROW_HALF_WIDTH, WAYPOINT_ARROW_HEIGHT, WAYPOINT_ARROW_COLOR);
        }
        // Quest waypoint arrow -- same shape as the manual one above, separate state/color so both
        // can be active and distinguishable at once.
        if (ClientQuestWaypointState.isSet() && ClientQuestWaypointState.dimension().equals(Optional.of(level.dimension()))) {
            BlockPos waypoint = ClientQuestWaypointState.pos().orElseThrow();
            double dx = waypoint.getX() + 0.5 - player.getX();
            double dz = waypoint.getZ() + 0.5 - player.getZ();
            float bearingRadians = (float) Math.atan2(dx, -dz);
            drawBearingArrow(guiGraphics, cx, cz, radius, bearingRadians, WAYPOINT_ARROW_HALF_WIDTH, WAYPOINT_ARROW_HEIGHT, QUEST_WAYPOINT_ARROW_COLOR);
        }
        if (autoRotate) {
            guiGraphics.pose().popMatrix();
        }

        drawCircularBorder(guiGraphics, left, top);

        // Always dead center, never itself rotated -- a plain symmetric square, so this is drawn
        // last/outside the rotation block either way, but kept explicit for clarity.
        guiGraphics.fill(cx - 2, cz - 2, cx + 2, cz + 2, PLAYER_MARKER_COLOR);
        guiGraphics.disableScissor();
    }

    /**
     * The terrain texture, clipped to the inscribed circle (radius {@code SIZE/2}) via a real
     * per-row scissor rather than drawn as a full square and painted over afterward -- the latter
     * can only ever hide content behind an opaque fill, never actually show the game world through
     * it (see this class's own doc, 2026-09-29). Re-issues the same full blit once per row, each
     * time scissored down to just that row's circular width; cheap for a 100x100-ish overlay (a
     * bounded, small number of extra draw calls, not a per-pixel cost).
     *
     * <p><b>Scissor must be set before rotation is pushed, every time</b> -- a real, intermittent bug
     * found live, 2026-09-29: an earlier version pushed the rotation once for the whole content block
     * and issued each row's scissor from inside it, which is wrong. A scissor rect is specified in
     * absolute screen space; giving it while the pose is already rotated effectively asks for "this
     * absolute rect, but then transform it by the current rotation too" the next time anything is
     * drawn, producing a corrupted, rotation-dependent (and here, empty-most-of-the-time) clip region.
     * Each row now pushes rotation fresh, scoped tightly around just that row's own blit call, with
     * the scissor already active and fixed in absolute space before rotation ever begins.
     */
    /**
     * Scrolls the cached terrain texture to compensate for how far the player has moved since it was
     * sampled -- real bug found live, 2026-10-09 ("those four yellow stake icons are supposed to be
     * on the four corners of the black square [obsidian, real terrain]... clearly the yellow icons
     * are not in the correct location when compared to the map"). The texture is always blit at a
     * fixed screen position (as if the player were exactly at {@code sampledCenterX}/{@code
     * sampledCenterZ}), while every overlay dot/line ({@link #drawOutlines}/{@link
     * #drawInProgressStakes}/etc.) is computed relative to the player's real, LIVE position --
     * {@link ClientGhostMarkerOutlines#pointsNear} literally subtracts the player's current {@code
     * getX()}/{@code getZ()}. Resampling only triggers once the player has drifted {@link
     * #MOVE_RESAMPLE_THRESHOLD_BLOCKS} blocks from the last sample center, so there's always a
     * standing gap between "where the cached image is centered" and "where the player actually is
     * right now" -- previously never corrected for, so the whole terrain image was silently offset
     * from every overlay drawn on top of it by exactly that drift. Shifting the blit's destination by
     * the drift (in the same world-to-screen convention every other overlay already uses) keeps the
     * live player position -- not the stale sample center -- as what's actually centered on screen.
     */
    private void drawTerrainTexture(GuiGraphicsExtractor guiGraphics, int left, int top, boolean autoRotate, float rotationRadians, float cx, float cz, LocalPlayer player, boolean inWyrldSpace) {
        if (!ClientMinimapState.hasTexture()) {
            return;
        }
        int radius = SIZE / 2;
        int cxInt = left + radius;

        // Wyrld Space's "zoom in 2x" is applied here, as a display-time crop of the already-sampled
        // image, rather than by shrinking the real sampled radius (see maybeResampleWyrldRoom's own
        // doc for why that collided badly with ClientTerrainSampler's scaleBlocksFor floor). Cropping
        // to the center cropSize x cropSize region and stretching it to the same SIZE x SIZE
        // destination doubles how large each sampled block appears on screen, without the sample
        // itself ever changing.
        int zoomFactor = inWyrldSpace ? WYRLD_ROOM_VIEW_ZOOM : 1;
        int cropSize = ClientTerrainSampler.IMAGE_SIZE / zoomFactor;
        int cropOffset = (ClientTerrainSampler.IMAGE_SIZE - cropSize) / 2;

        int sampledRadius = ClientMinimapState.sampledEffectiveRadius();
        int shiftX = 0;
        int shiftZ = 0;
        if (sampledRadius > 0) {
            // Multiplied by zoomFactor -- the crop above makes each sampled block occupy zoomFactor
            // times as many screen pixels, so the drift-compensation shift (computed in screen
            // pixels) must scale by the same factor to stay aligned with the now-zoomed-in image.
            double pixelsPerBlock = zoomFactor * (double) SIZE / (sampledRadius * 2);
            shiftX = (int) Math.round((ClientMinimapState.sampledCenterX() - player.getX()) * pixelsPerBlock);
            shiftZ = (int) Math.round((ClientMinimapState.sampledCenterZ() - player.getZ()) * pixelsPerBlock);
        }
        int blitLeft = left + shiftX;
        int blitTop = top + shiftZ;
        int cropU = cropOffset;
        int cropV = cropOffset;
        if (inWyrldSpace && sampledRadius > 0) {
            // Zoomed view: move the crop window itself to follow the player's drift from the
            // sampled center, instead of shifting the already-cropped image on screen -- shifting a
            // crop leaves an empty strip along the edge it moved away from (2026-11-30, same fix as
            // maybeResampleWyrldRoom's player-centered sample).
            double imagePixelsPerBlock = ClientTerrainSampler.IMAGE_SIZE / (sampledRadius * 2.0);
            cropU = Math.clamp(cropOffset + (int) Math.round((player.getX() - ClientMinimapState.sampledCenterX()) * imagePixelsPerBlock),
                    0, ClientTerrainSampler.IMAGE_SIZE - cropSize);
            cropV = Math.clamp(cropOffset + (int) Math.round((player.getZ() - ClientMinimapState.sampledCenterZ()) * imagePixelsPerBlock),
                    0, ClientTerrainSampler.IMAGE_SIZE - cropSize);
            blitLeft = left;
            blitTop = top;
        }

        for (int row = 0; row < SIZE; row++) {
            int half = circleHalfWidthAt(radius, row - radius);
            if (half <= 0) {
                continue;
            }
            int y = top + row;
            // enableScissor/disableScissor is a real stack (confirmed via decompiled source after a
            // separate real bug, 2026-09-29: calling enableScissor repeatedly without a disableScissor
            // between each call left ~SIZE unpopped entries active for the rest of the frame and
            // beyond, corrupting every screen rendered afterward -- including the pause menu, which is
            // why Escape produced a click sound but no visible menu at all). Each row must push and
            // pop its own scissor in turn, never leaving more than one extra level on the stack.
            guiGraphics.enableScissor(cxInt - half, y, cxInt + half, y + 1);
            if (autoRotate) {
                guiGraphics.pose().pushMatrix();
                guiGraphics.pose().rotateAbout(rotationRadians, cx, cz);
            }
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, ClientMinimapState.textureId(), blitLeft, blitTop, cropU, cropV,
                    SIZE, SIZE, cropSize, cropSize,
                    ClientTerrainSampler.IMAGE_SIZE, ClientTerrainSampler.IMAGE_SIZE);
            if (autoRotate) {
                guiGraphics.pose().popMatrix();
            }
            guiGraphics.disableScissor();
        }
        // No explicit "restore" needed -- popping every row's own scissor above already returns to
        // whichever scissor was active before this method was called (render()'s own outer square).
    }

    /** A {@link #BORDER_THICKNESS}-pixel ring drawn just inside the circle's own edge -- one pair of horizontal strips per row, replacing the old 4-rectangle square frame. */
    private void drawCircularBorder(GuiGraphicsExtractor guiGraphics, int left, int top) {
        int radius = SIZE / 2;
        int cx = left + radius;
        for (int row = 0; row < SIZE; row++) {
            int y = top + row;
            int dz = row - radius;
            int outerHalf = circleHalfWidthAt(radius, dz);
            int innerHalf = circleHalfWidthAt(radius - BORDER_THICKNESS, dz);
            int circleLeft = cx - outerHalf;
            int circleRight = cx + outerHalf;
            int bandInnerLeft = cx - innerHalf;
            int bandInnerRight = cx + innerHalf;
            guiGraphics.fill(circleLeft, y, bandInnerLeft, y + 1, BORDER_COLOR);
            guiGraphics.fill(bandInnerRight, y, circleRight, y + 1, BORDER_COLOR);
        }
    }

    /**
     * A small solid triangle pointing outward (apex nearest the edge, base toward center), sitting
     * just inside the circle's own border ring -- not outside the circle, which used to clip at
     * certain rotation angles (see {@link #NORTH_ARROW_INSET}'s own doc). {@code bearingRadians}
     * places it anywhere around the perimeter (0 = straight up/north, increasing clockwise, matching
     * real-world bearing) -- generalized 2026-10-07 from the North-only version so the same method
     * also draws the waypoint arrow at its own real bearing. At a non-north bearing the triangle
     * itself must also rotate (apex-to-center is no longer simply "downward" in screen space), so
     * this walks along the apex->center direction and its perpendicular directly, filling one pixel
     * at a time -- cheap at this size (a handful of pixels), and the only correct option since no
     * triangle-fill primitive exists on {@code GuiGraphicsExtractor} and {@code fill}'s rectangles
     * can't express an arbitrary rotation the way the old axis-aligned, north-only version got away
     * with via per-row rectangles.
     */
    private void drawBearingArrow(GuiGraphicsExtractor guiGraphics, int cx, int cz, int radius,
            float bearingRadians, int halfWidth, int height, int color) {
        int inset = radius - NORTH_ARROW_INSET;
        float apexX = cx + inset * (float) Math.sin(bearingRadians);
        float apexY = cz - inset * (float) Math.cos(bearingRadians);
        // Unit vector from the apex toward the center (opposite of the outward bearing direction),
        // and its perpendicular for the triangle's width.
        float alongX = -(float) Math.sin(bearingRadians);
        float alongY = (float) Math.cos(bearingRadians);
        float perpX = alongY;
        float perpY = -alongX;
        for (int row = 0; row < height; row++) {
            float rowHalfWidth = (float) (halfWidth * (row / (double) (height - 1)));
            int steps = Math.max(1, Math.round(rowHalfWidth * 2) + 1);
            for (int i = 0; i < steps; i++) {
                float offset = steps == 1 ? 0f : -rowHalfWidth + (2 * rowHalfWidth) * i / (steps - 1);
                int x = Math.round(apexX + alongX * row + perpX * offset);
                int y = Math.round(apexY + alongY * row + perpY * offset);
                guiGraphics.fill(x, y, x + 1, y + 1, color);
            }
        }
    }

    /** Half-width (in pixels) of a circle of the given {@code radius} at vertical offset {@code dz} from its center -- 0 once {@code dz} is outside the circle entirely. */
    private static int circleHalfWidthAt(int radius, int dz) {
        if (Math.abs(dz) > radius) {
            return 0;
        }
        return (int) Math.floor(Math.sqrt((double) radius * radius - (double) dz * dz));
    }

    /** Throttled: a fresh sample only kicks off once the player has moved past a threshold, the radius changed, or on the periodic cadence -- and never while one is already in flight. */
    private void maybeResample(ClientLevel level, LocalPlayer player) {
        if (ClientMinimapState.isSampling()) {
            return;
        }
        ticksSinceLastSample++;

        if (level.dimension().equals(WYRLD_SPACE_DIMENSION)) {
            maybeResampleWyrldRoom(level, player);
            return;
        }

        int expeditionistLevel = Lyfe.getLevel(player, Skills.EXPEDITIONIST_ID);
        int uncappedRadius = MinimapZoom.radiusFor(expeditionistLevel);
        // Never sample further than the client can actually guarantee is loaded -- real bug found
        // live, 2026-10-07 ("tearing" lines, worst at full zoom-out, gone once zoomed in a couple of
        // steps, happening regardless of where/how the player was moving): ClientTerrainSampler
        // leaves a transparent gap for any not-yet-loaded chunk, and the minimap's own radius was
        // free to exceed the client's actual render distance, so the outer ring of the sampled image
        // sat right at (or past) the edge of loaded terrain -- which flickers in and out of being
        // loaded as the chunk grid shifts with normal movement, regardless of whether the area is
        // newly- or long-since-explored. getEffectiveRenderDistance() already accounts for a
        // server-enforced view-distance cap, not just the client's own setting. One chunk of margin
        // so the outermost sampled ring isn't sitting exactly on the boundary chunk, which churns
        // load/unload the most.
        int renderDistanceBlocks = Math.max(1, Minecraft.getInstance().options.getEffectiveRenderDistance() - 1) * 16;
        int radius = Math.min(uncappedRadius, renderDistanceBlocks);

        int playerX = player.getBlockX();
        int playerZ = player.getBlockZ();
        boolean moved = Math.abs(playerX - ClientMinimapState.sampledCenterX()) > MOVE_RESAMPLE_THRESHOLD_BLOCKS
                || Math.abs(playerZ - ClientMinimapState.sampledCenterZ()) > MOVE_RESAMPLE_THRESHOLD_BLOCKS;
        boolean radiusChanged = radius != ClientMinimapState.sampledRadius();
        boolean due = ticksSinceLastSample >= RESAMPLE_INTERVAL_TICKS;

        if (!ClientMinimapState.hasTexture() || radiusChanged || (due && moved)) {
            ticksSinceLastSample = 0;
            ClientMinimapState.beginSampling();
            ClientTerrainSampler.sampleAsync(level, playerX, playerZ, radius,
                    image -> ClientMinimapState.setTexture(image, playerX, playerZ, radius));
        }
    }

    /** The Wyrld Space branch of {@link #maybeResample} -- centers/sizes the sample on the
     *  player's own current Wyrld INSTANCE (see {@link ClientWyrldPieceState}) instead of their live
     *  position/skill-scaled radius, and seeds the height scan from their own current Y instead of
     *  the heightmap. Corrected 2026-11-13 from an earlier version scoped to the single current
     *  piece (room/connector) -- that clipped too tightly, cutting off the rest of the same tunnel
     *  the player is actually walking through; the whole instance's own bounds still can't leak a
     *  different, unrelated Wyrld's content, since each instance gets its own non-overlapping
     *  allocated space (see {@code TinyWyrldsMinimapBridge#getCurrentPiece}'s own doc). The sampled
     *  center/radius only actually change when the player enters a different instance entirely, but
     *  this still resamples on the same {@code due} cadence as the overworld path regardless --
     *  cheap (self-throttled, async, same as everywhere else in this class) and means the view
     *  re-seeds from the player's current Y as they walk up/down (e.g. a winding ramp), not just
     *  when the instance itself changes. Falls back to a small view centered on the player directly
     *  if no instance is currently known (TinyWyrlds isn't loaded, or this Wyrld predates the
     *  feature) -- same fallback a pre-feature Wyrld already needs. */
    private void maybeResampleWyrldRoom(ClientLevel level, LocalPlayer player) {
        boolean due = ticksSinceLastSample >= RESAMPLE_INTERVAL_TICKS;
        if (ClientMinimapState.hasTexture() && !due) {
            return;
        }

        int centerX;
        int centerZ;
        int radius;
        Optional<ClientTerrainSampler.ClipBounds> clipBounds;
        if (ClientWyrldPieceState.present()) {
            BlockPos min = ClientWyrldPieceState.min();
            BlockPos max = ClientWyrldPieceState.maxExclusive();
            // Centered on the PLAYER, not the instance's own middle -- real live bug, 2026-11-30:
            // once Tunnels started scaling with their real door layout (TinyWyrlds'
            // ShapedTunnelPlanner) an instance could span hundreds of blocks, and a whole-instance
            // sample (a) dropped to several blocks per pixel and (b) left the player far from the
            // image center, outside drawTerrainTexture's centered zoom crop entirely -- a black
            // minimap with only a sliver of the instance's middle at one edge. A fixed
            // IMAGE_SIZE/2 radius is exactly 1 block/pixel, which is also what every small room
            // already got before (ClientTerrainSampler's scaleBlocksFor floor clamped them up to
            // it), so small instances look identical. Still clipped to the instance's own bounds.
            centerX = player.getBlockX();
            centerZ = player.getBlockZ();
            int halfWidth = ClientTerrainSampler.IMAGE_SIZE / 2 - WYRLD_ROOM_VIEW_MARGIN_BLOCKS;
            int halfLength = halfWidth;
            // Deliberately NOT divided by any zoom factor here -- found 2026-11-13, a real live
            // regression: halving this real-world sample radius collided with ClientTerrainSampler's
            // existing scaleBlocksFor floor of 1 block/pixel against the fixed 128x128 image grid.
            // Once the requested radius drops below imageSize/2 (64), shrinking it further doesn't
            // sample a smaller area at all -- the real coverage silently balloons back up to the
            // clamp's own floor (64), which is what ClientMinimapState's sampledEffectiveRadius
            // correctly (if confusingly) reported, making the room render as a tiny, mostly-black
            // sliver instead of zoomed in. The zoom itself is applied purely as a display-time crop
            // in drawTerrainTexture, which never touches the real sampled radius -- see
            // WYRLD_ROOM_VIEW_ZOOM's own doc.
            radius = Math.max(1, Math.max(halfWidth, halfLength) + WYRLD_ROOM_VIEW_MARGIN_BLOCKS);
            // Clipped to the piece's own real bounds -- see ClipBounds' own doc: rooms are packed
            // with no guaranteed gap, so without this a sample near a wall can show a neighboring,
            // unrelated generated Wyrld instance's own content (confirmed live via screenshot).
            clipBounds = Optional.of(new ClientTerrainSampler.ClipBounds(min.getX(), max.getX(), min.getZ(), max.getZ()));
        } else {
            centerX = player.getBlockX();
            centerZ = player.getBlockZ();
            radius = SIZE / 2;
            clipBounds = Optional.empty();
        }

        ticksSinceLastSample = 0;
        ClientMinimapState.beginSampling();
        int startY = player.getBlockY() + WYRLD_ROOM_VIEW_START_Y_MARGIN;
        ClientTerrainSampler.sampleAsync(level, centerX, centerZ, radius, ClientTerrainSampler.IMAGE_SIZE,
                false, OptionalInt.of(startY), clipBounds,
                image -> ClientMinimapState.setTexture(image, centerX, centerZ, radius));
    }

    private void drawOutlines(GuiGraphicsExtractor guiGraphics, int left, int top, float cx, float cz, int panelRadius, LocalPlayer player) {
        int radius = ClientMinimapState.sampledEffectiveRadius();
        if (radius <= 0) {
            return;
        }
        double pixelsPerBlock = (double) SIZE / (radius * 2);
        // Subtracts the player's own LIVE position every frame, not a stale offset baked in back
        // when the payload was last sent -- see MinimapEntitiesPayload's own class doc for the real
        // drift bug this replaced (2026-11-13).
        double playerX = player.getX();
        double playerZ = player.getZ();
        for (MinimapEntitiesPayload.Outline outline : ClientMinimapState.outlines()) {
            int color = switch (outline.kind()) {
                case SETTLEMENT_CORE -> 0xFFFFFFFF;
                case PLOT -> 0xFF55AAFF;
                case NATURAL_SETTLEMENT -> 0xFFFFD24C; // gold -- distinct from player-founded white/light-blue
                case NATURAL_PLOT -> 0xFFFF55FF; // magenta -- distinct from all three above
            };
            var xs = outline.worldX();
            var zs = outline.worldZ();
            int count = xs.size();
            for (int i = 0; i < count; i++) {
                int j = (i + 1) % count;
                int x1 = left + SIZE / 2 + (int) Math.round((xs.get(i) - playerX) * pixelsPerBlock);
                int y1 = top + SIZE / 2 + (int) Math.round((zs.get(i) - playerZ) * pixelsPerBlock);
                int x2 = left + SIZE / 2 + (int) Math.round((xs.get(j) - playerX) * pixelsPerBlock);
                int y2 = top + SIZE / 2 + (int) Math.round((zs.get(j) - playerZ) * pixelsPerBlock);
                drawLine(guiGraphics, x1, y1, x2, y2, color, cx, cz, panelRadius);
            }
        }
    }

    /**
     * Settlemynts' Priority Locations ({@link MinimapEntitiesPayload.PriorityMarker}) -- real
     * follow-up request, 2026-11-15: "Priority Locations should show upon a player's minimap if
     * they are nearby." Absolute world coordinates, same live-drift-correction convention {@link
     * #drawOutlines} already established (see {@link MinimapEntitiesPayload}'s own class doc) --
     * these persist for the duration of a fight, not just a single frame, so baking in a
     * player-relative offset at send time would go stale the same way outlines used to.
     *
     * <p>Draws a real ring at the location's own alert radius, not just a center dot (same-day
     * follow-up: "I'd like to see a circle showing the radius of the alert region, not just a
     * dot") -- {@link #drawRing} walks the circumference directly rather than reusing {@link
     * #circleHalfWidthAt}'s per-row scan, since that helper only knows how to fill a disc/band
     * centered on the minimap's own panel, not draw an outline centered anywhere else on it.
     */
    private void drawPriorityLocations(GuiGraphicsExtractor guiGraphics, int left, int top, float cx, float cz, int panelRadius, LocalPlayer player) {
        int radius = ClientMinimapState.sampledEffectiveRadius();
        if (radius <= 0) {
            return;
        }
        double pixelsPerBlock = (double) SIZE / (radius * 2);
        double playerX = player.getX();
        double playerZ = player.getZ();
        for (MinimapEntitiesPayload.PriorityMarker marker : ClientMinimapState.priorityMarkers()) {
            int x = left + SIZE / 2 + (int) Math.round((marker.worldX() - playerX) * pixelsPerBlock);
            int y = top + SIZE / 2 + (int) Math.round((marker.worldZ() - playerZ) * pixelsPerBlock);
            if (isWithinPanel(x, y, cx, cz, panelRadius)) {
                guiGraphics.fill(x - MARKER_DOT_RADIUS, y - MARKER_DOT_RADIUS, x + MARKER_DOT_RADIUS, y + MARKER_DOT_RADIUS, PRIORITY_LOCATION_COLOR);
            }
            double ringPixelRadius = marker.alertRadiusBlocks() * pixelsPerBlock;
            drawRing(guiGraphics, x, y, ringPixelRadius, PRIORITY_LOCATION_COLOR, cx, cz, panelRadius);
        }
    }

    /** An unfilled circle of {@code pixelRadius} centered on {@code (centerX, centerY)}, clipped to the minimap's own circular panel -- walks the circumference by angle rather than by row, since (unlike {@link #drawCircularBorder}) its center isn't necessarily the panel's own center. */
    private static void drawRing(GuiGraphicsExtractor guiGraphics, int centerX, int centerY, double pixelRadius, int color, float cx, float cz, int panelRadius) {
        if (pixelRadius <= 0) {
            return;
        }
        int steps = Math.max(32, (int) Math.round(2 * Math.PI * pixelRadius));
        for (int i = 0; i < steps; i++) {
            double angle = 2 * Math.PI * i / steps;
            int x = centerX + (int) Math.round(pixelRadius * Math.sin(angle));
            int y = centerY - (int) Math.round(pixelRadius * Math.cos(angle));
            if (isWithinPanel(x, y, cx, cz, panelRadius)) {
                guiGraphics.fill(x, y, x + 1, y + 1, color);
            }
        }
    }

    /**
     * Not-yet-finalized plot/settlement-perimeter stakes -- drawn as small dots (no connecting
     * lines: without a compiled dependency on Settlemynts, Lyfe has no way to read {@code
     * placementIndex}/session grouping off these entities, only their positions -- see {@code
     * ClientGhostMarkerOutlines}' own doc). Real fix for "stakes that aren't finalized yet aren't
     * showing up," 2026-09-29 -- {@link #drawOutlines} only ever sees Cartographyr-registered
     * (i.e. already-finalized) plots/settlements.
     */
    private void drawInProgressStakes(GuiGraphicsExtractor guiGraphics, int left, int top, ClientLevel level, LocalPlayer player, float cx, float cz, int panelRadius) {
        int radius = ClientMinimapState.sampledEffectiveRadius();
        if (radius <= 0) {
            return;
        }
        double pixelsPerBlock = (double) SIZE / (radius * 2);
        List<int[]> points = new ArrayList<>();
        points.addAll(ClientGhostMarkerOutlines.pointsNear(level, player, GHOST_PLOT_STAKE_ID, radius));
        points.addAll(ClientGhostMarkerOutlines.pointsNear(level, player, GHOST_PERIMETER_STAKE_ID, radius));
        for (int[] point : points) {
            int x = left + SIZE / 2 + (int) Math.round(point[0] * pixelsPerBlock);
            int y = top + SIZE / 2 + (int) Math.round(point[1] * pixelsPerBlock);
            if (isWithinPanel(x, y, cx, cz, panelRadius)) {
                guiGraphics.fill(x - MARKER_DOT_RADIUS, y - MARKER_DOT_RADIUS, x + MARKER_DOT_RADIUS, y + MARKER_DOT_RADIUS, IN_PROGRESS_STAKE_COLOR);
            }
        }
    }

    /**
     * The Building Locator's live preview (user request, 2026-09-29) -- the plot's own buildable-zone
     * outline (yellow, static) plus the currently-aimed proposed footprint's outline (green if it
     * fits, red if it doesn't), both driven entirely by Blueprynts' server-tick-regenerated ghost
     * markers (see {@code construction.BuildingLocatorTicker} there) -- Lyfe only ever reads their
     * positions and floating block color, never computes fit itself.
     */
    private void drawBuildingLocatorPreview(GuiGraphicsExtractor guiGraphics, int left, int top, ClientLevel level, LocalPlayer player, float cx, float cz, int panelRadius) {
        int radius = ClientMinimapState.sampledEffectiveRadius();
        if (radius <= 0) {
            return;
        }
        double pixelsPerBlock = (double) SIZE / (radius * 2);
        for (ClientGhostMarkerOutlines.ColoredPoint point : ClientGhostMarkerOutlines.pointsWithBlockNear(level, player, GHOST_BUILDING_PREVIEW_ID, radius)) {
            int color;
            if (point.block() == Blocks.LIME_STAINED_GLASS) {
                color = BUILDING_FIT_COLOR;
            } else if (point.block() == Blocks.RED_STAINED_GLASS) {
                color = BUILDING_NO_FIT_COLOR;
            } else {
                color = BUILDING_ZONE_COLOR;
            }
            int x = left + SIZE / 2 + (int) Math.round(point.dx() * pixelsPerBlock);
            int y = top + SIZE / 2 + (int) Math.round(point.dz() * pixelsPerBlock);
            if (isWithinPanel(x, y, cx, cz, panelRadius)) {
                guiGraphics.fill(x - MARKER_DOT_RADIUS, y - MARKER_DOT_RADIUS, x + MARKER_DOT_RADIUS, y + MARKER_DOT_RADIUS, color);
            }
        }
    }

    /**
     * Simple integer walk, one filled pixel per step -- screen-space, not Cartographyr's own
     * block-grid {@code supercoverLine}. Each pixel is skipped once it's outside the circular panel
     * ({@code cx}/{@code cz}/{@code panelRadius}) -- a real bug, 2026-09-29 ("lines are extending
     * outside the circle"): once the square corners stopped being painted over (see this class's own
     * doc on true transparency there), lines that always extended into them became visible poking
     * past the circular border instead of being hidden by the old opaque mask.
     */
    private static void drawLine(GuiGraphicsExtractor guiGraphics, int x1, int y1, int x2, int y2, int color, float cx, float cz, int panelRadius) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        if (steps == 0) {
            if (isWithinPanel(x1, y1, cx, cz, panelRadius)) {
                guiGraphics.fill(x1, y1, x1 + 1, y1 + 1, color);
            }
            return;
        }
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            int x = x1 + Math.round((x2 - x1) * t);
            int y = y1 + Math.round((y2 - y1) * t);
            if (isWithinPanel(x, y, cx, cz, panelRadius)) {
                guiGraphics.fill(x, y, x + 1, y + 1, color);
            }
        }
    }

    /** Whether {@code (x, y)} lies within {@code panelRadius} of {@code (cx, cz)} -- valid regardless of any pose rotation currently active, since rotation about that same center never changes a point's distance from it. */
    private static boolean isWithinPanel(int x, int y, float cx, float cz, int panelRadius) {
        float dx = x - cx;
        float dz = y - cz;
        return dx * dx + dz * dz <= (float) panelRadius * panelRadius;
    }
}
