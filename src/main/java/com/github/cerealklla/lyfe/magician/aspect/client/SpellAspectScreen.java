package com.github.cerealklla.lyfe.magician.aspect.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.github.cerealklla.lyfe.magician.SpellCasting;
import com.github.cerealklla.lyfe.magician.SpellIds;
import com.github.cerealklla.lyfe.magician.SpellProficiencyCurve;
import com.github.cerealklla.lyfe.magician.aspect.AspectMixMath;
import com.github.cerealklla.lyfe.magician.aspect.AspectSaveCost;
import com.github.cerealklla.lyfe.magician.aspect.SaveSpellAspectMixPayload;
import com.github.cerealklla.lyfe.magician.aspect.SpellAspectDefinitions;
import com.github.cerealklla.lyfe.magician.aspect.SpellAspects;
import com.github.cerealklla.lyfe.magician.aspect.UnlockSpellAspectPayload;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

/**
 * The Spell Aspects "mixing page" (design doc Section 30.2, user spec): "On the 'mixing' page would be a
 * 'Save' button which locks in the changes. I'd like to see on the left the list of stats, with a (+N)
 * next to each which can be modified by the Slider/Mixing Pad on the right half of the screen. As the
 * Aspect increases, the next Aspects mixable stat becomes visible."
 *
 * <p>Dragging the dot only previews; nothing changes until Save, which the server re-validates and
 * charges for ({@code SpellAspectService#saveMix}). The reset button appears only at mastery 25 with a
 * next Aspect defined, and needs a second click to confirm since it wipes the spell's mastery.
 */
public final class SpellAspectScreen extends Screen {

    private static final int TEXT = 0xFFE0E0E0;
    private static final int DIM = 0xFF9A9A9A;
    private static final int BONUS = 0xFF7CFC9A;
    private static final int LINE = 0xFF8080C0;
    private static final int DOT = 0xFFFFD040;
    private static final int PANEL = 0xC0101018;

    private final Screen parent;
    private final Identifier spellId;
    // -1 = the player's own spells; otherwise a summoned Companion/Allay the player owns (design doc 30.3).
    private final int targetEntityId;
    private List<Double> weights;
    private int aspectLevel;
    private boolean confirmingReset;
    private Button saveButton;
    private Button resetButton;
    private boolean dragging;

    public SpellAspectScreen(Screen parent, Identifier spellId) {
        this(parent, spellId, -1);
    }

    public SpellAspectScreen(Screen parent, Identifier spellId, int targetEntityId) {
        super(Component.literal(SpellIds.displayName(spellId)));
        this.parent = parent;
        this.spellId = spellId;
        this.targetEntityId = targetEntityId;
    }

    /** The caster whose spell is being mixed (falls back to the player if a Companion went out of view). */
    private net.minecraft.world.entity.LivingEntity player() {
        Player self = Minecraft.getInstance().player;
        if (targetEntityId < 0 || Minecraft.getInstance().level == null) {
            return self;
        }
        return Minecraft.getInstance().level.getEntity(targetEntityId) instanceof net.minecraft.world.entity.LivingEntity living
                ? living : self;
    }

    private SpellAspects.Entry entry() {
        return player().getData(ModAttachments.SPELL_ASPECTS).get(spellId);
    }

    private int mastery() {
        return SpellCasting.proficiencyLevel(player(), spellId);
    }

