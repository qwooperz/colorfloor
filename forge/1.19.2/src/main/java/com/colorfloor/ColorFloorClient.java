package com.colorfloor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiComponent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;

public class ColorFloorClient {
    private static volatile boolean hudVisible = false;
    private static volatile int hudSeconds = 0;
    private static volatile int hudPhaseId = CountdownPayload.PHASE_WAITING;
    private static volatile String hudColorName = "";
    private static volatile int hudColorRgb = 0xFFFFFF;

    public static final IGuiOverlay HUD_OVERLAY = (ForgeGui gui, PoseStack poseStack, float partialTick, int screenWidth, int screenHeight) ->
            renderHud(poseStack);

    public static void init(IEventBus modEventBus) {
        modEventBus.addListener((RegisterGuiOverlaysEvent event) ->
                event.registerBelow(VanillaGuiOverlay.CHAT_PANEL.id(), "countdown", HUD_OVERLAY));
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> resetHud());
    }

    public static void updateHud(CountdownPayload payload) {
        hudVisible = payload.visible();
        hudSeconds = payload.secondsRemaining();
        hudPhaseId = payload.phaseId();
        hudColorName = payload.colorName();
        hudColorRgb = payload.colorRgb();
    }

    public static void resetHud() {
        hudVisible = false;
        hudSeconds = 0;
        hudPhaseId = CountdownPayload.PHASE_WAITING;
        hudColorName = "";
        hudColorRgb = 0xFFFFFF;
    }

    private static void renderHud(PoseStack poseStack) {
        if (!hudVisible) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.options.hideGui || client.options.renderDebug) {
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

        GuiComponent.fill(
                poseStack,
                x - padX,
                y - padY,
                x + textWidth + padX,
                y + font.lineHeight + padY,
                0x88000000
        );
        font.drawShadow(
                poseStack,
                text,
                x,
                y,
                0xFF000000 | (hudColorRgb & 0xFFFFFF)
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
