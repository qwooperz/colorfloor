package com.colorfloor;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.function.Supplier;

public final class ColorFloorNetwork {
    private static final String PROTOCOL_VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ColorFloorMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            clientVersion -> PROTOCOL_VERSION.equals(clientVersion) || NetworkRegistry.ABSENT.equals(clientVersion),
            serverVersion -> PROTOCOL_VERSION.equals(serverVersion) || NetworkRegistry.ABSENT.equals(serverVersion)
    );

    private static int packetId = 0;

    private ColorFloorNetwork() {
    }

    public static void register() {
        CHANNEL.registerMessage(
                packetId++,
                CountdownPayload.class,
                CountdownPayload::encode,
                CountdownPayload::decode,
                ColorFloorNetwork::handleCountdown,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
    }

    private static void handleCountdown(CountdownPayload payload, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ColorFloorClient.updateHud(payload)));
        ctx.setPacketHandled(true);
    }

    public static void sendTo(ServerPlayer player, CountdownPayload payload) {
        if (CHANNEL.isRemotePresent(player.connection.connection)) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
        }
    }
}
