package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.HostSession;
import com.blazehost.core.model.HostSettings;
import com.blazehost.core.model.Visibility;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class BlazeHostHostScreen extends Screen {
    private final Screen parent;
    private HostSettings settings = new HostSettings();
    private StringWidget status;
    private StringWidget codeLine;

    public BlazeHostHostScreen(Screen parent) {
        super(Component.literal("BlazeHost Hosting"));
        this.parent = parent;
        BlazeHostClient client = BlazeHostClient.get();
        this.settings.visibility = client.config().defaultVisibility;
        this.settings.maxPlayers = client.config().defaultMaxPlayers;
        this.settings.relayPreference = client.config().relayPreference;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = 20;
        this.addRenderableWidget(Widgets.title(this, this.font, y));
        HostSession hosting = BlazeHostClient.get().hosting();
        this.codeLine = Widgets.subtitle(this, this.font, y + 14, statusText(hosting));
        this.addRenderableWidget(this.codeLine);
        int row = y + 36;
        this.addRenderableWidget(CycleButton.<Visibility>builder(value -> Component.literal(value == Visibility.PUBLIC ? "Public World" : "Private World"))
                .withValues(Visibility.PRIVATE, Visibility.PUBLIC)
                .withInitialValue(settings.visibility)
                .create(cx - 150, row, 300, 20, Component.literal("Visibility"), (button, value) -> {
                    settings.visibility = value;
                    if (BlazeHostClient.get().isHosting()) {
                        BlazeHostClient.get().executor().execute(() -> BlazeHostClient.get().setVisibility(value));
                    }
                }));
        row += 24;
        EditBox maxPlayers = new EditBox(this.font, cx - 150, row, 300, 20, Component.literal("Max players"));
        maxPlayers.setValue(Integer.toString(settings.maxPlayers));
        maxPlayers.setResponder(text -> {
            try {
                settings.maxPlayers = Math.max(2, Math.min(32, Integer.parseInt(text)));
            } catch (NumberFormatException ignored) {
            }
        });
        this.addRenderableWidget(maxPlayers);
        row += 24;
        this.addRenderableWidget(CycleButton.onOffBuilder(settings.friendsOnly)
                .create(cx - 150, row, 148, 20, Component.literal("Friends only"), (b, v) -> settings.friendsOnly = v));
        this.addRenderableWidget(CycleButton.onOffBuilder(settings.allowOffline)
                .create(cx + 2, row, 148, 20, Component.literal("Allow cracked"), (b, v) -> settings.allowOffline = v));
        row += 24;
        this.addRenderableWidget(CycleButton.onOffBuilder(settings.allowPremium)
                .create(cx - 150, row, 148, 20, Component.literal("Allow premium"), (b, v) -> settings.allowPremium = v));
        this.addRenderableWidget(CycleButton.onOffBuilder(settings.chatEnabled)
                .create(cx + 2, row, 148, 20, Component.literal("Chat"), (b, v) -> settings.chatEnabled = v));
        row += 24;
        this.addRenderableWidget(CycleButton.onOffBuilder(settings.pvpEnabled)
                .create(cx - 150, row, 148, 20, Component.literal("PvP"), (b, v) -> settings.pvpEnabled = v));
        this.addRenderableWidget(CycleButton.onOffBuilder(settings.playerDamageEnabled)
                .create(cx + 2, row, 148, 20, Component.literal("Player damage"), (b, v) -> settings.playerDamageEnabled = v));
        row += 28;
        this.status = Widgets.subtitle(this, this.font, row, "");
        this.addRenderableWidget(this.status);
        row += 18;
        if (BlazeHostClient.get().isHosting()) {
            this.addRenderableWidget(Widgets.button(cx - 150, row, 148, 20, "Regenerate Code", b -> regenerate()));
            this.addRenderableWidget(Widgets.button(cx + 2, row, 148, 20, "Stop Hosting", b -> stop()));
        } else {
            this.addRenderableWidget(Widgets.button(cx - 150, row, 300, 20, "START HOSTING", b -> start()));
        }
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 300, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.setScreen(this.parent)));
    }

    private String statusText(HostSession hosting) {
        if (hosting == null) {
            return "Not hosting";
        }
        String code = hosting.accessCode == null ? "------" : hosting.accessCode;
        return "Hosting " + hosting.playerCount + "/" + hosting.maxPlayers + "  code " + code;
    }

    private void start() {
        this.status.setMessage(Component.literal("Starting host..."));
        try {
            int port = BlazeHostRuntime.get().hosting().ensureLan(this.minecraft);
            if (port <= 0) {
                this.status.setMessage(Component.literal("Minecraft could not open this world to LAN."));
                return;
            }
        } catch (ApiException e) {
            this.status.setMessage(Component.literal(e.getMessage()));
            return;
        }
        BlazeHostClient.get().executor().execute(() -> {
            try {
                HostSession session = BlazeHostRuntime.get().hosting().start(this.minecraft, settings.copy());
                this.minecraft.execute(() -> {
                    this.status.setMessage(Component.literal("Host started"));
                    this.rebuildWidgets();
                    this.codeLine.setMessage(Component.literal(statusText(session)));
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Could not start hosting." : e.getMessage();
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(message)));
            }
        });
    }

    private void stop() {
        BlazeHostRuntime.get().hosting().stop(this.minecraft);
        this.rebuildWidgets();
    }

    private void regenerate() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                HostSession session = BlazeHostClient.get().regenerateCode();
                this.minecraft.execute(() -> {
                    this.codeLine.setMessage(Component.literal(statusText(session)));
                    this.status.setMessage(Component.literal("New code generated"));
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            }
        });
    }
}
