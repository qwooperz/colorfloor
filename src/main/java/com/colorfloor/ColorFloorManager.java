package com.colorfloor;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public class ColorFloorManager {
    private static final int SILENT_SET_FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE | Block.SKIP_DROPS;

    public enum Phase {
        WAITING,
        WARNING,
        DISAPPEARED
    }

    private final Logger logger;
    private final Random random = new Random();
    private ColorFloorConfig config;

    private Phase phase = Phase.WAITING;
    private int phaseTicksRemaining;
    private ColorType activeColor = null;

    // Stores disappeared blocks per dimension so worlds restore accurately
    private final Map<RegistryKey<World>, Map<BlockPos, BlockState>> savedBlocks = new HashMap<>();
    private final Map<UUID, Integer> unsafeTicksByPlayer = new HashMap<>();
    private final Set<UUID> roundParticipants = new HashSet<>();

    public ColorFloorManager(ColorFloorConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
        this.phaseTicksRemaining = rollNextIntervalTicks();
    }

    public void setConfig(ColorFloorConfig config, MinecraftServer server) {
        this.config = config;
        if (this.phase == Phase.WAITING) {
            if (!config.randomInterval && this.phaseTicksRemaining > config.intervalSeconds * 20) {
                this.phaseTicksRemaining = config.intervalSeconds * 20;
            } else if (config.randomInterval && this.phaseTicksRemaining > config.maxRandomIntervalSeconds * 20) {
                this.phaseTicksRemaining = rollNextIntervalTicks();
            }
        }
        if (server != null) {
            syncCountdown(server);
        }
    }

    public void resetWaitingTimer(MinecraftServer server) {
        if (this.phase == Phase.WAITING) {
            this.phaseTicksRemaining = rollNextIntervalTicks();
        }
        if (server != null) {
            syncCountdown(server);
        }
    }

    private int rollNextIntervalTicks() {
        if (this.config.randomInterval) {
            int min = this.config.minRandomIntervalSeconds;
            int max = this.config.maxRandomIntervalSeconds;
            int seconds = (min >= max) ? min : min + this.random.nextInt(max - min + 1);
            return seconds * 20;
        }
        return this.config.intervalSeconds * 20;
    }

    public ColorFloorConfig getConfig() {
        return this.config;
    }

    public Phase getPhase() {
        return this.phase;
    }

    public int getSecondsRemaining() {
        return Math.max(0, (this.phaseTicksRemaining + 19) / 20);
    }

    public ColorType getActiveColor() {
        return this.activeColor;
    }

    public void tick(MinecraftServer server) {
        if (this.phase == Phase.WAITING) {
            List<ServerPlayerEntity> eligible = getEligiblePlayers(server);
            if (!this.config.enabled || eligible.isEmpty()) {
                if (server.getTicks() % 20 == 0) {
                    syncCountdown(server);
                }
                return;
            }

            this.phaseTicksRemaining--;
            if (this.phaseTicksRemaining <= 0) {
                startNewRound(server, eligible);
            } else if (this.phaseTicksRemaining % 20 == 0) {
                syncCountdown(server);
            }
            return;
        }

        if (this.phase == Phase.WARNING) {
            List<ServerPlayerEntity> eligible = getEligiblePlayers(server);
            this.phaseTicksRemaining--;

            if (this.phaseTicksRemaining > 0 && this.phaseTicksRemaining % 20 == 0) {
                int secs = this.phaseTicksRemaining / 20;
                float pitch = 1.0f + (1.0f - Math.min(1.0f, secs / Math.max(1.0f, this.config.warningSeconds))) * 0.8f;
                Text warningText = Text.literal("Stand on " + this.activeColor.getDisplayName() + "! Blocks vanish in " + secs + "s...")
                        .setStyle(Style.EMPTY.withColor(this.activeColor.getTextRgb()));
                for (ServerPlayerEntity player : eligible) {
                    player.networkHandler.sendPacket(new OverlayMessageS2CPacket(warningText));
                    playSound(player, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, pitch);
                }
                syncCountdown(server);
            }

            if (this.phaseTicksRemaining <= 0) {
                triggerDisappear(server, eligible);
            }
            return;
        }

        if (this.phase == Phase.DISAPPEARED) {
            List<ServerPlayerEntity> eligible = getEligiblePlayers(server);

            if (this.config.forceKillIfNotOnColor && this.activeColor != null) {
                checkUnsafePlayers(eligible, this.activeColor);
            }

            this.phaseTicksRemaining--;
            if (this.phaseTicksRemaining > 0 && this.phaseTicksRemaining % 20 == 0) {
                int secs = this.phaseTicksRemaining / 20;
                Text actionbar = Text.literal("Blocks return in " + secs + "s!")
                        .setStyle(Style.EMPTY.withColor(0xFFCC66));
                for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                    player.networkHandler.sendPacket(new OverlayMessageS2CPacket(actionbar));
                }
                syncCountdown(server);
            }

            if (this.phaseTicksRemaining <= 0) {
                finishRound(server);
            }
        }
    }

    public boolean triggerNow(MinecraftServer server) {
        if (this.phase != Phase.WAITING) {
            return false;
        }
        List<ServerPlayerEntity> eligible = getEligiblePlayers(server);
        if (eligible.isEmpty()) {
            return false;
        }
        startNewRound(server, eligible);
        return true;
    }

    public CountdownPayload buildCountdownPayload(MinecraftServer server) {
        if (!this.config.showCountdown) {
            return CountdownPayload.HIDDEN;
        }
        int secs = getSecondsRemaining();
        if (this.phase == Phase.WAITING) {
            if (!this.config.enabled || this.config.randomInterval || getEligiblePlayers(server).isEmpty()) {
                return CountdownPayload.HIDDEN;
            }
            return new CountdownPayload(true, secs, CountdownPayload.PHASE_WAITING, "", 0xFFFFFF);
        }
        if (this.phase == Phase.WARNING && this.activeColor != null) {
            return new CountdownPayload(true, secs, CountdownPayload.PHASE_WARNING,
                    this.activeColor.getDisplayName(), this.activeColor.getTextRgb());
        }
        if (this.phase == Phase.DISAPPEARED) {
            return new CountdownPayload(true, secs, CountdownPayload.PHASE_DISAPPEARED, "", 0xFFCC66);
        }
        return CountdownPayload.HIDDEN;
    }

    public void syncCountdown(MinecraftServer server) {
        CountdownPayload payload = buildCountdownPayload(server);
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (ServerPlayNetworking.canSend(player, CountdownPayload.ID)) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    public void sendCountdownTo(ServerPlayerEntity player, MinecraftServer server) {
        if (ServerPlayNetworking.canSend(player, CountdownPayload.ID)) {
            ServerPlayNetworking.send(player, buildCountdownPayload(server));
        }
    }

    private void startNewRound(MinecraftServer server, List<ServerPlayerEntity> eligible) {
        this.activeColor = pickColor(eligible);
        this.unsafeTicksByPlayer.clear();

        if (this.config.warningSeconds <= 0) {
            triggerDisappear(server, eligible);
            return;
        }

        this.phase = Phase.WARNING;
        this.phaseTicksRemaining = this.config.warningSeconds * 20;

        Text title = this.activeColor.getStyledTitle();
        Text subtitle = Text.literal("Stand on this color! (" + this.config.warningSeconds + "s)")
                .setStyle(Style.EMPTY.withColor(0xFFFFFF));

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(5, this.phaseTicksRemaining, 10));
            player.networkHandler.sendPacket(new SubtitleS2CPacket(subtitle));
            player.networkHandler.sendPacket(new TitleS2CPacket(title));
            playSound(player, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
        }
        syncCountdown(server);
    }

    private void triggerDisappear(MinecraftServer server, List<ServerPlayerEntity> eligible) {
        if (!this.savedBlocks.isEmpty()) {
            restoreAllBlocks(server);
        }

        int min = this.config.minDisappearSeconds;
        int max = this.config.maxDisappearSeconds;
        int durationSeconds = (min >= max) ? min : min + this.random.nextInt(max - min + 1);

        this.phase = Phase.DISAPPEARED;
        this.phaseTicksRemaining = durationSeconds * 20;
        this.unsafeTicksByPlayer.clear();
        this.roundParticipants.clear();
        for (ServerPlayerEntity player : eligible) {
            this.roundParticipants.add(player.getUuid());
        }

        BlockPos.Mutable mutable = new BlockPos.Mutable();
        int hRadius = this.config.horizontalRadius;
        int upRadius = this.config.verticalUpRadius;
        int downRadius = this.config.verticalDownRadius;

        for (ServerPlayerEntity player : eligible) {
            ServerWorld world = player.getServerWorld();
            RegistryKey<World> worldKey = world.getRegistryKey();
            Map<BlockPos, BlockState> worldSaved = this.savedBlocks.computeIfAbsent(worldKey, k -> new HashMap<>());

            int px = player.getBlockX();
            int py = player.getBlockY();
            int pz = player.getBlockZ();

            int minY = this.config.disappearDownToBedrock
                    ? world.getBottomY()
                    : Math.max(world.getBottomY(), py - downRadius);
            int maxY = Math.min(world.getTopY() - 1, py + upRadius);

            for (int x = px - hRadius; x <= px + hRadius; x++) {
                for (int z = pz - hRadius; z <= pz + hRadius; z++) {
                    if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
                        continue;
                    }
                    for (int y = minY; y <= maxY; y++) {
                        mutable.set(x, y, z);
                        if (worldSaved.containsKey(mutable)) {
                            continue;
                        }

                        BlockState state = world.getBlockState(mutable);
                        if (state.isAir()) {
                            continue;
                        }
                        if (this.config.protectBedrockAndPortals && isProtectedBlock(state)) {
                            continue;
                        }
                        if (this.config.protectBlockEntities && world.getBlockEntity(mutable) != null) {
                            continue;
                        }
                        if (ColorMatcher.matches(world, mutable, state, this.activeColor)) {
                            continue;
                        }

                        worldSaved.put(mutable.toImmutable(), state);
                        world.setBlockState(mutable, Blocks.AIR.getDefaultState(), SILENT_SET_FLAGS);
                    }
                }
            }
        }

        Text disappearTitle = this.activeColor.getStyledTitle();
        Text disappearSubtitle = Text.literal("Non-" + this.activeColor.getDisplayName() + " blocks vanished for " + durationSeconds + "s!")
                .setStyle(Style.EMPTY.withColor(0xFF7777));

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(0, 40, 15));
            player.networkHandler.sendPacket(new SubtitleS2CPacket(disappearSubtitle));
            player.networkHandler.sendPacket(new TitleS2CPacket(disappearTitle));
            playSound(player, SoundEvents.BLOCK_GLASS_BREAK, 1.0f, 0.8f);
        }
        syncCountdown(server);
    }

    private void checkUnsafePlayers(List<ServerPlayerEntity> eligible, ColorType target) {
        for (ServerPlayerEntity player : eligible) {
            UUID id = player.getUuid();
            if (!this.roundParticipants.contains(id) || !player.isAlive()) {
                this.unsafeTicksByPlayer.remove(id);
                continue;
            }

            if (isStandingOnColor(player, target)) {
                this.unsafeTicksByPlayer.put(id, 0);
            } else {
                int ticks = this.unsafeTicksByPlayer.getOrDefault(id, 0) + 1;
                if (ticks >= this.config.killDelayTicks) {
                    this.unsafeTicksByPlayer.remove(id);
                    this.roundParticipants.remove(id);
                    ServerWorld world = player.getServerWorld();
                    player.damage(world.getDamageSources().outOfWorld(), Float.MAX_VALUE);
                } else {
                    this.unsafeTicksByPlayer.put(id, ticks);
                }
            }
        }
    }

    private boolean isStandingOnColor(ServerPlayerEntity player, ColorType target) {
        ServerWorld world = player.getServerWorld();
        Box box = player.getBoundingBox();
        double eps = 0.02;

        double[] sampleX = {box.minX + eps, box.maxX - eps, (box.minX + box.maxX) * 0.5};
        double[] sampleZ = {box.minZ + eps, box.maxZ - eps, (box.minZ + box.maxZ) * 0.5};
        int[] sampleY = {
                MathHelper.floor(box.minY - 0.06),
                MathHelper.floor(box.minY + 0.02)
        };

        BlockPos.Mutable mutable = new BlockPos.Mutable();
        for (int y : sampleY) {
            for (double x : sampleX) {
                for (double z : sampleZ) {
                    mutable.set(MathHelper.floor(x), y, MathHelper.floor(z));
                    BlockState state = world.getBlockState(mutable);
                    if (!state.isAir() && ColorMatcher.matches(world, mutable, state, target)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void finishRound(MinecraftServer server) {
        restoreAllBlocks(server);
        this.unsafeTicksByPlayer.clear();
        this.roundParticipants.clear();
        this.activeColor = null;
        this.phase = Phase.WAITING;
        this.phaseTicksRemaining = rollNextIntervalTicks();

        Text restored = Text.literal("Blocks restored!")
                .setStyle(Style.EMPTY.withColor(0x77FF77));
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            nudgeOutOfSolidBlocks(player);
            player.networkHandler.sendPacket(new OverlayMessageS2CPacket(restored));
            playSound(player, SoundEvents.ENTITY_PLAYER_LEVELUP, 0.5f, 1.3f);
        }
        syncCountdown(server);
    }

    public int restoreAllBlocks(MinecraftServer server) {
        int restoredCount = 0;
        for (Map.Entry<RegistryKey<World>, Map<BlockPos, BlockState>> dimEntry : this.savedBlocks.entrySet()) {
            ServerWorld world = server.getWorld(dimEntry.getKey());
            if (world == null) {
                continue;
            }
            for (Map.Entry<BlockPos, BlockState> blockEntry : dimEntry.getValue().entrySet()) {
                BlockPos pos = blockEntry.getKey();
                world.setBlockState(pos, blockEntry.getValue(), SILENT_SET_FLAGS);
                restoredCount++;
            }
        }
        this.savedBlocks.clear();
        if (this.phase == Phase.DISAPPEARED) {
            this.phase = Phase.WAITING;
            this.phaseTicksRemaining = rollNextIntervalTicks();
            this.activeColor = null;
            this.unsafeTicksByPlayer.clear();
            this.roundParticipants.clear();
        }
        if (restoredCount > 0) {
            this.logger.info("Restored {} blocks.", restoredCount);
        }
        syncCountdown(server);
        return restoredCount;
    }

    private void nudgeOutOfSolidBlocks(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        BlockPos feet = player.getBlockPos();
        if (!isSolid(world, feet) && !isSolid(world, feet.up())) {
            return;
        }
        int maxDy = world.getTopY() - 2 - feet.getY();
        for (int dy = 1; dy <= maxDy; dy++) {
            BlockPos candidate = feet.up(dy);
            if (!isSolid(world, candidate) && !isSolid(world, candidate.up())) {
                player.requestTeleport(player.getX(), candidate.getY(), player.getZ());
                return;
            }
        }
    }

    private boolean isSolid(ServerWorld world, BlockPos pos) {
        return !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
    }

    private ColorType pickColor(List<ServerPlayerEntity> eligible) {
        Set<ColorType> allowed = this.config.getEnabledColorSet();
        if (allowed.isEmpty()) {
            allowed = EnumSet.allOf(ColorType.class);
        }

        if (this.config.onlyPickNearbyColors) {
            EnumSet<ColorType> nearby = EnumSet.noneOf(ColorType.class);
            int scanRadius = Math.min(this.config.horizontalRadius, 16);
            BlockPos.Mutable mutable = new BlockPos.Mutable();

            for (ServerPlayerEntity player : eligible) {
                ServerWorld world = player.getServerWorld();
                int px = player.getBlockX();
                int py = player.getBlockY();
                int pz = player.getBlockZ();
                int minY = Math.max(world.getBottomY(), py - 6);
                int maxY = Math.min(world.getTopY() - 1, py + 2);

                for (int x = px - scanRadius; x <= px + scanRadius; x += 2) {
                    for (int z = pz - scanRadius; z <= pz + scanRadius; z += 2) {
                        if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
                            continue;
                        }
                        for (int y = minY; y <= maxY; y++) {
                            mutable.set(x, y, z);
                            BlockState state = world.getBlockState(mutable);
                            if (state.isAir()) {
                                continue;
                            }
                            ColorType found = ColorMatcher.detectColor(world, mutable, state);
                            if (found != null && allowed.contains(found)) {
                                nearby.add(found);
                            }
                        }
                    }
                }
            }

            if (!nearby.isEmpty()) {
                List<ColorType> pool = new ArrayList<>(nearby);
                return pool.get(this.random.nextInt(pool.size()));
            }
        }

        List<ColorType> pool = new ArrayList<>(allowed);
        return pool.get(this.random.nextInt(pool.size()));
    }

    private List<ServerPlayerEntity> getEligiblePlayers(MinecraftServer server) {
        List<ServerPlayerEntity> result = new ArrayList<>();
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (!player.isAlive()) {
                continue;
            }
            if (!this.config.affectCreativeAndSpectator && (player.isCreative() || player.isSpectator())) {
                continue;
            }
            result.add(player);
        }
        return result;
    }

    private boolean isProtectedBlock(BlockState state) {
        return state.isOf(Blocks.BEDROCK)
                || state.isOf(Blocks.NETHER_PORTAL)
                || state.isOf(Blocks.END_PORTAL)
                || state.isOf(Blocks.END_PORTAL_FRAME)
                || state.isOf(Blocks.END_GATEWAY)
                || state.isOf(Blocks.COMMAND_BLOCK)
                || state.isOf(Blocks.CHAIN_COMMAND_BLOCK)
                || state.isOf(Blocks.REPEATING_COMMAND_BLOCK)
                || state.isOf(Blocks.BARRIER)
                || state.isOf(Blocks.STRUCTURE_BLOCK)
                || state.isOf(Blocks.JIGSAW);
    }

    private void playSound(ServerPlayerEntity player, SoundEvent sound, float volume, float pitch) {
        player.getServerWorld().playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                sound,
                SoundCategory.PLAYERS,
                volume,
                pitch
        );
    }
}
