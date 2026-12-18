package com.colorfloor;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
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
        config = ColorFloorConfig.load(LOGGER);
        manager = new ColorFloorManager(config, LOGGER);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            config = ColorFloorConfig.load(LOGGER);
            manager.setConfig(config);
            LOGGER.info("Color Floor ready! Interval: {}s, Disappear: {}-{}s. Edit config/colorfloor.json to change settings.",
                    config.intervalSeconds, config.minDisappearSeconds, config.maxDisappearSeconds);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> manager.tick(server));

        // Always restore any vanished blocks when the server shuts down
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> manager.restoreAllBlocks(server));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("colorfloor")
                        .requires(source -> source.hasPermissionLevel(2))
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
                                    manager.setConfig(config);
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "Reloaded config/colorfloor.json (interval: " + config.intervalSeconds + "s, disappear: "
                                                    + config.minDisappearSeconds + "-" + config.maxDisappearSeconds + "s)."), false);
                                    return 1;
                                }))
                        .then(CommandManager.literal("pause")
                                .executes(ctx -> {
                                    config.enabled = false;
                                    config.save(LOGGER);
                                    ctx.getSource().sendFeedback(() -> Text.literal("Color Floor paused."), false);
                                    return 1;
                                }))
                        .then(CommandManager.literal("resume")
                                .executes(ctx -> {
                                    config.enabled = true;
                                    config.save(LOGGER);
                                    ctx.getSource().sendFeedback(() -> Text.literal("Color Floor resumed."), false);
                                    return 1;
                                }))
                        .then(CommandManager.literal("status")
                                .executes(ctx -> {
                                    String colorInfo = manager.getActiveColor() != null ? manager.getActiveColor().getDisplayName() : "none";
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "Enabled: " + config.enabled
                                                    + " | Phase: " + manager.getPhase()
                                                    + " | Color: " + colorInfo
                                                    + " | Time left: " + manager.getSecondsRemaining() + "s"
                                                    + " | Interval: " + config.intervalSeconds + "s"), false);
                                    return 1;
                                }))
                )
        );

        LOGGER.info("Color Floor loaded! Config file: {}", ColorFloorConfig.getConfigPath());
    }
}
