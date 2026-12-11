package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.FriendEntry;
import com.blazehost.core.model.JoinInfo;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostOnlineFriendsScreen extends Screen {
    private final Screen parent;
    private final List<FriendEntry> friends = new ArrayList<>();
    private StringWidget status;
    private String statusText = "Loading...";
    private boolean loaded;

    public BlazeHostOnlineFriendsScreen(Screen parent) {
        super(Component.literal("Online Friends"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 12));
        this.status = Widgets.subtitle(this, this.font, 28, statusText);
        this.addRenderableWidget(this.status);
        int y = 48;
        int shown = 0;
        for (FriendEntry friend : friends) {
            if (!"accepted".equals(friend.status) || !friend.online) {
                continue;
            }
            if (shown >= 8) {
                break;
            }
            this.addRenderableWidget(Widgets.label(this.font, cx - 154, y, 188, friend.statusLine()));
            if (friend.hosting && friend.hostSessionId != null) {
                this.addRenderableWidget(Widgets.button(cx + 38, y, 116, 20, "JOIN", b -> join(friend)));
            } else {
                this.addRenderableWidget(Widgets.button(cx + 38, y, 116, 20, "Unavailable", b -> {}));
            }
            y += 22;
            shown++;
        }
        if (loaded && shown == 0) {
            this.addRenderableWidget(Widgets.subtitle(this, this.font, 48, "No friends are online."));
        }
        this.addRenderableWidget(Widgets.button(cx - 154, this.height - 28, 308, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (!loaded) {
            BlazeHostClient.get().executor().execute(() -> {
                try {
                    List<FriendEntry> result = BlazeHostClient.get().friends();
                    this.minecraft.execute(() -> {
                        friends.clear();
                        friends.addAll(result);
                        loaded = true;
                        long online = result.stream().filter(f -> "accepted".equals(f.status) && f.online).count();
                        statusText = online + " online";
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
    }

    private void join(FriendEntry friend) {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                JoinInfo info = BlazeHostClient.get().joinPublic(friend.hostSessionId);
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
}