    @Override
    protected void init() {
        SpellAspects.Entry entry = entry();
        aspectLevel = entry.level();
        weights = new ArrayList<>(entry.weights());
        if (weights.size() != aspectLevel + 1) {
            weights = new ArrayList<>(List.of(1.0));
        }
        int bottom = height - 30;
        saveButton = addRenderableWidget(Button.builder(Component.literal("Save"), b -> save())
                .bounds(width / 2 - 155, bottom, 100, 20).build());
        resetButton = addRenderableWidget(Button.builder(Component.literal("Unlock next Aspect"), b -> reset())
                .bounds(width / 2 - 50, bottom, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(width / 2 + 105, bottom, 50, 20).build());
        refreshButtons();
    }

    private void refreshButtons() {
        saveButton.visible = aspectLevel > 0;
        saveButton.active = aspectLevel > 0 && !sameAsSaved();
        boolean canReset = mastery() >= SpellProficiencyCurve.MAX_LEVEL && SpellAspectDefinitions.hasNextAspect(spellId, aspectLevel);
        resetButton.visible = canReset;
        resetButton.setMessage(Component.literal(confirmingReset ? "Confirm: reset mastery to 0?" : "Unlock next Aspect"));
    }

    private boolean sameAsSaved() {
        List<Double> saved = entry().weights();
        if (saved.size() != weights.size()) {
            return false;
        }
        for (int i = 0; i < saved.size(); i++) {
            if (Math.abs(saved.get(i) - weights.get(i)) > 1e-4) {
                return false;
            }
        }
        return true;
    }

    private void save() {
        send(new SaveSpellAspectMixPayload(targetEntityId, spellId, List.copyOf(weights)));
    }

    private void reset() {
        if (!confirmingReset) {
            confirmingReset = true;
            refreshButtons();
            return;
        }
        send(new UnlockSpellAspectPayload(targetEntityId, spellId));
        onClose();
    }

    private void send(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(new ServerboundCustomPayloadPacket(payload));
        }
    }

    // --- layout of the right-hand control ---------------------------------------------------------

    private int padCenterX() {
        return width * 3 / 4;
    }

    private int padCenterY() {
        return height / 2;
    }

    private int padRadius() {
        return Math.max(30, Math.min(width / 4 - 30, height / 2 - 60));
    }

    private int[] toScreen(double x, double y) {
        return new int[] {padCenterX() + (int) Math.round(x * padRadius()), padCenterY() + (int) Math.round(y * padRadius())};
    }

