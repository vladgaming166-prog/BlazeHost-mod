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
        int y = 28;
        var client = BlazeHostClient.get();
        String username = client.user() != null ? client.user().username : "unknown";
        this.addRenderableWidget(Widgets.title(this, this.font, y));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, y + 14, "Signed in as " + username));
        int row = y + 36;
        int col = cx - 154;
        this.addRenderableWidget(Widgets.button(col, row, 148, 20, "Play / Host World", b -> this.minecraft.gui.setScreen(new BlazeHostHostScreen(this))));
        this.addRenderableWidget(Widgets.button(col + 160, row, 148, 20, "Public Worlds", b -> this.minecraft.gui.setScreen(new BlazeHostBrowserScreen(this))));
        row += 24;
        this.addRenderableWidget(Widgets.button(col, row, 148, 20, "Friends", b -> this.minecraft.gui.setScreen(new BlazeHostFriendsScreen(this))));
        this.addRenderableWidget(Widgets.button(col + 160, row, 148, 20, "Messages", b -> this.minecraft.gui.setScreen(new BlazeHostMessagesScreen(this))));
        row += 24;
        this.addRenderableWidget(Widgets.button(col, row, 148, 20, "Invitations", b -> this.minecraft.gui.setScreen(new BlazeHostInvitesInboxScreen(this))));
        this.addRenderableWidget(Widgets.button(col + 160, row, 148, 20, "My Servers", b -> this.minecraft.gui.setScreen(new BlazeHostServersScreen(this))));
        row += 24;
        boolean inWorld = this.minecraft.level != null
                && (BlazeHostRuntime.get().bridge().isMultiplayer(this.minecraft)
                || BlazeHostRuntime.get().bridge().isSingleplayer(this.minecraft));
        if (inWorld) {
            this.addRenderableWidget(Widgets.button(col, row, 308, 20, "Invite Friends", b -> this.minecraft.gui.setScreen(new BlazeHostInviteScreen(this))));
            row += 24;
        }
        this.addRenderableWidget(Widgets.button(col, row, 148, 20, "Enter Code", b -> this.minecraft.gui.setScreen(new BlazeHostCodeScreen(this))));
        this.addRenderableWidget(Widgets.button(col + 160, row, 148, 20, "Account / Settings", b -> this.minecraft.gui.setScreen(new BlazeHostAccountScreen(this))));
        this.addRenderableWidget(Widgets.button(cx - 100, this.height - 28, 200, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
    }
}
