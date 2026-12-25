package com.colorfloor;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.SimpleChannel;

public final class ColorFloorNetwork {
    private static final int PROTOCOL_VERSION = 1;
    public static final SimpleChannel CHANNEL = ChannelBuilder
            .named(ResourceLocation.fromNamespaceAndPath(ColorFloorMod.MOD_ID, "main"))
            .networkProtocolVersion(PROTOCOL_VERSION)
            .clientAcceptedVersions(Channel.VersionTest.exact(PROTOCOL_VERSION).or(Channel.VersionTest.ACCEPT_MISSING))
            .serverAcceptedVersions(Channel.VersionTest.exact(PROTOCOL_VERSION).or(Channel.VersionTest.ACCEPT_MISSING))
            .simpleChannel();

    private static int packetId = 0;

    private ColorFloorNetwork() {
    }

    public static void register() {
        CHANNEL.messageBuilder(CountdownPayload.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CountdownPayload::encode)
                .decoder(CountdownPayload::decode)
                .consumerMainThread(ColorFloorNetwork::handleCountdown)
                .add();
    }

    private static void handleCountdown(CountdownPayload payload, CustomPayloadEvent.Context ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ColorFloorClient.updateHud(payload));
        ctx.setPacketHandled(true);
    }

    public static void sendTo(ServerPlayer player, CountdownPayload payload) {
        if (CHANNEL.isRemotePresent(player.connection.getConnection())) {
            CHANNEL.send(payload, PacketDistributor.PLAYER.with(player));
        }
    }
}
