package com.colorfloor;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record CountdownPayload(
        boolean visible,
        int secondsRemaining,
        int phaseId,
        String colorName,
        int colorRgb
) implements CustomPacketPayload {
    public static final int PHASE_WAITING = 0;
    public static final int PHASE_WARNING = 1;
    public static final int PHASE_DISAPPEARED = 2;

    public static final CustomPacketPayload.Type<CountdownPayload> ID =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ColorFloorMod.MOD_ID, "countdown"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CountdownPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, CountdownPayload::visible,
            ByteBufCodecs.VAR_INT, CountdownPayload::secondsRemaining,
            ByteBufCodecs.VAR_INT, CountdownPayload::phaseId,
            ByteBufCodecs.STRING_UTF8, CountdownPayload::colorName,
            ByteBufCodecs.VAR_INT, CountdownPayload::colorRgb,
            CountdownPayload::new
    );

    public static final CountdownPayload HIDDEN =
            new CountdownPayload(false, 0, PHASE_WAITING, "", 0xFFFFFF);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