    private void moveDotTo(double mouseX, double mouseY) {
        double x = (mouseX - padCenterX()) / padRadius();
        double y = (mouseY - padCenterY()) / padRadius();
        weights = new ArrayList<>(AspectMixMath.weightsFor(aspectLevel + 1, x, y));
        refreshButtons();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (aspectLevel > 0 && event.x() > width / 2.0
                && Math.abs(event.x() - padCenterX()) <= padRadius() + 8
                && Math.abs(event.y() - padCenterY()) <= padRadius() + 8) {
            dragging = true;
            moveDotTo(event.x(), event.y());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            moveDotTo(event.x(), event.y());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return super.mouseReleased(event);
    }

    // --- rendering --------------------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, PANEL);
        // Review fix 2026-11-29: if a Companion target leaves view, close rather than silently showing --
        // and possibly saving -- the player's own spell data under the Companion's id.
        if (targetEntityId >= 0 && !(Minecraft.getInstance().level != null
                && Minecraft.getInstance().level.getEntity(targetEntityId) instanceof net.minecraft.world.entity.LivingEntity)) {
            onClose();
            return;
        }
        // Keep Save's enabled state current (it goes stale once a Save is confirmed by the server).
        saveButton.active = aspectLevel > 0 && !sameAsSaved();
        // The server may have changed the data (Save confirmed, reset) -- re-read when it does.
        SpellAspects.Entry entry = entry();
        if (entry.level() != aspectLevel) {
            rebuildWidgets();
        }
        int m = mastery();
        int left = 20;
        int y = 20;
        graphics.text(font, SpellIds.displayName(spellId, aspectLevel), left, y, TEXT, false);
        y += 12;
        graphics.text(font, String.format(Locale.ROOT, "Mastery %d/%d", m, SpellProficiencyCurve.MAX_LEVEL), left, y, DIM, false);
        y += 12;
        for (String line : wrap(SpellIds.description(spellId), width / 2 - 40)) {
            graphics.text(font, line, left, y, DIM, false);
            y += 10;
        }
        y += 8;
        List<SpellAspectDefinitions.Corner> corners = SpellAspectDefinitions.corners(spellId);
        int tier = SpellCasting.grantingTier(player(), spellId);
        for (int i = 0; i <= aspectLevel && i < corners.size(); i++) {
            SpellAspectDefinitions.Corner corner = corners.get(i);
            String base = SpellAspectBaseText.baseFor(spellId, i, m, tier);
            graphics.text(font, corner.label() + ": " + base, left, y, TEXT, false);
            if (aspectLevel > 0) {
                double bonus = weights.get(i) * corner.value(aspectLevel, m);
                if (SpellIds.CHAIN_LIGHTNING.equals(spellId) && i == SpellAspectDefinitions.CL_BOUNCES) {
                    bonus = Math.round(bonus); // the spell rounds bounces to whole numbers
                }
                String bonusText = String.format(Locale.ROOT, "(+%s%s)", trim(bonus),
                        corner.unit().isEmpty() ? "" : (corner.unit().equals("%") ? "%" : " " + corner.unit()));
                graphics.text(font, bonusText, left + font.width(corner.label() + ": " + base) + 4, y, BONUS, false);
            }
            y += 12;
        }
        y += 6;
        if (aspectLevel > 0) {
            graphics.text(font, saveCostText(entry), left, y, DIM, false);
            y += 12;
        }
        if (SpellAspectDefinitions.hasNextAspect(spellId, aspectLevel)) {
            String next = corners.get(aspectLevel + 1).label();
            graphics.text(font, m >= SpellProficiencyCurve.MAX_LEVEL
                    ? "Ready: unlocking adds \"" + next + "\" and resets mastery to 0."
                    : "Reach mastery " + SpellProficiencyCurve.MAX_LEVEL + " to unlock the next Aspect.", left, y, DIM, false);
        }
        if (aspectLevel > 0) {
            drawControl(graphics, corners);
        } else {
            graphics.text(font, "No Aspects unlocked yet.", width / 2 + 20, height / 2, DIM, false);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private String saveCostText(SpellAspects.Entry entry) {
        long wait = AspectSaveCost.remainingCooldownMillis(aspectLevel, entry.lastSaveMillis(), System.currentTimeMillis());
        int gold = AspectSaveCost.goldNuggets(aspectLevel);
        StringBuilder sb = new StringBuilder("Save cost: ");
        if (!AspectSaveCost.hasCooldown(aspectLevel)) {
            sb.append("free");
        } else {
            sb.append("1 hour cooldown");
            if (gold > 0) {
                sb.append(" + ").append(gold).append(" gold nuggets");
            }
            if (wait > 0) {
                sb.append(" (ready in ").append((wait + 59_999) / 60_000).append(" min)");
            }
        }
        return sb.toString();
    }

    private void drawControl(GuiGraphicsExtractor graphics, List<SpellAspectDefinitions.Corner> corners) {
        int count = aspectLevel + 1;
        double[][] c = AspectMixMath.corners(count);
        for (int i = 0; i < count; i++) {
            if (count == 2 && i == 1) {
                break;
            }
            int[] a = toScreen(c[i][0], c[i][1]);
            int[] b = toScreen(c[(i + 1) % count][0], c[(i + 1) % count][1]);
            drawLine(graphics, a[0], a[1], b[0], b[1]);
        }
        for (int i = 0; i < count; i++) {
            int[] p = toScreen(c[i][0], c[i][1]);
            String label = corners.get(i).label();
            int lx = p[0] - font.width(label) / 2;
            int ly = p[1] + (c[i][1] < -0.5 ? -14 : 6);
            if (count == 2) {
                ly = p[1] + 8;
            }
            graphics.fill(p[0] - 2, p[1] - 2, p[0] + 3, p[1] + 3, LINE);
            graphics.text(font, label, lx, ly, TEXT, false);
        }
        double[] dot = AspectMixMath.pointFor(weights);
        int[] d = toScreen(dot[0], dot[1]);
        graphics.fill(d[0] - 3, d[1] - 3, d[0] + 4, d[1] + 4, DOT);
    }

    private static void drawLine(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int s = 0; s <= steps; s++) {
            int x = x0 + (x1 - x0) * s / Math.max(1, steps);
            int y = y0 + (y1 - y0) * s / Math.max(1, steps);
            graphics.fill(x, y, x + 1, y + 1, LINE);
        }
    }

    private List<String> wrap(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (font.width(candidate) > maxWidth && !line.isEmpty()) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    private static String trim(double v) {
        return Math.abs(v - Math.round(v)) < 0.05 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
