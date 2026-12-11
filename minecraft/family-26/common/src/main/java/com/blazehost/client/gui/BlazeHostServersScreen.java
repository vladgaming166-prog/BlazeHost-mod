package com.blazehost.client.gui;

import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.CloudServer;
import com.blazehost.core.model.CloudStatus;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostServersScreen extends Screen {
    private final Screen parent;
    private CloudStatus statusPayload;
    private final List<CloudServer> servers = new ArrayList<>();
    private StringWidget status;
    private String statusText = "Loading...";
    private boolean loaded;

    public BlazeHostServersScreen(Screen parent) {
        super(Component.literal("My Servers"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 12));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 26, "24/7 cloud servers"));
        this.status = Widgets.subtitle(this, this.font, 42, statusText);
        this.addRenderableWidget(this.status);
        this.addRenderableWidget(Widgets.button(cx - 154, 58, 150, 20, "CREATE SERVER", b -> this.minecraft.gui.setScreen(new BlazeHostCreateServerScreen(this))));
        this.addRenderableWidget(Widgets.button(cx + 4, 58, 150, 20, "Refresh", b -> {
            loaded = false;
            this.rebuildWidgets();
        }));
        int y = 86;
        if (loaded && servers.isEmpty()) {
            this.addRenderableWidget(Widgets.subtitle(this, this.font, y, "No servers yet. Click CREATE SERVER."));
        }
        int shown = 0;
        for (CloudServer server : servers) {
            if (shown >= 4 || y > this.height - 80) {
                break;
            }
            String line = server.name + "  " + (server.status == null ? "?" : server.status)
                    + (server.joinCode != null && !server.joinCode.isBlank() ? "  code " + server.joinCode : "")
                    + (server.hostname != null ? "  " + server.hostname : "");
            this.addRenderableWidget(Widgets.label(this.font, cx - 154, y, 308, truncate(line, 42)));
            y += 16;
            this.addRenderableWidget(Widgets.button(cx - 154, y, 58, 20, "START", b -> act(() -> BlazeHostClient.get().api().startCloudServer(server.id))));
            this.addRenderableWidget(Widgets.button(cx - 92, y, 58, 20, "STOP", b -> act(() -> BlazeHostClient.get().api().stopCloudServer(server.id))));
            this.addRenderableWidget(Widgets.button(cx - 30, y, 72, 20, "CONSOLE", b -> this.minecraft.gui.setScreen(new BlazeHostConsoleScreen(this, server))));
            this.addRenderableWidget(Widgets.button(cx + 46, y, 64, 20, "COPY IP", b -> copyIp(server)));
            this.addRenderableWidget(Widgets.button(cx + 114, y, 40, 20, "DEL", b -> act(() -> BlazeHostClient.get().api().deleteCloudServer(server.id))));
            y += 24;
            shown++;
        }
        this.addRenderableWidget(Widgets.button(cx - 154, this.height - 28, 308, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (!loaded) {
            reload();
        }
    }

    private void copyIp(CloudServer server) {
        String ip = server.joinCode != null && !server.joinCode.isBlank()
                ? server.joinCode
                : (server.hostname == null || server.hostname.isBlank() ? "" : server.hostname);
        if (ip.isEmpty()) {
            statusText = "No join code yet — wait for the server to finish starting.";
            this.rebuildWidgets();
            return;
        }
        try {
            this.minecraft.keyboardHandler.setClipboard(ip);
        } catch (Exception ignored) {
        }
        statusText = "IP copied: " + ip;
        this.rebuildWidgets();
    }

    private void act(Runnable action) {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                action.run();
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

    private void reload() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                CloudStatus cloud = BlazeHostClient.get().api().cloudStatus();
                List<CloudServer> list = BlazeHostClient.get().api().cloudServers();
                this.minecraft.execute(() -> {
                    statusPayload = cloud;
                    servers.clear();
                    servers.addAll(list);
                    loaded = true;
                    if (statusText.startsWith("IP copied")) {
                        this.rebuildWidgets();
                        return;
                    }
                    statusText = cloud.available ? (list.isEmpty() ? "Ready. Create a server." : list.size() + " server(s).") : "Starting hosting runtime...";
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

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
