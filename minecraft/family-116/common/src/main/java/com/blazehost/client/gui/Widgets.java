package com.blazehost.client.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class Widgets {
    private Widgets() {
    }

    static StringWidget title(Screen screen, Font font, int y) {
        Component text = Component.literal("BlazeHost").withStyle(ChatFormatting.GREEN);
        return new StringWidget(screen.width / 2 - 100, y, 200, 12, text, font);
    }

    static StringWidget subtitle(Screen screen, Font font, int y, String value) {
        return new StringWidget(screen.width / 2 - 150, y, 300, 12, Component.literal(value).withStyle(ChatFormatting.GRAY), font);
    }

    static StringWidget label(Font font, int x, int y, int w, String value) {
        return new StringWidget(x, y, w, 20, Component.literal(value), font);
    }

    static Button button(int x, int y, int w, int h, String label, Button.OnPress press) {
        return Button.builder(Component.literal(label), press).bounds(x, y, w, h).build();
    }
}
