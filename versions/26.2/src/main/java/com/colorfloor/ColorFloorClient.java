package com.colorfloor;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

public class ColorFloorClient implements ClientModInitializer {
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath(ColorFloorMod.MOD_ID, "countdown");

    private static volatile boolean hudVisible = false;
    private static volatile int hudSeconds = 0;
    private static volatile int hudPhaseId = CountdownPayload.PHASE_WAITING;
    private static volatile String hudColorName = "";
    private static volatile int hudColorRgb = 0xFFFFFF;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(CountdownPayload.ID, (payload, context) ->
                context.client().execute(() -> updateHud(payload)));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> resetHud());

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, HUD_ID, ColorFloorClient::renderHud);
    }

    private static void updateHud(CountdownPayload payload) {
        hudVisible = payload.visible();
        hudSeconds = payload.secondsRemaining();
        hudPhaseId = payload.phaseId();
        hudColorName = payload.colorName();
        hudColorRgb = payload.colorRgb();
    }

    private static void resetHud() {
        hudVisible = false;
        hudSeconds = 0;
        hudPhaseId = CountdownPayload.PHASE_WAITING;
        hudColorName = "";
        hudColorRgb = 0xFFFFFF;
    }

    private static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!hudVisible) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gui.hud.isHidden() || client.debugEntries.isOverlayVisible()) {
            return;
        }

        String text;
        if (hudPhaseId == CountdownPayload.PHASE_WARNING && !hudColorName.isEmpty()) {
            text = hudColorName + " in " + hudSeconds + "s!";
        } else if (hudPhaseId == CountdownPayload.PHASE_DISAPPEARED) {
            text = "Blocks back: " + hudSeconds + "s";
        } else {
            text = "Next color: " + formatSeconds(hudSeconds);
        }

        int x = 10;
        int y = 10;
        int padX = 5;
        int padY = 3;

        Font font = client.font;
        int textWidth = font.width(text);

        graphics.fill(
                x - padX,
                y - padY,
                x + textWidth + padX,
                y + font.lineHeight + padY,
                0x88000000
        );
        graphics.text(
                font,
                text,
                x,
                y,
                0xFF000000 | (hudColorRgb & 0xFFFFFF),
                true
        );
    }

    private static String formatSeconds(int totalSeconds) {
        int clamped = Math.max(0, totalSeconds);
        if (clamped < 60) {
            return clamped + "s";
        }
        int minutes = clamped / 60;
        int seconds = clamped % 60;
        return String.format("%dm %02ds", minutes, seconds);
    }
}
