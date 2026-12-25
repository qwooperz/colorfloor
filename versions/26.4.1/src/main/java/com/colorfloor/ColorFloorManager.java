package com.colorfloor;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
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
    private static final BlockState AIR_STATE = Blocks.AIR.defaultBlockState();
    private static final Set<Heightmap.Types> HEIGHTMAP_TYPES = EnumSet.of(
            Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR,
            Heightmap.Types.WORLD_SURFACE
    );

    public enum Phase {
        WAITING,
        WARNING,
        DISAPPEARED
    }

    private static final class SectionSnapshot {
        final int sectionIndex;
        final PalettedContainer<BlockState> original;
        final long[] clearedMask;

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

    private final Logger logger;
    private final Random random = new Random();
    private ColorFloorConfig config;

    private Phase phase = Phase.WAITING;
    private int phaseTicksRemaining;
    private ColorType activeColor = null;

    private record SavedPlayerPos(ResourceKey<Level> worldKey, double x, double y, double z) {}

    private int lightGeneration = 0;
    private final Map<ResourceKey<Level>, Map<Long, List<SectionSnapshot>>> savedChunks = new HashMap<>();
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
            List<ServerPlayer> eligible = getEligiblePlayers(server);
            if (!this.config.enabled || eligible.isEmpty()) {
                if (server.getTickCount() % 20 == 0) {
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
            List<ServerPlayer> eligible = getEligiblePlayers(server);
            this.phaseTicksRemaining--;

            if (this.phaseTicksRemaining > 0 && this.phaseTicksRemaining % 20 == 0) {
                int secs = this.phaseTicksRemaining / 20;
                float pitch = 1.0f + (1.0f - Math.min(1.0f, secs / Math.max(1.0f, this.config.warningSeconds))) * 0.8f;
                Component warningText = Component.literal("Stand on " + this.activeColor.getDisplayName() + "! Blocks vanish in " + secs + "s...")
                        .setStyle(Style.EMPTY.withColor(this.activeColor.getTextRgb()));
                for (ServerPlayer player : eligible) {
                    player.connection.send(new ClientboundSetActionBarTextPacket(warningText));
                    playSound(player, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.7f, pitch);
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
                Component actionbar = Component.literal("Blocks return in " + secs + "s!")
                        .setStyle(Style.EMPTY.withColor(0xFFCC66));
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    player.connection.send(new ClientboundSetActionBarTextPacket(actionbar));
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
        List<ServerPlayer> eligible = getEligiblePlayers(server);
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
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (ServerPlayNetworking.canSend(player, CountdownPayload.ID)) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    public void sendCountdownTo(ServerPlayer player, MinecraftServer server) {
        if (ServerPlayNetworking.canSend(player, CountdownPayload.ID)) {
            ServerPlayNetworking.send(player, buildCountdownPayload(server));
        }
    }

    private void startNewRound(MinecraftServer server, List<ServerPlayer> eligible) {
        this.activeColor = pickColor(server, eligible);

        if (this.config.warningSeconds <= 0) {
            triggerDisappear(server, eligible);
            return;
        }

        this.phase = Phase.WARNING;
        this.phaseTicksRemaining = this.config.warningSeconds * 20;

        Component title = this.activeColor.getStyledTitle();
        Component subtitle = Component.literal("Stand on this color! (" + this.config.warningSeconds + "s)")
                .setStyle(Style.EMPTY.withColor(0xFFFFFF));

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(5, this.phaseTicksRemaining, 10));
            player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
            player.connection.send(new ClientboundSetTitleTextPacket(title));
            playSound(player, SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
        }
        syncCountdown(server);
    }

    private void triggerDisappear(MinecraftServer server, List<ServerPlayer> eligible) {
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
        for (ServerPlayer player : eligible) {
            this.roundStartPositions.put(player.getUUID(), new SavedPlayerPos(
                    player.level().dimension(),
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

        Map<ResourceKey<Level>, Map<Long, ChunkYRange>> chunksByWorld = new HashMap<>();
        for (ServerPlayer player : eligible) {
            ServerLevel world = player.level();
            ResourceKey<Level> worldKey = world.dimension();
            Map<Long, ChunkYRange> worldChunks = chunksByWorld.computeIfAbsent(worldKey, k -> new HashMap<>());

            int pcx = player.chunkPosition().x();
            int pcz = player.chunkPosition().z();
            int py = player.getBlockY();

            int minY = this.config.disappearDownToBedrock
                    ? world.getMinY()
                    : Math.max(world.getMinY(), py - downRadius);
            int maxY = Math.min(world.getMaxY(), py + upRadius);
            if (minY > maxY) {
                continue;
            }

            for (int dcx = -chunkRadius; dcx <= chunkRadius; dcx++) {
                int dcxSq = dcx * dcx;
                for (int dcz = -chunkRadius; dcz <= chunkRadius; dcz++) {
                    if (dcxSq + dcz * dcz > chunkRadiusSq) {
                        continue;
                    }
                    long chunkKey = ChunkPos.pack(pcx + dcx, pcz + dcz);
                    ChunkYRange existing = worldChunks.get(chunkKey);
                    if (existing == null) {
                        worldChunks.put(chunkKey, new ChunkYRange(minY, maxY));
                    } else {
                        existing.expand(minY, maxY);
                    }
                }
            }
        }

        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        boolean protectBedrock = this.config.protectBedrockAndPortals;
        boolean protectBE = this.config.protectBlockEntities;
        ColorType targetColor = this.activeColor;

        int totalClearedBlocks = 0;
        int totalModifiedChunks = 0;

        for (Map.Entry<ResourceKey<Level>, Map<Long, ChunkYRange>> worldEntry : chunksByWorld.entrySet()) {
            ServerLevel world = server.getLevel(worldEntry.getKey());
            if (world == null) {
                continue;
            }
            Map<Long, List<SectionSnapshot>> worldSaved = this.savedChunks.computeIfAbsent(worldEntry.getKey(), k -> new HashMap<>());

            for (Map.Entry<Long, ChunkYRange> chunkEntry : worldEntry.getValue().entrySet()) {
                long chunkKey = chunkEntry.getKey();
                int cx = ChunkPos.getX(chunkKey);
                int cz = ChunkPos.getZ(chunkKey);

                LevelChunk chunk = world.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }

                ChunkYRange range = chunkEntry.getValue();
                int clearedInChunk = clearChunk(world, chunk, range.minY, range.maxY, targetColor,
                        protectBedrock, protectBE, mutable, worldSaved, chunkKey);

                if (clearedInChunk > 0) {
                    totalClearedBlocks += clearedInChunk;
                    totalModifiedChunks++;
                    Heightmap.primeHeightmaps(chunk, HEIGHTMAP_TYPES);
                    chunk.markUnsaved();
                    sendChunkToWatchers(world, chunk);
                    relightAndSyncChunk(server, world, chunk, currentGen);
                }
            }
        }

        if (totalClearedBlocks > 0) {
            this.logger.info("Cleared {} blocks across {} chunks (radius {} blocks).",
                    totalClearedBlocks, totalModifiedChunks, hRadius);
        }

        Component disappearTitle = this.activeColor.getStyledTitle();
        Component disappearSubtitle = Component.literal("Non-" + this.activeColor.getDisplayName() + " blocks vanished for " + durationSeconds + "s!")
                .setStyle(Style.EMPTY.withColor(0xFF7777));

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 40, 15));
            player.connection.send(new ClientboundSetSubtitleTextPacket(disappearSubtitle));
            player.connection.send(new ClientboundSetTitleTextPacket(disappearTitle));
            playSound(player, SoundEvents.GLASS.breakSound().map(Holder::value).orElse(SoundEvents.EXPERIENCE_ORB_PICKUP), 1.0f, 0.8f);
        }
        syncCountdown(server);
    }

    private int clearChunk(
            ServerLevel world,
            LevelChunk chunk,
            int minY,
            int maxY,
            ColorType targetColor,
            boolean protectBedrock,
            boolean protectBE,
            BlockPos.MutableBlockPos mutable,
            Map<Long, List<SectionSnapshot>> worldSaved,
            long chunkKey
    ) {
        LevelChunkSection[] sections = chunk.getSections();
        int minSectionY = SectionPos.blockToSectionCoord(minY);
        int maxSectionY = SectionPos.blockToSectionCoord(maxY);
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();

        List<SectionSnapshot> snapshots = null;
        int clearedCount = 0;

        for (int sectionY = minSectionY; sectionY <= maxSectionY; sectionY++) {
            int sectionIndex = world.getSectionIndexFromSectionY(sectionY);
            if (sectionIndex < 0 || sectionIndex >= sections.length) {
                continue;
            }
            LevelChunkSection section = sections[sectionIndex];
            if (section == null || section.hasOnlyAir()) {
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
                            originalCopy = section.getStates().copy();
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

        Component restored = Component.literal("Blocks restored!")
                .setStyle(Style.EMPTY.withColor(0x77FF77));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            SavedPlayerPos saved = teleportTargets.get(player.getUUID());
            if (saved != null && player.isAlive()
                    && player.level().dimension().equals(saved.worldKey())) {
                player.fallDistance = 0.0f;
                player.teleportTo(saved.x(), saved.y(), saved.z());
            }
            nudgeOutOfSolidBlocks(player);
            player.connection.send(new ClientboundSetActionBarTextPacket(restored));
            playSound(player, SoundEvents.PLAYER_LEVELUP, 0.5f, 1.3f);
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

        for (Map.Entry<ResourceKey<Level>, Map<Long, List<SectionSnapshot>>> dimEntry : this.savedChunks.entrySet()) {
            ServerLevel world = server.getLevel(dimEntry.getKey());
            if (world == null) {
                continue;
            }

            for (Map.Entry<Long, List<SectionSnapshot>> chunkEntry : dimEntry.getValue().entrySet()) {
                long chunkKey = chunkEntry.getKey();
                int cx = ChunkPos.getX(chunkKey);
                int cz = ChunkPos.getZ(chunkKey);

                LevelChunk chunk = world.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                int restoredInChunk = 0;

                for (SectionSnapshot snapshot : chunkEntry.getValue()) {
                    if (snapshot.sectionIndex < 0 || snapshot.sectionIndex >= sections.length) {
                        continue;
                    }
                    LevelChunkSection section = sections[snapshot.sectionIndex];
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
                    Heightmap.primeHeightmaps(chunk, HEIGHTMAP_TYPES);
                    chunk.markUnsaved();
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

    private void sendChunkToWatchers(ServerLevel world, LevelChunk chunk) {
        List<ServerPlayer> watchers = world.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false);
        if (watchers.isEmpty()) {
            return;
        }
        ClientboundLevelChunkWithLightPacket packet =
                new ClientboundLevelChunkWithLightPacket(chunk, world.getLightEngine(), null, null);
        for (ServerPlayer player : watchers) {
            player.connection.send(packet);
        }
    }

    private void relightAndSyncChunk(MinecraftServer server, ServerLevel world, LevelChunk chunk, int gen) {
        ChunkPos chunkPos = chunk.getPos();
        ThreadedLevelLightEngine lighting = world.getChunkSource().getLightEngine();
        LevelChunkSection[] sections = chunk.getSections();
        int bottomSectionY = world.getMinSectionY();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            lighting.updateSectionStatus(SectionPos.of(chunkPos, bottomSectionY + i), section == null || section.hasOnlyAir());
        }
        chunk.setLightCorrect(false);
        lighting.lightChunk(chunk, false).thenRun(() -> server.execute(() -> {
            if (this.lightGeneration != gen) {
                return;
            }
            sendLightUpdateToWatchers(world, chunkPos);
        }));
    }

    private void sendLightUpdateToWatchers(ServerLevel world, ChunkPos chunkPos) {
        List<ServerPlayer> watchers = world.getChunkSource().chunkMap.getPlayers(chunkPos, false);
        if (watchers.isEmpty()) {
            return;
        }
        ClientboundLightUpdatePacket packet = new ClientboundLightUpdatePacket(chunkPos, world.getLightEngine(), null, null);
        for (ServerPlayer player : watchers) {
            player.connection.send(packet);
        }
    }

    private void nudgeOutOfSolidBlocks(ServerPlayer player) {
        ServerLevel world = player.level();
        BlockPos feet = player.blockPosition();
        if (!isSolid(world, feet) && !isSolid(world, feet.above())) {
            return;
        }
        int maxDy = world.getMaxY() - 1 - feet.getY();
        for (int dy = 1; dy <= maxDy; dy++) {
            BlockPos candidate = feet.above(dy);
            if (!isSolid(world, candidate) && !isSolid(world, candidate.above())) {
                player.teleportTo(player.getX(), candidate.getY(), player.getZ());
                return;
            }
        }
    }

    private boolean isSolid(ServerLevel world, BlockPos pos) {
        return !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
    }

    private ColorType pickColor(MinecraftServer server, List<ServerPlayer> eligible) {
        Set<ColorType> allowed = this.config.getEnabledColorSet();
        if (allowed.isEmpty()) {
            allowed = EnumSet.allOf(ColorType.class);
        }

        if (this.config.onlyPickNearbyColors) {
            EnumSet<ColorType> nearby = EnumSet.noneOf(ColorType.class);
            int scanRadius = Math.min(this.config.getEffectiveHorizontalRadius(server), 16);
            BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();

            for (ServerPlayer player : eligible) {
                ServerLevel world = player.level();
                int px = player.getBlockX();
                int py = player.getBlockY();
                int pz = player.getBlockZ();
                int minY = Math.max(world.getMinY(), py - 6);
                int maxY = Math.min(world.getMaxY(), py + 2);

                for (int x = px - scanRadius; x <= px + scanRadius; x += 2) {
                    for (int z = pz - scanRadius; z <= pz + scanRadius; z += 2) {
                        if (world.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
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

    private List<ServerPlayer> getEligiblePlayers(MinecraftServer server) {
        List<ServerPlayer> result = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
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
        return state.is(Blocks.BEDROCK)
                || state.is(Blocks.NETHER_PORTAL)
                || state.is(Blocks.END_PORTAL)
                || state.is(Blocks.END_PORTAL_FRAME)
                || state.is(Blocks.END_GATEWAY)
                || state.is(Blocks.COMMAND_BLOCK)
                || state.is(Blocks.CHAIN_COMMAND_BLOCK)
                || state.is(Blocks.REPEATING_COMMAND_BLOCK)
                || state.is(Blocks.BARRIER)
                || state.is(Blocks.STRUCTURE_BLOCK)
                || state.is(Blocks.JIGSAW);
    }

    private void playSound(ServerPlayer player, SoundEvent sound, float volume, float pitch) {
        player.level().playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                sound,
                SoundSource.PLAYERS,
                volume,
                pitch
        );
    }
}
