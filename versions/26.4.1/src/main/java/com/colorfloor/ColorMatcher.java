package com.colorfloor;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.IdentityHashMap;
import java.util.Map;

public final class ColorMatcher {
    private static final ColorType[] COLORS = ColorType.values();
    private static final Map<Block, ColorType> NAME_COLOR_CACHE = new IdentityHashMap<>();
    private static final Map<Block, Boolean> NO_NAME_MATCH_CACHE = new IdentityHashMap<>();
    private static final Map<Integer, ColorType> MAP_COLOR_CACHE = new java.util.HashMap<>();

    private ColorMatcher() {
    }

    public static ColorType detectColor(Level world, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return null;
        }

        Block block = state.getBlock();
        ColorType cached = NAME_COLOR_CACHE.get(block);
        if (cached != null) {
            return cached;
        }

        if (!NO_NAME_MATCH_CACHE.containsKey(block)) {
            String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
            ColorType byName = detectByBlockName(path);
            if (byName != null) {
                NAME_COLOR_CACHE.put(block, byName);
                return byName;
            }
            NO_NAME_MATCH_CACHE.put(block, Boolean.TRUE);
        }

        MapColor mapColor = state.getMapColor(world, pos);
        if (mapColor == null || mapColor.id == 0) {
            return null;
        }

        return closestColorForRgb(mapColor.col);
    }

    private static ColorType closestColorForRgb(int rgb) {
        ColorType cached = MAP_COLOR_CACHE.get(rgb);
        if (cached != null) {
            return cached;
        }

        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;

        ColorType closest = null;
        int bestDist = Integer.MAX_VALUE;
        for (ColorType candidate : COLORS) {
            int dist = candidate.distanceSquaredTo(r, g, b);
            if (dist < bestDist) {
                bestDist = dist;
                closest = candidate;
            }
        }
        MAP_COLOR_CACHE.put(rgb, closest);
        return closest;
    }

    public static boolean matches(Level world, BlockPos pos, BlockState state, ColorType target) {
        return detectColor(world, pos, state) == target;
    }

    private static ColorType detectByBlockName(String path) {
        // Explicit dye prefixes first (check multi-word prefixes before short ones)
        if (path.startsWith("light_blue_")) return ColorType.BLUE;
        if (path.startsWith("light_gray_")) return ColorType.GRAY;
        if (path.startsWith("red_")) return ColorType.RED;
        if (path.startsWith("orange_")) return ColorType.ORANGE;
        if (path.startsWith("yellow_")) return ColorType.YELLOW;
        if (path.startsWith("lime_")) return ColorType.GREEN;
        if (path.startsWith("green_")) return ColorType.GREEN;
        if (path.startsWith("cyan_")) return ColorType.BLUE;
        if (path.startsWith("blue_")) return ColorType.BLUE;
        if (path.startsWith("purple_")) return ColorType.PURPLE;
        if (path.startsWith("magenta_")) return ColorType.PURPLE;
        if (path.startsWith("pink_")) return ColorType.PINK;
        if (path.startsWith("brown_")) return ColorType.BROWN;
        if (path.startsWith("white_")) return ColorType.WHITE;
        if (path.startsWith("gray_")) return ColorType.GRAY;
        if (path.startsWith("black_")) return ColorType.BLACK;

        // Common natural blocks so colors feel intuitive in survival
        if (path.equals("netherrack") || path.startsWith("crimson_") || path.contains("nether_brick") || path.contains("nether_wart")) {
            return ColorType.RED;
        }
        if (path.equals("soul_sand") || path.equals("soul_soil")) {
            return ColorType.BROWN;
        }
        if (path.contains("sand") || path.equals("end_stone") || path.equals("end_stone_bricks")) {
            return ColorType.YELLOW;
        }
        if (path.startsWith("cherry_")) {
            return ColorType.PINK;
        }
        if (path.startsWith("warped_")) {
            return ColorType.BLUE;
        }
        if (path.equals("grass_block") || path.equals("short_grass") || path.equals("tall_grass")
                || path.startsWith("moss_") || path.endsWith("_leaves")) {
            return ColorType.GREEN;
        }
        if (path.equals("dirt") || path.equals("coarse_dirt") || path.equals("rooted_dirt")
                || path.equals("podzol") || path.equals("mud") || path.equals("packed_mud")
                || path.startsWith("oak_") || path.startsWith("spruce_") || path.startsWith("dark_oak_")
                || path.startsWith("jungle_") || path.startsWith("acacia_") || path.startsWith("mangrove_")) {
            return ColorType.BROWN;
        }
        if (path.equals("snow") || path.equals("snow_block") || path.equals("powder_snow")
                || path.contains("quartz") || path.equals("calcite") || path.contains("diorite")
                || path.equals("bone_block") || path.startsWith("birch_")) {
            return ColorType.WHITE;
        }
        if (path.equals("stone") || path.equals("cobblestone") || path.contains("deepslate")
                || path.contains("andesite") || path.contains("tuff") || path.equals("gravel")) {
            return ColorType.GRAY;
        }
        if (path.equals("obsidian") || path.equals("crying_obsidian") || path.contains("blackstone")
                || path.equals("coal_block") || path.equals("bedrock") || path.contains("basalt")) {
            return ColorType.BLACK;
        }
        if (path.equals("water") || path.equals("ice") || path.equals("packed_ice") || path.equals("blue_ice")) {
            return ColorType.BLUE;
        }
        if (path.equals("lava")) {
            return ColorType.ORANGE;
        }
        if (path.equals("terracotta")) {
            return ColorType.ORANGE;
        }

        return null;
    }
}
