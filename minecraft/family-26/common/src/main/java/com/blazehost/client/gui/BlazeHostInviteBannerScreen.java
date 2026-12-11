package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.Invite;
import com.blazehost.core.model.JoinInfo;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class BlazeHostInviteBannerScreen extends Screen {
    private final Screen parent;
    private final Invite invite;
    private String status = "";

    public BlazeHostInviteBannerScreen(Screen parent, Invite invite) {
        super(Component.literal("World invitation"));
        this.parent = parent;
        this.invite = invite;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = this.height / 2 - 40;
        String host = invite.fromUsername == null ? "A friend" : invite.fromUsername;
        String world = invite.serverName == null ? "their world" : invite.serverName;
        this.addRenderableWidget(Widgets.subtitle(this, this.font, y - 8, host + " invited you to"));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, y + 8, world));
        if (!status.isEmpty()) {
            this.addRenderableWidget(Widgets.subtitle(this, this.font, y + 60, status));
        }
        this.addRenderableWidget(Widgets.button(cx - 100, y + 36, 96, 20, "JOIN", b -> join()));
        this.addRenderableWidget(Widgets.button(cx + 4, y + 36, 96, 20, "DECLINE", b -> decline()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void join() {
        status = "Joining...";
        this.rebuildWidgets();
        BlazeHostClient.get().executor().execute(() -> {
            try {
                JoinInfo info = BlazeHostClient.get().acceptInvite(invite.id);
                BlazeHostClient.get().clearPendingInvite();
                this.minecraft.execute(() -> {
                    this.minecraft.gui.setScreen(parent);
                    BlazeHostRuntime.get().bridge().connect(this.minecraft, parent, info.connectHost, info.connectPort, info.worldName);
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    status = e.getMessage();
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void decline() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                BlazeHostClient.get().api().declineInvite(invite.id);
            } catch (ApiException ignored) {
            }
            BlazeHostClient.get().clearPendingInvite();
            this.minecraft.execute(() -> this.minecraft.gui.setScreen(parent));
        });
    }
}
