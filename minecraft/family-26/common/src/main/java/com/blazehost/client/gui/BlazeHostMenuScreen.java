package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class BlazeHostMenuScreen extends Screen {
    private final Screen parent;

    public BlazeHostMenuScreen(Screen parent) {
        super(Component.literal("BlazeHost"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = this.height / 6;
        var client = BlazeHostClient.get();
        String username = client.user() != null ? client.user().username : "unknown";
        this.addRenderableWidget(Widgets.title(this, this.font, y));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, y + 14, "Signed in as " + username));
        int row = y + 40;
        this.addRenderableWidget(Widgets.button(cx - 100, row, 200, 20, "Host World", b -> this.minecraft.gui.setScreen(new BlazeHostHostScreen(this))));
        row += 24;
        this.addRenderableWidget(Widgets.button(cx - 100, row, 200, 20, "Server Browser", b -> this.minecraft.gui.setScreen(new BlazeHostBrowserScreen(this))));
        row += 24;
        this.addRenderableWidget(Widgets.button(cx - 100, row, 200, 20, "Enter Code", b -> this.minecraft.gui.setScreen(new BlazeHostCodeScreen(this))));
        row += 24;
        this.addRenderableWidget(Widgets.button(cx - 100, row, 200, 20, "Friends", b -> this.minecraft.gui.setScreen(new BlazeHostFriendsScreen(this))));
        row += 24;
        if (BlazeHostRuntime.get().bridge().isMultiplayer(this.minecraft)) {
            this.addRenderableWidget(Widgets.button(cx - 100, row, 200, 20, "Invite Friends", b -> this.minecraft.gui.setScreen(new BlazeHostInviteScreen(this))));
            row += 24;
        }
        this.addRenderableWidget(Widgets.button(cx - 100, row, 200, 20, "Settings", b -> this.minecraft.gui.setScreen(new BlazeHostConfigScreen(this))));
        row += 24;
        this.addRenderableWidget(Widgets.button(cx - 100, row, 200, 20, "Log out", b -> {
            client.logout();
            this.minecraft.gui.setScreen(new BlazeHostSetupScreen(this.parent));
        }));
        this.addRenderableWidget(Widgets.button(cx - 100, this.height - 28, 200, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
    }
}
