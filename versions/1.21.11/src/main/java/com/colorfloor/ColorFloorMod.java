package com.colorfloor;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ColorFloorMod implements ModInitializer {
    public static final String MOD_ID = "colorfloor";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static ColorFloorConfig config;
    private static ColorFloorManager manager;

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(CountdownPayload.ID, CountdownPayload.CODEC);

        config = ColorFloorConfig.load(LOGGER);
        manager = new ColorFloorManager(config, LOGGER);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            config = ColorFloorConfig.load(LOGGER);
            manager.setConfig(config, server);
            LOGGER.info("Color Floor ready! Mode: {}, Disappear: {}-{}s, Range: {}, Down to bedrock: {}. Edit config/colorfloor.json to change settings.",
                    formatIntervalMode(), config.minDisappearSeconds, config.maxDisappearSeconds, formatRangeMode(), config.disappearDownToBedrock);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                manager.sendCountdownTo(handler.getPlayer(), server));

        ServerTickEvents.END_SERVER_TICK.register(server -> manager.tick(server));

        // Always restore any vanished blocks when the server shuts down
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> manager.restoreAllBlocks(server, false));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("colorfloor")
                        .requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
                        .then(CommandManager.literal("trigger")
                                .executes(ctx -> {
                                    boolean started = manager.triggerNow(ctx.getSource().getServer());
                                    if (started) {
                                        ctx.getSource().sendFeedback(() -> Text.literal("Color round started!"), false);
                                        return 1;
                                    }
                                    ctx.getSource().sendError(Text.literal("Cannot trigger right now (round active or no eligible players)."));
                                    return 0;
                                }))
                        .then(CommandManager.literal("restore")
                                .executes(ctx -> {
                                    int count = manager.restoreAllBlocks(ctx.getSource().getServer());
                                    ctx.getSource().sendFeedback(() -> Text.literal("Restored " + count + " blocks."), false);
                                    return 1;
                                }))
                        .then(CommandManager.literal("reload")
                                .executes(ctx -> {
                                    config = ColorFloorConfig.load(LOGGER);
                                    manager.setConfig(config, ctx.getSource().getServer());
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "Reloaded config/colorfloor.json (" + formatIntervalMode()
                                                    + ", countdown: " + (config.showCountdown ? "on" : "off")
                                                    + ", disappear: " + config.minDisappearSeconds + "-" + config.maxDisappearSeconds + "s"
                                                    + ", range: " + formatRangeMode()
                                                    + ", bedrock drop: " + (config.disappearDownToBedrock ? "on" : "off") + ")."), false);
                                    return 1;
                                }))
                        .then(CommandManager.literal("pause")
                                .executes(ctx -> {
                                    config.enabled = false;
                                    config.save(LOGGER);
                                    manager.syncCountdown(ctx.getSource().getServer());
                                    ctx.getSource().sendFeedback(() -> Text.literal("Color Floor paused."), false);
                                    return 1;
                                }))
                        .then(CommandManager.literal("resume")
                                .executes(ctx -> {
                                    config.enabled = true;
                                    config.save(LOGGER);
                                    manager.syncCountdown(ctx.getSource().getServer());
                                    ctx.getSource().sendFeedback(() -> Text.literal("Color Floor resumed."), false);
                                    return 1;
                                }))
                        .then(CommandManager.literal("interval")
                                .then(CommandManager.literal("set")
                                        .then(CommandManager.argument("seconds", IntegerArgumentType.integer(5))
                                                .executes(ctx -> {
                                                    int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                                                    config.intervalSeconds = seconds;
                                                    config.randomInterval = false;
                                                    config.save(LOGGER);
                                                    manager.resetWaitingTimer(ctx.getSource().getServer());
                                                    String suffix = manager.getPhase() == ColorFloorManager.Phase.WAITING
                                                            ? ""
                                                            : " (takes effect next round)";
                                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                                            "Fixed interval set to " + seconds + "s" + suffix + "."), false);
                                                    return 1;
                                                })))
                                .then(CommandManager.literal("random")
                                        .executes(ctx -> {
                                            config.randomInterval = true;
                                            config.save(LOGGER);
                                            manager.resetWaitingTimer(ctx.getSource().getServer());
                                            ctx.getSource().sendFeedback(() -> Text.literal(
                                                    "Random intervals enabled (" + config.minRandomIntervalSeconds
                                                            + "-" + config.maxRandomIntervalSeconds + "s). Next-interval countdown hidden."), false);
                                            return 1;
                                        })
                                        .then(CommandManager.argument("enabled", BoolArgumentType.bool())
                                                .executes(ctx -> {
                                                    boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
                                                    config.randomInterval = enabled;
                                                    config.save(LOGGER);
                                                    manager.resetWaitingTimer(ctx.getSource().getServer());
                                                    if (enabled) {
                                                        ctx.getSource().sendFeedback(() -> Text.literal(
                                                                "Random intervals enabled (" + config.minRandomIntervalSeconds
                                                                        + "-" + config.maxRandomIntervalSeconds + "s). Next-interval countdown hidden."), false);
                                                    } else {
                                                        ctx.getSource().sendFeedback(() -> Text.literal(
                                                                "Random intervals disabled. Back to fixed " + config.intervalSeconds + "s interval."), false);
                                                    }
                                                    return 1;
                                                }))
                                        .then(CommandManager.literal("range")
                                                .then(CommandManager.argument("minSeconds", IntegerArgumentType.integer(5))
                                                        .then(CommandManager.argument("maxSeconds", IntegerArgumentType.integer(5))
                                                                .executes(ctx -> {
                                                                    int min = IntegerArgumentType.getInteger(ctx, "minSeconds");
                                                                    int max = IntegerArgumentType.getInteger(ctx, "maxSeconds");
                                                                    if (max < min) {
                                                                        ctx.getSource().sendError(Text.literal(
                                                                                "maxSeconds (" + max + ") must be greater than or equal to minSeconds (" + min + ")."));
                                                                        return 0;
                                                                    }
                                                                    config.minRandomIntervalSeconds = min;
                                                                    config.maxRandomIntervalSeconds = max;
                                                                    config.randomInterval = true;
                                                                    config.save(LOGGER);
                                                                    manager.resetWaitingTimer(ctx.getSource().getServer());
                                                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                                                            "Random intervals enabled (" + min + "-" + max + "s). Next-interval countdown hidden."), false);
                                                                    return 1;
                                                                }))))))
                        .then(CommandManager.literal("countdown")
                                .executes(ctx -> {
                                    config.showCountdown = !config.showCountdown;
                                    config.save(LOGGER);
                                    manager.syncCountdown(ctx.getSource().getServer());
                                    String note = (config.showCountdown && config.randomInterval)
                                            ? " (hidden during waiting while random intervals are enabled)"
                                            : "";
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "Top-left countdown turned " + (config.showCountdown ? "ON" : "OFF") + note + "."), false);
                                    return 1;
                                })
                                .then(CommandManager.argument("enabled", BoolArgumentType.bool())
                                        .executes(ctx -> {
                                            boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
                                            config.showCountdown = enabled;
                                            config.save(LOGGER);
                                            manager.syncCountdown(ctx.getSource().getServer());
                                            String note = (enabled && config.randomInterval)
                                                    ? " (hidden during waiting while random intervals are enabled)"
                                                    : "";
                                            ctx.getSource().sendFeedback(() -> Text.literal(
                                                    "Top-left countdown turned " + (enabled ? "ON" : "OFF") + note + "."), false);
                                            return 1;
                                        })))
                        .then(CommandManager.literal("status")
                                .executes(ctx -> {
                                    String colorInfo = manager.getActiveColor() != null ? manager.getActiveColor().getDisplayName() : "none";
                                    String timeInfo = (manager.getPhase() == ColorFloorManager.Phase.WAITING && config.randomInterval)
                                            ? "hidden (random)"
                                            : manager.getSecondsRemaining() + "s";
                                    String countdownInfo = config.showCountdown
                                            ? (config.randomInterval ? "on (hidden while waiting)" : "on")
                                            : "off";
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "Enabled: " + config.enabled
                                                    + " | Phase: " + manager.getPhase()
                                                    + " | Color: " + colorInfo
                                                    + " | Time left: " + timeInfo
                                                    + " | Interval: " + formatIntervalMode()
                                                    + " | Countdown: " + countdownInfo), false);
                                    return 1;
                                }))
                )
        );

        LOGGER.info("Color Floor loaded! Config file: {}", ColorFloorConfig.getConfigPath());
    }

    private static String formatIntervalMode() {
        if (config.randomInterval) {
            return "random (" + config.minRandomIntervalSeconds + "-" + config.maxRandomIntervalSeconds + "s)";
        }
        return "fixed (" + config.intervalSeconds + "s)";
    }

    private static String formatRangeMode() {
        if (config.useRenderDistance) {
            return "render distance";
        }
        return config.horizontalRadius + " blocks";
    }
}
