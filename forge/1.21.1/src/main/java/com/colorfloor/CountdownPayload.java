package com.colorfloor;

import net.minecraft.network.FriendlyByteBuf;

public record CountdownPayload(
        boolean visible,
        int secondsRemaining,
        int phaseId,
        String colorName,
        int colorRgb
) {
    public static final int PHASE_WAITING = 0;
    public static final int PHASE_WARNING = 1;
    public static final int PHASE_DISAPPEARED = 2;

    public static final CountdownPayload HIDDEN =
            new CountdownPayload(false, 0, PHASE_WAITING, "", 0xFFFFFF);

    public static void encode(CountdownPayload payload, FriendlyByteBuf buf) {
        buf.writeBoolean(payload.visible());
        buf.writeVarInt(payload.secondsRemaining());
        buf.writeVarInt(payload.phaseId());
        buf.writeUtf(payload.colorName());
        buf.writeVarInt(payload.colorRgb());
    }

    public static CountdownPayload decode(FriendlyByteBuf buf) {
        return new CountdownPayload(
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readUtf(),
                buf.readVarInt()
        );
    }
}
