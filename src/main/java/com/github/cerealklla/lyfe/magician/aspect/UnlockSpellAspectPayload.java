package com.github.cerealklla.lyfe.magician.aspect;

import io.netty.buffer.ByteBuf;

import com.github.cerealklla.lyfe.LyfeMod;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: "Reset mastery to zero by unlocking an additional Aspect" (design doc 30). Validated by {@link SpellAspectService#unlockNext}. */
public record UnlockSpellAspectPayload(int targetEntityId, Identifier spellId) implements CustomPacketPayload {

    public static final Type<UnlockSpellAspectPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(LyfeMod.MODID, "unlock_spell_aspect"));

    public static final StreamCodec<ByteBuf, UnlockSpellAspectPayload> STREAM_CODEC = StreamCodec.composite(
            net.minecraft.network.codec.ByteBufCodecs.VAR_INT, UnlockSpellAspectPayload::targetEntityId,
            Identifier.STREAM_CODEC, UnlockSpellAspectPayload::spellId,
            UnlockSpellAspectPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
