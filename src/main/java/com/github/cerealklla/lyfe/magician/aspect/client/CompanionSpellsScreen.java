package com.github.cerealklla.lyfe.magician.aspect.client;

import com.github.cerealklla.lyfe.magician.SpellCasting;
import com.github.cerealklla.lyfe.magician.SpellIds;
import com.github.cerealklla.lyfe.magician.SpellProficiencyCurve;
import com.github.cerealklla.lyfe.registration.ModAttachments;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

/**
 * A summoned Companion's or Allay's "spells tab" (design doc Section 30.3: "when the player is in the UI
 * for the Companion there would be a spells tab where the player could then mix the Aspects as they do
 * their own"). One button per spell -- name with "+N" and the Companion's own mastery -- opening the
 * same mixing page the player uses, aimed at this Companion. Needs the Companion summoned (the data
 * lives on the live entity).
 */
public final class CompanionSpellsScreen extends Screen {

    private final Screen parent;
    private final int entityId;

    public CompanionSpellsScreen(Screen parent, int entityId) {
        super(Component.literal("Companion Spells"));
        this.parent = parent;
        this.entityId = entityId;
    }

    private LivingEntity companion() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getEntity(entityId) instanceof LivingEntity living ? living : null;
    }

    @Override
    protected void init() {
        LivingEntity companion = companion();
        int y = 50;
        if (companion != null) {
            var aspects = companion.getData(ModAttachments.SPELL_ASPECTS);
            for (Identifier spellId : SpellIds.ALL) {
                String label = SpellIds.displayName(spellId, aspects.level(spellId)) + " -- mastery "
                        + SpellCasting.proficiencyLevel(companion, spellId) + "/" + SpellProficiencyCurve.MAX_LEVEL;
                addRenderableWidget(Button.builder(Component.literal(label),
                        b -> Minecraft.getInstance().setScreen(new SpellAspectScreen(this, spellId, entityId)))
                        .bounds(width / 2 - 120, y, 240, 20).build());
                y += 24;
            }
        }
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(width / 2 - 50, y + 10, 100, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xC0101018);
        String header = companion() == null ? "Summon this companion to see its spells." : companion().getName().getString() + " -- Spells";
        graphics.text(font, header, width / 2 - font.width(header) / 2, 25, 0xFFE0E0E0, false);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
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
