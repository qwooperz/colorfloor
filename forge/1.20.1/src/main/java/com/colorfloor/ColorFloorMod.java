package com.colorfloor;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(ColorFloorMod.MOD_ID)
public class ColorFloorMod {
    public static final String MOD_ID = "colorfloor";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static ColorFloorConfig config;
    private static ColorFloorManager manager;

    public ColorFloorMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ColorFloorNetwork.register();

        config = ColorFloorConfig.load(LOGGER);
        manager = new ColorFloorManager(config, LOGGER);

        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ColorFloorClient.init(modEventBus));

        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerJoin);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);

        LOGGER.info("Color Floor (Forge) loaded! Config file: {}", ColorFloorConfig.getConfigPath());
    }

    private void onServerStarted(ServerStartedEvent event) {
        config = ColorFloorConfig.load(LOGGER);
        manager.setConfig(config, event.getServer());
        LOGGER.info("Color Floor ready! Mode: {}, Disappear: {}-{}s, Range: {}, Down to bedrock: {}. Edit config/colorfloor.json to change settings.",
                formatIntervalMode(), config.minDisappearSeconds, config.maxDisappearSeconds, formatRangeMode(), config.disappearDownToBedrock);
    }

    private void onServerStopping(ServerStoppingEvent event) {
        manager.restoreAllBlocks(event.getServer(), false);
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            manager.tick(event.getServer());
        }
    }

    private void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.getServer() != null) {
            manager.sendCountdownTo(player, player.getServer());
        }
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("colorfloor")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("trigger")
                        .executes(ctx -> {
                            boolean started = manager.triggerNow(ctx.getSource().getServer());
                            if (started) {
                                ctx.getSource().sendSuccess(() -> Component.literal("Color round started!"), false);
                                return 1;
                            }
                            ctx.getSource().sendFailure(Component.literal("Cannot trigger right now (round active or no eligible players)."));
                            return 0;
                        }))
                .then(Commands.literal("restore")
                        .executes(ctx -> {
                            int count = manager.restoreAllBlocks(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> Component.literal("Restored " + count + " blocks."), false);
                            return 1;
                        }))
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            config = ColorFloorConfig.load(LOGGER);
                            manager.setConfig(config, ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "Reloaded config/colorfloor.json (" + formatIntervalMode()
                                            + ", countdown: " + (config.showCountdown ? "on" : "off")
                                            + ", disappear: " + config.minDisappearSeconds + "-" + config.maxDisappearSeconds + "s"
                                            + ", range: " + formatRangeMode()
                                            + ", bedrock drop: " + (config.disappearDownToBedrock ? "on" : "off") + ")."), false);
                            return 1;
                        }))
                .then(Commands.literal("pause")
                        .executes(ctx -> {
                            config.enabled = false;
                            config.save(LOGGER);
                            manager.syncCountdown(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> Component.literal("Color Floor paused."), false);
                            return 1;
                        }))
                .then(Commands.literal("resume")
                        .executes(ctx -> {
                            config.enabled = true;
                            config.save(LOGGER);
                            manager.syncCountdown(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> Component.literal("Color Floor resumed."), false);
                            return 1;
                        }))
                .then(Commands.literal("interval")
                        .then(Commands.literal("set")
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(5))
                                        .executes(ctx -> {
                                            int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                                            config.intervalSeconds = seconds;
                                            config.randomInterval = false;
                                            config.save(LOGGER);
                                            manager.resetWaitingTimer(ctx.getSource().getServer());
                                            String suffix = manager.getPhase() == ColorFloorManager.Phase.WAITING
                                                    ? ""
                                                    : " (takes effect next round)";
                                            ctx.getSource().sendSuccess(() -> Component.literal(
                                                    "Fixed interval set to " + seconds + "s" + suffix + "."), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("random")
                                .executes(ctx -> {
                                    config.randomInterval = true;
                                    config.save(LOGGER);
                                    manager.resetWaitingTimer(ctx.getSource().getServer());
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Random intervals enabled (" + config.minRandomIntervalSeconds
                                                    + "-" + config.maxRandomIntervalSeconds + "s). Next-interval countdown hidden."), false);
                                    return 1;
                                })
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(ctx -> {
                                            boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
                                            config.randomInterval = enabled;
                                            config.save(LOGGER);
                                            manager.resetWaitingTimer(ctx.getSource().getServer());
                                            if (enabled) {
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "Random intervals enabled (" + config.minRandomIntervalSeconds
                                                                + "-" + config.maxRandomIntervalSeconds + "s). Next-interval countdown hidden."), false);
                                            } else {
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "Random intervals disabled. Back to fixed " + config.intervalSeconds + "s interval."), false);
                                            }
                                            return 1;
                                        }))
                                .then(Commands.literal("range")
                                        .then(Commands.argument("minSeconds", IntegerArgumentType.integer(5))
                                                .then(Commands.argument("maxSeconds", IntegerArgumentType.integer(5))
                                                        .executes(ctx -> {
                                                            int min = IntegerArgumentType.getInteger(ctx, "minSeconds");
                                                            int max = IntegerArgumentType.getInteger(ctx, "maxSeconds");
                                                            if (max < min) {
                                                                ctx.getSource().sendFailure(Component.literal(
                                                                        "maxSeconds (" + max + ") must be greater than or equal to minSeconds (" + min + ")."));
                                                                return 0;
                                                            }
                                                            config.minRandomIntervalSeconds = min;
                                                            config.maxRandomIntervalSeconds = max;
                                                            config.randomInterval = true;
                                                            config.save(LOGGER);
                                                            manager.resetWaitingTimer(ctx.getSource().getServer());
                                                            ctx.getSource().sendSuccess(() -> Component.literal(
                                                                    "Random intervals enabled (" + min + "-" + max + "s). Next-interval countdown hidden."), false);
                                                            return 1;
                                                        }))))))
                .then(Commands.literal("countdown")
                        .executes(ctx -> {
                            config.showCountdown = !config.showCountdown;
                            config.save(LOGGER);
                            manager.syncCountdown(ctx.getSource().getServer());
                            String note = (config.showCountdown && config.randomInterval)
                                    ? " (hidden during waiting while random intervals are enabled)"
                                    : "";
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "Top-left countdown turned " + (config.showCountdown ? "ON" : "OFF") + note + "."), false);
                            return 1;
                        })
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(ctx -> {
                                    boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
                                    config.showCountdown = enabled;
                                    config.save(LOGGER);
                                    manager.syncCountdown(ctx.getSource().getServer());
                                    String note = (enabled && config.randomInterval)
                                            ? " (hidden during waiting while random intervals are enabled)"
                                            : "";
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Top-left countdown turned " + (enabled ? "ON" : "OFF") + note + "."), false);
                                    return 1;
                                })))
                .then(Commands.literal("status")
                        .executes(ctx -> {
                            String colorInfo = manager.getActiveColor() != null ? manager.getActiveColor().getDisplayName() : "none";
                            String timeInfo = (manager.getPhase() == ColorFloorManager.Phase.WAITING && config.randomInterval)
                                    ? "hidden (random)"
                                    : manager.getSecondsRemaining() + "s";
                            String countdownInfo = config.showCountdown
                                    ? (config.randomInterval ? "on (hidden while waiting)" : "on")
                                    : "off";
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "Enabled: " + config.enabled
                                            + " | Phase: " + manager.getPhase()
                                            + " | Color: " + colorInfo
                                            + " | Time left: " + timeInfo
                                            + " | Interval: " + formatIntervalMode()
                                            + " | Countdown: " + countdownInfo), false);
                            return 1;
                        }))
        );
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
