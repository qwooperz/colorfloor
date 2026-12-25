package com.colorfloor;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

public enum ColorType {
    RED("RED", 0xFF5555, 220, 45, 45),
    ORANGE("ORANGE", 0xFF9933, 235, 130, 35),
    YELLOW("YELLOW", 0xFFFF55, 235, 220, 60),
    GREEN("GREEN", 0x55FF55, 75, 165, 55),
    BLUE("BLUE", 0x5599FF, 55, 115, 210),
    PURPLE("PURPLE", 0xAA55FF, 135, 65, 180),
    PINK("PINK", 0xFF88CC, 230, 135, 175),
    BROWN("BROWN", 0xA86B38, 130, 90, 55),
    WHITE("WHITE", 0xFFFFFF, 235, 235, 235),
    GRAY("GRAY", 0xAAAAAA, 125, 125, 125),
    BLACK("BLACK", 0x4A4A4A, 30, 30, 30);

    private final String displayName;
    private final int textRgb;
    private final int red;
    private final int green;
    private final int blue;

    ColorType(String displayName, int textRgb, int red, int green, int blue) {
        this.displayName = displayName;
        this.textRgb = textRgb;
        this.red = red;
        this.green = green;
        this.blue = blue;
    }

    public String getDisplayName() {
        return this.displayName;
    }

    public int getTextRgb() {
        return this.textRgb;
    }

    public MutableComponent getStyledTitle() {
        return Component.literal(this.displayName)
                .setStyle(Style.EMPTY.withColor(this.textRgb).withBold(true));
    }

    public int distanceSquaredTo(int r, int g, int b) {
        int dr = this.red - r;
        int dg = this.green - g;
        int db = this.blue - b;
        return dr * dr + dg * dg + db * db;
    }

    public static ColorType fromName(String name) {
        if (name == null) {
            return null;
        }
        String normalized = name.trim().toUpperCase();
        for (ColorType color : values()) {
            if (color.name().equals(normalized)) {
                return color;
            }
        }
        return null;
    }
}
