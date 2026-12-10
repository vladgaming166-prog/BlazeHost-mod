package com.blazehost.client.gui;

import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.config.BlazeHostConfig;
import com.blazehost.core.model.AccountSettings;
import com.blazehost.core.model.FriendEntry;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostAccountScreen extends Screen {
    private final Screen parent;
    private AccountSettings remote = new AccountSettings();
    private final List<FriendEntry> blocked = new ArrayList<>();
    private StringWidget status;
    private boolean loaded;

    public BlazeHostAccountScreen(Screen parent) {
        super(Component.literal("Account"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        BlazeHostConfig config = BlazeHostClient.get().config();
        String username = BlazeHostClient.get().user() != null ? BlazeHostClient.get().user().username : "";
        this.addRenderableWidget(Widgets.title(this, this.font, 8));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 22, "Account  ·  " + username));
        int y = 40;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.notifications)
                .create(cx - 150, y, 300, 20, Component.literal("Client notifications"), (b, v) -> config.notifications = v));
        y += 22;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.notifyMessages)
                .create(cx - 150, y, 300, 20, Component.literal("New message notifications"), (b, v) -> config.notifyMessages = v));
        y += 22;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.notifyInvites)
                .create(cx - 150, y, 300, 20, Component.literal("Invitation notifications"), (b, v) -> config.notifyInvites = v));
        y += 22;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.notifyFriendOnline)
                .create(cx - 150, y, 300, 20, Component.literal("Friend online notifications"), (b, v) -> config.notifyFriendOnline = v));
        y += 22;
        this.addRenderableWidget(CycleButton.onOffBuilder(remote.onlineVisible)
                .create(cx - 150, y, 300, 20, Component.literal("Appear online"), (b, v) -> patch(s -> s.onlineVisible = v)));
        y += 22;
        this.addRenderableWidget(CycleButton.onOffBuilder(remote.allowInvites)
                .create(cx - 150, y, 300, 20, Component.literal("Allow world invitations"), (b, v) -> patch(s -> s.allowInvites = v)));
        y += 22;
        this.addRenderableWidget(CycleButton.onOffBuilder(remote.allowFriendRequests)
                .create(cx - 150, y, 300, 20, Component.literal("Allow friend requests"), (b, v) -> patch(s -> s.allowFriendRequests = v)));
        y += 24;
        this.status = Widgets.subtitle(this, this.font, y, "");
        this.addRenderableWidget(this.status);
        y += 16;
        for (FriendEntry entry : blocked) {
            if (y > this.height - 80) {
                break;
            }
            this.addRenderableWidget(Widgets.label(this.font, cx - 150, y, 200, "Blocked: " + entry.username));
            this.addRenderableWidget(Widgets.button(cx + 54, y, 96, 20, "Unblock", b -> unblock(entry.username)));
            y += 22;
        }
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 52, 148, 20, "Settings", b -> this.minecraft.gui.setScreen(new BlazeHostConfigScreen(this))));
        this.addRenderableWidget(Widgets.button(cx + 2, this.height - 52, 148, 20, "Log out", b -> {
            BlazeHostClient.get().logout();
            this.minecraft.gui.setScreen(new BlazeHostSetupScreen(this.parent));
        }));
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 300, 20, CommonComponents.GUI_DONE.getString(), b -> {
            BlazeHostClient.get().saveConfigQuietly();
            this.minecraft.gui.setScreen(this.parent);
        }));
        if (!loaded) {
            load();
        }
    }

    private void load() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                AccountSettings settings = BlazeHostClient.get().api().settings();
                List<FriendEntry> list = BlazeHostClient.get().api().blockedUsers();
                this.minecraft.execute(() -> {
                    this.remote = settings;
                    this.blocked.clear();
                    this.blocked.addAll(list);
                    this.loaded = true;
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    this.loaded = true;
                    if (this.status != null) {
                        this.status.setMessage(Component.literal(e.getMessage()));
                    }
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void patch(java.util.function.Consumer<AccountSettings> mutator) {
        mutator.accept(remote);
        BlazeHostClient.get().executor().execute(() -> {
            try {
                this.remote = BlazeHostClient.get().api().updateSettings(remote);
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    if (this.status != null) {
                        this.status.setMessage(Component.literal(e.getMessage()));
                    }
                });
            }
        });
    }

    private void unblock(String username) {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                BlazeHostClient.get().api().unblockUser(username);
                this.minecraft.execute(() -> {
                    this.loaded = false;
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    if (this.status != null) {
                        this.status.setMessage(Component.literal(e.getMessage()));
                    }
                });
            }
        });
    }
}
