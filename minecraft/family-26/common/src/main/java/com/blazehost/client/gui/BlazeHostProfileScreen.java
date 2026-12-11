package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.JoinInfo;
import com.blazehost.core.model.UserProfile;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class BlazeHostProfileScreen extends Screen {
    private final Screen parent;
    private final String username;
    private UserProfile profile;
    private StringWidget status;
    private String statusText = "Loading...";

    public BlazeHostProfileScreen(Screen parent, String username) {
        super(Component.literal("Profile"));
        this.parent = parent;
        this.username = username;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 16));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 32, username));
        this.status = Widgets.subtitle(this, this.font, 48, statusText);
        this.addRenderableWidget(this.status);
        int y = 70;
        if (profile != null) {
            this.addRenderableWidget(Widgets.subtitle(this, this.font, y, (profile.online ? "Online" : "Offline")
                    + (profile.mcVersion != null ? "  " + profile.mcVersion : "")
                    + (profile.hosting ? "  hosting" : "")));
            y += 24;
            this.addRenderableWidget(Widgets.button(cx - 100, y, 200, 20, "Message", b -> this.minecraft.gui.setScreen(new BlazeHostMessagesScreen(this, username))));
            y += 24;
            if (profile.hosting && profile.hostSessionId != null) {
                this.addRenderableWidget(Widgets.button(cx - 100, y, 200, 20, "JOIN world", b -> join()));
                y += 24;
            }
            this.addRenderableWidget(Widgets.button(cx - 100, y, 200, 20, "Remove friend", b -> act(() -> {
                for (var friend : BlazeHostClient.get().friends()) {
                    if (username.equals(friend.username)) {
                        BlazeHostClient.get().api().removeFriend(friend.id);
                        break;
                    }
                }
            })));
            y += 24;
            this.addRenderableWidget(Widgets.button(cx - 100, y, 200, 20, "Block", b -> act(() -> BlazeHostClient.get().api().blockUser(username))));
        }
        this.addRenderableWidget(Widgets.button(cx - 100, this.height - 28, 200, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (profile == null) {
            BlazeHostClient.get().executor().execute(() -> {
                try {
                    UserProfile loaded = BlazeHostClient.get().api().profile(username);
                    this.minecraft.execute(() -> {
                        this.profile = loaded;
                        this.statusText = "";
                        this.rebuildWidgets();
                    });
                } catch (ApiException e) {
                    this.minecraft.execute(() -> {
                        this.statusText = e.getMessage();
                        this.rebuildWidgets();
                    });
                }
            });
        }
    }

    private void join() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                JoinInfo info = BlazeHostClient.get().joinPublic(profile.hostSessionId);
                this.minecraft.execute(() -> {
                    this.minecraft.gui.setScreen(parent);
                    BlazeHostRuntime.get().bridge().connect(this.minecraft, parent, info.connectHost, info.connectPort, info.worldName);
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    this.statusText = e.getMessage();
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void act(Runnable action) {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                action.run();
                this.minecraft.execute(() -> this.minecraft.gui.setScreen(this.parent));
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    this.statusText = e.getMessage();
                    this.rebuildWidgets();
                });
            }
        });
    }
}
