package com.colorfloor;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public class ColorFloorManager {
    private static final BlockState AIR_STATE = Blocks.AIR.getDefaultState();
    private static final Set<Heightmap.Type> HEIGHTMAP_TYPES = EnumSet.of(
            Heightmap.Type.MOTION_BLOCKING,
            Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Type.OCEAN_FLOOR,
            Heightmap.Type.WORLD_SURFACE
    );

    public enum Phase {
        WAITING,
        WARNING,
        DISAPPEARED
    }

    private static final class SectionSnapshot {
        final int sectionIndex;
        final PalettedContainer<BlockState> original;
        final long[] clearedMask; // 4096 bits = 64 longs (512 bytes)

        SectionSnapshot(int sectionIndex, PalettedContainer<BlockState> original, long[] clearedMask) {
            this.sectionIndex = sectionIndex;
            this.original = original;
            this.clearedMask = clearedMask;
        }
    }

    private static final class ChunkYRange {
        int minY;
        int maxY;

        ChunkYRange(int minY, int maxY) {
            this.minY = minY;
            this.maxY = maxY;
        }

        void expand(int otherMinY, int otherMaxY) {
            if (otherMinY < this.minY) {
                this.minY = otherMinY;
            }
            if (otherMaxY > this.maxY) {
                this.maxY = otherMaxY;
            }
        }
    }

    private record SavedPlayerPos(RegistryKey<World> worldKey, double x, double y, double z) {}

    private final Logger logger;
    private final Random random = new Random();
    private ColorFloorConfig config;

    private Phase phase = Phase.WAITING;
    private int phaseTicksRemaining;
    private ColorType activeColor = null;
    private int lightGeneration = 0;

    // Compact per-chunk-section snapshots (PalettedContainer + 512-byte bitmask) for low memory at render distance
    private final Map<RegistryKey<World>, Map<Long, List<SectionSnapshot>>> savedChunks = new HashMap<>();
    private final Map<UUID, SavedPlayerPos> roundStartPositions = new HashMap<>();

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
        this.activeColor = pickColor(server, eligible);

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
        if (!this.savedChunks.isEmpty()) {
            restoreAllBlocks(server, true);
        }

        int min = this.config.minDisappearSeconds;
        int max = this.config.maxDisappearSeconds;
        int durationSeconds = (min >= max) ? min : min + this.random.nextInt(max - min + 1);

        this.phase = Phase.DISAPPEARED;
        this.phaseTicksRemaining = durationSeconds * 20;
        this.lightGeneration++;
        int currentGen = this.lightGeneration;
        this.roundStartPositions.clear();
        for (ServerPlayerEntity player : eligible) {
            this.roundStartPositions.put(player.getUuid(), new SavedPlayerPos(
                    player.getServerWorld().getRegistryKey(),
                    player.getX(),
                    player.getY(),
                    player.getZ()
            ));
        }

        int hRadius = this.config.getEffectiveHorizontalRadius(server);
        int chunkRadius = (hRadius + 15) >> 4;
        int chunkRadiusSq = chunkRadius * chunkRadius;
        int upRadius = this.config.verticalUpRadius;
        int downRadius = this.config.verticalDownRadius;

        // Deduplicate chunks across all eligible players per dimension
        Map<RegistryKey<World>, Map<Long, ChunkYRange>> chunksByWorld = new HashMap<>();
        for (ServerPlayerEntity player : eligible) {
            ServerWorld world = player.getServerWorld();
            RegistryKey<World> worldKey = world.getRegistryKey();
            Map<Long, ChunkYRange> worldChunks = chunksByWorld.computeIfAbsent(worldKey, k -> new HashMap<>());

            int pcx = player.getChunkPos().x;
            int pcz = player.getChunkPos().z;
            int py = player.getBlockY();

            int minY = this.config.disappearDownToBedrock
                    ? world.getBottomY()
                    : Math.max(world.getBottomY(), py - downRadius);
            int maxY = Math.min(world.getTopY() - 1, py + upRadius);
            if (minY > maxY) {
                continue;
            }

            for (int dcx = -chunkRadius; dcx <= chunkRadius; dcx++) {
                int dcxSq = dcx * dcx;
                for (int dcz = -chunkRadius; dcz <= chunkRadius; dcz++) {
                    if (dcxSq + dcz * dcz > chunkRadiusSq) {
                        continue;
                    }
                    long chunkKey = ChunkPos.toLong(pcx + dcx, pcz + dcz);
                    ChunkYRange existing = worldChunks.get(chunkKey);
                    if (existing == null) {
                        worldChunks.put(chunkKey, new ChunkYRange(minY, maxY));
                    } else {
                        existing.expand(minY, maxY);
                    }
                }
            }
        }

        BlockPos.Mutable mutable = new BlockPos.Mutable();
        boolean protectBedrock = this.config.protectBedrockAndPortals;
        boolean protectBE = this.config.protectBlockEntities;
        ColorType targetColor = this.activeColor;

        int totalClearedBlocks = 0;
        int totalModifiedChunks = 0;

        for (Map.Entry<RegistryKey<World>, Map<Long, ChunkYRange>> worldEntry : chunksByWorld.entrySet()) {
            ServerWorld world = server.getWorld(worldEntry.getKey());
            if (world == null) {
                continue;
            }
            Map<Long, List<SectionSnapshot>> worldSaved = this.savedChunks.computeIfAbsent(worldEntry.getKey(), k -> new HashMap<>());

            for (Map.Entry<Long, ChunkYRange> chunkEntry : worldEntry.getValue().entrySet()) {
                long chunkKey = chunkEntry.getKey();
                int cx = ChunkPos.getPackedX(chunkKey);
                int cz = ChunkPos.getPackedZ(chunkKey);

                WorldChunk chunk = world.getChunkManager().getWorldChunk(cx, cz);
                if (chunk == null) {
                    continue;
                }

                ChunkYRange range = chunkEntry.getValue();
                int clearedInChunk = clearChunk(world, chunk, range.minY, range.maxY, targetColor,
                        protectBedrock, protectBE, mutable, worldSaved, chunkKey);

                if (clearedInChunk > 0) {
                    totalClearedBlocks += clearedInChunk;
                    totalModifiedChunks++;
                    Heightmap.populateHeightmaps(chunk, HEIGHTMAP_TYPES);
                    chunk.setNeedsSaving(true);
                    sendChunkToWatchers(world, chunk);
                    relightAndSyncChunk(server, world, chunk, currentGen);
                }
            }
        }

        if (totalClearedBlocks > 0) {
            this.logger.info("Cleared {} blocks across {} chunks (radius {} blocks).",
                    totalClearedBlocks, totalModifiedChunks, hRadius);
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

    private int clearChunk(
            ServerWorld world,
            WorldChunk chunk,
            int minY,
            int maxY,
            ColorType targetColor,
            boolean protectBedrock,
            boolean protectBE,
            BlockPos.Mutable mutable,
            Map<Long, List<SectionSnapshot>> worldSaved,
            long chunkKey
    ) {
        ChunkSection[] sections = chunk.getSectionArray();
        int minSectionY = ChunkSectionPos.getSectionCoord(minY);
        int maxSectionY = ChunkSectionPos.getSectionCoord(maxY);
        int baseX = chunk.getPos().getStartX();
        int baseZ = chunk.getPos().getStartZ();

        List<SectionSnapshot> snapshots = null;
        int clearedCount = 0;

        for (int sectionY = minSectionY; sectionY <= maxSectionY; sectionY++) {
            int sectionIndex = world.sectionCoordToIndex(sectionY);
            if (sectionIndex < 0 || sectionIndex >= sections.length) {
                continue;
            }
            ChunkSection section = sections[sectionIndex];
            if (section == null || section.isEmpty()) {
                continue;
            }

            int sectionBaseY = sectionY << 4;
            int localMinY = Math.max(0, minY - sectionBaseY);
            int localMaxY = Math.min(15, maxY - sectionBaseY);

            PalettedContainer<BlockState> originalCopy = null;
            long[] clearedMask = null;

            for (int ly = localMinY; ly <= localMaxY; ly++) {
                int wy = sectionBaseY + ly;
                int yOffset = ly << 8;
                for (int lz = 0; lz < 16; lz++) {
                    int wz = baseZ + lz;
                    int yzOffset = yOffset | (lz << 4);
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState state = section.getBlockState(lx, ly, lz);
                        if (state.isAir()) {
                            continue;
                        }
                        if (protectBedrock && isProtectedBlock(state)) {
                            continue;
                        }

                        int wx = baseX + lx;
                        mutable.set(wx, wy, wz);

                        if (protectBE && state.hasBlockEntity() && chunk.getBlockEntity(mutable) != null) {
                            continue;
                        }
                        if (ColorMatcher.matches(world, mutable, state, targetColor)) {
                            continue;
                        }

                        if (originalCopy == null) {
                            originalCopy = section.getBlockStateContainer().copy();
                            clearedMask = new long[64];
                        }

                        int idx = yzOffset | lx;
                        clearedMask[idx >>> 6] |= (1L << (idx & 63));
                        section.setBlockState(lx, ly, lz, AIR_STATE, false);
                        clearedCount++;
                    }
                }
            }

            if (originalCopy != null) {
                if (snapshots == null) {
                    snapshots = new ArrayList<>();
                }
                snapshots.add(new SectionSnapshot(sectionIndex, originalCopy, clearedMask));
            }
        }

        if (snapshots != null) {
            worldSaved.put(chunkKey, snapshots);
        }
        return clearedCount;
    }

    private void finishRound(MinecraftServer server) {
        Map<UUID, SavedPlayerPos> teleportTargets = new HashMap<>(this.roundStartPositions);
        restoreAllBlocks(server, true);
        this.roundStartPositions.clear();
        this.activeColor = null;
        this.phase = Phase.WAITING;
        this.phaseTicksRemaining = rollNextIntervalTicks();

           Text restored = Text.literal("Blocks restored!")
                .setStyle(Style.EMPTY.withColor(0x77FF77));
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            SavedPlayerPos saved = teleportTargets.get(player.getUuid());
            if (saved != null && player.isAlive()
                    && player.getServerWorld().getRegistryKey().equals(saved.worldKey())) {
                ServerWorld world = player.getServerWorld();
                BlockPos currentPos = player.getBlockPos();
                BlockPos savedPos = BlockPos.ofFloored(saved.x(), saved.y(), saved.z());
                boolean startedOnSurface = world.isSkyVisible(savedPos);
                boolean endedInCave = !world.isSkyVisible(currentPos) && player.getY() < saved.y() - 3.0;

                if (startedOnSurface && endedInCave) {
                    player.fallDistance = 0.0f;
                    player.requestTeleport(saved.x(), saved.y(), saved.z());
                }
            }
            nudgeOutOfSolidBlocks(player);
            player.networkHandler.sendPacket(new OverlayMessageS2CPacket(restored));
            playSound(player, SoundEvents.ENTITY_PLAYER_LEVELUP, 0.5f, 1.3f);
        }
        syncCountdown(server);
    }


    public int restoreAllBlocks(MinecraftServer server) {
        return restoreAllBlocks(server, true);
    }

    public int restoreAllBlocks(MinecraftServer server, boolean sendPackets) {
        int restoredCount = 0;
        int restoredChunks = 0;
        this.lightGeneration++;
        int currentGen = this.lightGeneration;

        for (Map.Entry<RegistryKey<World>, Map<Long, List<SectionSnapshot>>> dimEntry : this.savedChunks.entrySet()) {
            ServerWorld world = server.getWorld(dimEntry.getKey());
            if (world == null) {
                continue;
            }

            for (Map.Entry<Long, List<SectionSnapshot>> chunkEntry : dimEntry.getValue().entrySet()) {
                long chunkKey = chunkEntry.getKey();
                int cx = ChunkPos.getPackedX(chunkKey);
                int cz = ChunkPos.getPackedZ(chunkKey);

                WorldChunk chunk = world.getChunk(cx, cz);
                ChunkSection[] sections = chunk.getSectionArray();
                int restoredInChunk = 0;

                for (SectionSnapshot snapshot : chunkEntry.getValue()) {
                    if (snapshot.sectionIndex < 0 || snapshot.sectionIndex >= sections.length) {
                        continue;
                    }
                    ChunkSection section = sections[snapshot.sectionIndex];
                    if (section == null) {
                        continue;
                    }

                    for (int wordIndex = 0; wordIndex < 64; wordIndex++) {
                        long word = snapshot.clearedMask[wordIndex];
                        while (word != 0L) {
                            int bit = Long.numberOfTrailingZeros(word);
                            int idx = (wordIndex << 6) | bit;
                            int lx = idx & 15;
                            int lz = (idx >>> 4) & 15;
                            int ly = (idx >>> 8) & 15;

                            BlockState originalState = snapshot.original.get(lx, ly, lz);
                            section.setBlockState(lx, ly, lz, originalState, false);
                            restoredInChunk++;
                            word &= word - 1;
                        }
                    }
                }

                if (restoredInChunk > 0) {
                    restoredCount += restoredInChunk;
                    restoredChunks++;
                    Heightmap.populateHeightmaps(chunk, HEIGHTMAP_TYPES);
                    chunk.setNeedsSaving(true);
                    if (sendPackets) {
                        sendChunkToWatchers(world, chunk);
                        relightAndSyncChunk(server, world, chunk, currentGen);
                    }
                }
            }
        }

        this.savedChunks.clear();
        if (this.phase == Phase.DISAPPEARED) {
            this.phase = Phase.WAITING;
            this.phaseTicksRemaining = rollNextIntervalTicks();
            this.activeColor = null;
        }
        if (restoredCount > 0) {
            this.logger.info("Restored {} blocks across {} chunks.", restoredCount, restoredChunks);
        }
        if (sendPackets) {
            syncCountdown(server);
        }
        return restoredCount;
    }

    private void sendChunkToWatchers(ServerWorld world, WorldChunk chunk) {
        List<ServerPlayerEntity> watchers = world.getChunkManager().chunkLoadingManager
                .getPlayersWatchingChunk(chunk.getPos(), false);
        if (watchers.isEmpty()) {
            return;
        }
        ChunkDataS2CPacket packet = new ChunkDataS2CPacket(chunk, world.getLightingProvider(), null, null);
        for (ServerPlayerEntity player : watchers) {
            player.networkHandler.sendPacket(packet);
        }
    }

    private void relightAndSyncChunk(MinecraftServer server, ServerWorld world, WorldChunk chunk, int gen) {
        ChunkPos chunkPos = chunk.getPos();
        ServerLightingProvider lighting = world.getChunkManager().getLightingProvider();
        ChunkSection[] sections = chunk.getSectionArray();
        int bottomSectionY = world.getBottomSectionCoord();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            lighting.setSectionStatus(ChunkSectionPos.from(chunkPos, bottomSectionY + i), section == null || section.isEmpty());
        }
        chunk.setLightOn(false);
        lighting.light(chunk, false).thenRun(() -> server.execute(() -> {
            if (this.lightGeneration != gen) {
                return;
            }
            sendLightUpdateToWatchers(world, chunkPos);
        }));
    }

    private void sendLightUpdateToWatchers(ServerWorld world, ChunkPos chunkPos) {
        List<ServerPlayerEntity> watchers = world.getChunkManager().chunkLoadingManager
                .getPlayersWatchingChunk(chunkPos, false);
        if (watchers.isEmpty()) {
            return;
        }
        LightUpdateS2CPacket packet = new LightUpdateS2CPacket(chunkPos, world.getLightingProvider(), null, null);
        for (ServerPlayerEntity player : watchers) {
            player.networkHandler.sendPacket(packet);
        }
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

    private ColorType pickColor(MinecraftServer server, List<ServerPlayerEntity> eligible) {
        Set<ColorType> allowed = this.config.getEnabledColorSet();
        if (allowed.isEmpty()) {
            allowed = EnumSet.allOf(ColorType.class);
        }

        if (this.config.onlyPickNearbyColors) {
            EnumSet<ColorType> nearby = EnumSet.noneOf(ColorType.class);
            int scanRadius = Math.min(this.config.getEffectiveHorizontalRadius(server), 16);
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
