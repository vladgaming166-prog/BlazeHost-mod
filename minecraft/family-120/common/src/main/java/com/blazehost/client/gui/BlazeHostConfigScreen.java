package com.blazehost.client.gui;

import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.config.BlazeHostConfig;
import com.blazehost.core.model.RelayPreference;
import com.blazehost.core.model.Visibility;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class BlazeHostConfigScreen extends Screen {
    private final Screen parent;

    public BlazeHostConfigScreen(Screen parent) {
        super(Component.literal("BlazeHost Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        BlazeHostConfig config = BlazeHostClient.get().config();
        int cx = this.width / 2;
        int y = 24;
        this.addRenderableWidget(Widgets.title(this, this.font, y));
        y += 28;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.notifications)
                .create(cx - 150, y, 300, 20, Component.literal("Notifications"), (b, v) -> config.notifications = v));
        y += 24;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.notifyMessages)
                .create(cx - 150, y, 300, 20, Component.literal("Message notifications"), (b, v) -> config.notifyMessages = v));
        y += 24;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.notifyInvites)
                .create(cx - 150, y, 300, 20, Component.literal("Invitation notifications"), (b, v) -> config.notifyInvites = v));
        y += 24;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.autoAcceptInvitesFromFriends)
                .create(cx - 150, y, 300, 20, Component.literal("Auto-accept friend invites"), (b, v) -> config.autoAcceptInvitesFromFriends = v));
        y += 24;
        this.addRenderableWidget(CycleButton.<Visibility>builder(value -> Component.literal(value.name().toLowerCase()))
                .withValues(Visibility.PRIVATE, Visibility.PUBLIC)
                .withInitialValue(config.defaultVisibility)
                .create(cx - 150, y, 300, 20, Component.literal("Default visibility"), (b, v) -> config.defaultVisibility = v));
        y += 24;
        EditBox max = new EditBox(this.font, cx - 150, y, 300, 20, Component.literal("Default max players"));
        max.setValue(Integer.toString(config.defaultMaxPlayers));
        max.setResponder(text -> {
            try {
                config.defaultMaxPlayers = Math.max(2, Math.min(32, Integer.parseInt(text)));
            } catch (NumberFormatException ignored) {
            }
        });
        this.addRenderableWidget(max);
        y += 24;
        this.addRenderableWidget(CycleButton.<RelayPreference>builder(value -> Component.literal(value.name().toLowerCase().replace('_', ' ')))
                .withValues(RelayPreference.ALWAYS_RELAY, RelayPreference.RELAY_FALLBACK, RelayPreference.DIRECT_ONLY)
                .withInitialValue(config.relayPreference)
                .create(cx - 150, y, 300, 20, Component.literal("Relay preference"), (b, v) -> config.relayPreference = v));
        y += 24;
        this.addRenderableWidget(CycleButton.onOffBuilder(config.sharePresenceLocation)
                .create(cx - 150, y, 300, 20, Component.literal("Share world/server with friends"), (b, v) -> config.sharePresenceLocation = v));
        y += 24;
        EditBox api = new EditBox(this.font, cx - 150, y, 300, 20, Component.literal("API URL"));
        api.setValue(config.apiBaseUrl);
        api.setMaxLength(200);
        api.setResponder(text -> config.apiBaseUrl = text);
        this.addRenderableWidget(api);
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 300, 20, CommonComponents.GUI_DONE.getString(), b -> {
            BlazeHostClient.get().saveConfigQuietly();
            this.minecraft.setScreen(this.parent);
        }));
    }
}
