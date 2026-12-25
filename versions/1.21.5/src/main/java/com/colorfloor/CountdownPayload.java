package com.colorfloor;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record CountdownPayload(
        boolean visible,
        int secondsRemaining,
        int phaseId,
        String colorName,
        int colorRgb
) implements CustomPayload {
    public static final int PHASE_WAITING = 0;
    public static final int PHASE_WARNING = 1;
    public static final int PHASE_DISAPPEARED = 2;

    public static final CustomPayload.Id<CountdownPayload> ID =
            new CustomPayload.Id<>(Identifier.of(ColorFloorMod.MOD_ID, "countdown"));

    public static final PacketCodec<RegistryByteBuf, CountdownPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.BOOLEAN, CountdownPayload::visible,
            PacketCodecs.VAR_INT, CountdownPayload::secondsRemaining,
            PacketCodecs.VAR_INT, CountdownPayload::phaseId,
            PacketCodecs.STRING, CountdownPayload::colorName,
            PacketCodecs.VAR_INT, CountdownPayload::colorRgb,
            CountdownPayload::new
    );

    public static final CountdownPayload HIDDEN =
            new CountdownPayload(false, 0, PHASE_WAITING, "", 0xFFFFFF);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
