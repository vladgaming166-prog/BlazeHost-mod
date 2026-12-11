package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.Invite;
import com.blazehost.core.model.JoinInfo;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostInvitesInboxScreen extends Screen {
    private final Screen parent;
    private final List<Invite> invites = new ArrayList<>();
    private StringWidget status;
    private String statusText = "Loading...";
    private boolean loaded;

    public BlazeHostInvitesInboxScreen(Screen parent) {
        super(Component.literal("Invitations"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 12));
        this.status = Widgets.subtitle(this, this.font, 28, statusText);
        this.addRenderableWidget(this.status);
        int y = 48;
        String me = BlazeHostClient.get().user() != null ? BlazeHostClient.get().user().username : "";
        int shown = 0;
        for (Invite invite : invites) {
            if (!"pending".equals(invite.status) || !me.equals(invite.toUsername)) {
                continue;
            }
            if (shown >= 7) {
                break;
            }
            String label = invite.fromUsername + " → " + (invite.serverName == null ? "world" : invite.serverName);
            this.addRenderableWidget(Widgets.label(this.font, cx - 154, y, 176, truncate(label, 28)));
            this.addRenderableWidget(Widgets.button(cx + 26, y, 58, 20, "JOIN", b -> join(invite)));
            this.addRenderableWidget(Widgets.button(cx + 88, y, 66, 20, "Decline", b -> decline(invite)));
            y += 22;
            shown++;
        }
        if (loaded && shown == 0) {
            this.addRenderableWidget(Widgets.subtitle(this, this.font, 48, "No pending invitations."));
        }
        this.addRenderableWidget(Widgets.button(cx - 154, this.height - 28, 308, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (!loaded) {
            reload();
        }
    }

    private void reload() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                List<Invite> result = BlazeHostClient.get().api().invites();
                this.minecraft.execute(() -> {
                    invites.clear();
                    invites.addAll(result);
                    loaded = true;
                    statusText = "";
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    loaded = true;
                    statusText = e.getMessage();
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void join(Invite invite) {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                JoinInfo info = BlazeHostClient.get().acceptInvite(invite.id);
                this.minecraft.execute(() -> {
                    this.minecraft.gui.setScreen(parent);
                    BlazeHostRuntime.get().bridge().connect(this.minecraft, parent, info.connectHost, info.connectPort, info.worldName);
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    statusText = e.getMessage();
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void decline(Invite invite) {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                BlazeHostClient.get().api().declineInvite(invite.id);
                this.minecraft.execute(() -> {
                    loaded = false;
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    statusText = e.getMessage();
                    this.rebuildWidgets();
                });
            }
        });
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
