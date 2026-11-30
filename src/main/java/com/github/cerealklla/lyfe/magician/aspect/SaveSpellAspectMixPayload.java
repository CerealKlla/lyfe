package com.github.cerealklla.lyfe.magician.aspect;

import java.util.List;

import io.netty.buffer.ByteBuf;

import com.github.cerealklla.lyfe.LyfeMod;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: "Save" on the Spell Aspects mixing screen (design doc 30.2). {@code targetEntityId} -1 = the player's own spells, else an owned summoned Companion/Allay. Validated by {@link SpellAspectService#saveMix}. */
public record SaveSpellAspectMixPayload(int targetEntityId, Identifier spellId, List<Double> weights) implements CustomPacketPayload {

    public static final Type<SaveSpellAspectMixPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "save_spell_aspect_mix"));

    public static final StreamCodec<ByteBuf, SaveSpellAspectMixPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SaveSpellAspectMixPayload::targetEntityId,
            Identifier.STREAM_CODEC, SaveSpellAspectMixPayload::spellId,
            ByteBufCodecs.DOUBLE.apply(ByteBufCodecs.list(16)), SaveSpellAspectMixPayload::weights,
            SaveSpellAspectMixPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
