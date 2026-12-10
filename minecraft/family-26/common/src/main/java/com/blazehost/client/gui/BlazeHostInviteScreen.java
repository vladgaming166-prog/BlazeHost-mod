package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.FriendEntry;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostInviteScreen extends Screen {
    private final Screen parent;
    private final List<FriendEntry> friends = new ArrayList<>();
    private StringWidget status;

    public BlazeHostInviteScreen(Screen parent) {
        super(Component.literal("Invite Friends"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 16));
        String address = BlazeHostRuntime.get().bridge().currentServerAddress(this.minecraft);
        int port = BlazeHostRuntime.get().bridge().currentServerPort(this.minecraft);
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 32, address == null ? "You are not connected to a multiplayer server." : address + ":" + port));
        this.status = Widgets.subtitle(this, this.font, 48, "");
        this.addRenderableWidget(this.status);
        int y = 70;
        for (FriendEntry friend : friends) {
            if (!"accepted".equals(friend.status) || !friend.online) {
                continue;
            }
            this.addRenderableWidget(Widgets.button(cx - 150, y, 200, 20, friend.username, b -> {}));
            this.addRenderableWidget(Widgets.button(cx + 54, y, 96, 20, "INVITE", b -> invite(friend)));
            y += 24;
            if (y > this.height - 50) {
                break;
            }
        }
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 300, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (friends.isEmpty()) {
            BlazeHostClient.get().executor().execute(() -> {
                try {
                    List<FriendEntry> result = BlazeHostClient.get().friends();
                    this.minecraft.execute(() -> {
                        friends.clear();
                        friends.addAll(result);
                        this.rebuildWidgets();
                    });
                } catch (ApiException e) {
                    this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
                }
            });
        }
    }

    private void invite(FriendEntry friend) {
        String address = BlazeHostRuntime.get().bridge().currentServerAddress(this.minecraft);
        int port = BlazeHostRuntime.get().bridge().currentServerPort(this.minecraft);
        String name = BlazeHostRuntime.get().bridge().currentServerName(this.minecraft);
        if (address == null) {
            this.status.setMessage(Component.literal("Connect to a multiplayer server first."));
            return;
        }
        BlazeHostClient.get().executor().execute(() -> {
            try {
                BlazeHostClient.get().inviteFriend(friend.username, address, port, name);
                this.minecraft.execute(() -> this.status.setMessage(Component.literal("Invite sent to " + friend.username)));
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            }
        });
    }
}
