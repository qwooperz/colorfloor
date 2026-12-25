package com.colorfloor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public class ColorFloorConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "colorfloor.json";

    public boolean enabled = true;
    public int intervalSeconds = 60;
    public boolean randomInterval = false;
    public int minRandomIntervalSeconds = 20;
    public int maxRandomIntervalSeconds = 120;
    public boolean showCountdown = true;
    public int warningSeconds = 5;
    public int minDisappearSeconds = 10;
    public int maxDisappearSeconds = 15;
    public boolean useRenderDistance = true;
    public int horizontalRadius = 160;
    public boolean disappearDownToBedrock = true;
    public int verticalUpRadius = 8;
    public int verticalDownRadius = 36;
    public boolean onlyPickNearbyColors = true;
    public boolean affectCreativeAndSpectator = false;
    public boolean protectBlockEntities = true;
    public boolean protectBedrockAndPortals = true;
    public List<String> enabledColors = defaultColorNames();

    private static List<String> defaultColorNames() {
        List<String> list = new ArrayList<>();
        for (ColorType color : ColorType.values()) {
            list.add(color.name());
        }
        return list;
    }

    public static Path getConfigPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    public static ColorFloorConfig load(Logger logger) {
        Path path = getConfigPath();
        ColorFloorConfig config = new ColorFloorConfig();

        if (Files.exists(path)) {
            try {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                ColorFloorConfig parsed = GSON.fromJson(json, ColorFloorConfig.class);
                if (parsed != null) {
                    config = parsed;
                }
            } catch (Exception e) {
                logger.error("Failed to read {}. Using default config.", path, e);
            }
        }

        config.sanitize();
        config.save(logger);
        return config;
    }

    public void save(Logger logger) {
        Path path = getConfigPath();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            logger.error("Failed to save {}.", path, e);
        }
    }

    public void sanitize() {
        if (this.intervalSeconds < 5) {
            this.intervalSeconds = 5;
        }
        if (this.minRandomIntervalSeconds < 5) {
            this.minRandomIntervalSeconds = 5;
        }
        if (this.maxRandomIntervalSeconds < this.minRandomIntervalSeconds) {
            this.maxRandomIntervalSeconds = this.minRandomIntervalSeconds;
        }
        if (this.warningSeconds < 0) {
            this.warningSeconds = 0;
        }
        if (this.minDisappearSeconds < 1) {
            this.minDisappearSeconds = 1;
        }
        if (this.maxDisappearSeconds < this.minDisappearSeconds) {
            this.maxDisappearSeconds = this.minDisappearSeconds;
        }
        if (this.horizontalRadius < 4) {
            this.horizontalRadius = 4;
        } else if (this.horizontalRadius > 512) {
            this.horizontalRadius = 512;
        }
        if (this.verticalUpRadius < 1) {
            this.verticalUpRadius = 1;
        } else if (this.verticalUpRadius > 64) {
            this.verticalUpRadius = 64;
        }
        if (this.verticalDownRadius < 4) {
            this.verticalDownRadius = 4;
        } else if (this.verticalDownRadius > 128) {
            this.verticalDownRadius = 128;
        }
        if (this.enabledColors == null || this.getEnabledColorSet().isEmpty()) {
            this.enabledColors = defaultColorNames();
        }
    }

    public int getEffectiveHorizontalRadius(MinecraftServer server) {
        if (this.useRenderDistance && server != null) {
            int viewDistanceBlocks = server.getPlayerManager().getViewDistance() * 16;
            return Math.max(16, Math.min(512, viewDistanceBlocks));
        }
        return this.horizontalRadius;
    }

    public Set<ColorType> getEnabledColorSet() {
        EnumSet<ColorType> set = EnumSet.noneOf(ColorType.class);
        if (this.enabledColors != null) {
            for (String raw : this.enabledColors) {
                ColorType type = ColorType.fromName(raw);
                if (type != null) {
                    set.add(type);
                }
            }
        }
        return set;
    }
}
