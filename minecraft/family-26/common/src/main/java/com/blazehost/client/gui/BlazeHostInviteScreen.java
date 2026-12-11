package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.FriendEntry;
import com.blazehost.core.model.HostSession;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class BlazeHostInviteScreen extends Screen {
    private final Screen parent;
    private final List<FriendEntry> friends = new ArrayList<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private StringWidget status;
    private String statusText = "";
    private boolean loaded;
    private boolean sending;

    public BlazeHostInviteScreen(Screen parent) {
        super(Component.literal("Invite Friends"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 12));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 28, destinationLabel()));
        this.status = Widgets.subtitle(this, this.font, 44, this.statusText);
        this.addRenderableWidget(this.status);
        int y = 64;
        List<FriendEntry> online = new ArrayList<>();
        for (FriendEntry friend : friends) {
            if ("accepted".equals(friend.status) && friend.online) {
                online.add(friend);
            }
        }
        if (loaded && online.isEmpty()) {
            this.addRenderableWidget(Widgets.subtitle(this, this.font, y, "No online friends to invite."));
        }
        int shown = 0;
        for (FriendEntry friend : online) {
            if (shown >= 8) {
                break;
            }
            boolean on = selected.contains(friend.username);
            this.addRenderableWidget(Widgets.button(cx - 150, y, 300, 20, (on ? "[x] " : "[ ] ") + friend.username, b -> {
                if (!selected.add(friend.username)) {
                    selected.remove(friend.username);
                }
                this.rebuildWidgets();
            }));
            y += 22;
            shown++;
        }
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 52, 300, 20, sending ? "Sending..." : "Send invitations", b -> send()));
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 300, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (!loaded) {
            reload();
        }
    }

    private String destinationLabel() {
        HostSession hosting = BlazeHostClient.get().hosting();
        if (hosting != null) {
            return "Inviting to your hosted world: " + (hosting.worldName == null ? "World" : hosting.worldName);
        }
        String address = BlazeHostRuntime.get().bridge().currentServerAddress(this.minecraft);
        int port = BlazeHostRuntime.get().bridge().currentServerPort(this.minecraft);
        if (address == null) {
            return "You must be inside a world to invite friends.";
        }
        return address + ":" + port;
    }

    private void reload() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                List<FriendEntry> result = BlazeHostClient.get().friends();
                this.minecraft.execute(() -> {
                    friends.clear();
                    friends.addAll(result);
                    loaded = true;
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    loaded = true;
                    setStatus(e.getMessage());
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void send() {
        if (sending) {
            return;
        }
        HostSession hosting = BlazeHostClient.get().hosting();
        String address = BlazeHostRuntime.get().bridge().currentServerAddress(this.minecraft);
        int port = BlazeHostRuntime.get().bridge().currentServerPort(this.minecraft);
        String name = BlazeHostRuntime.get().bridge().currentServerName(this.minecraft);
        if (hosting == null && address == null) {
            setStatus("Join or host a world before inviting.");
            this.rebuildWidgets();
            return;
        }
        if (selected.isEmpty()) {
            setStatus("Select at least one online friend.");
            this.rebuildWidgets();
            return;
        }
        sending = true;
        setStatus("Sending...");
        this.rebuildWidgets();
        List<String> names = new ArrayList<>(selected);
        BlazeHostClient.get().executor().execute(() -> {
            int ok = 0;
            String lastError = null;
            for (String username : names) {
                try {
                    if (hosting != null) {
                        BlazeHostClient.get().inviteFriendToSession(username, hosting.id, hosting.worldName);
                    } else {
                        BlazeHostClient.get().inviteFriend(username, address, port, name);
                    }
                    ok++;
                } catch (ApiException e) {
                    lastError = username + ": " + e.getMessage();
                }
            }
            int sent = ok;
            String error = lastError;
            this.minecraft.execute(() -> {
                sending = false;
                setStatus(error == null ? "Invitations sent: " + sent : "Sent " + sent + ". " + error);
                this.rebuildWidgets();
            });
        });
    }

    private void setStatus(String text) {
        this.statusText = text == null ? "" : text;
        if (this.status != null) {
            this.status.setMessage(Component.literal(this.statusText));
        }
    }
}
