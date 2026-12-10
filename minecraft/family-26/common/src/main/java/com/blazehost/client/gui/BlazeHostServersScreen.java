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
        this.addRenderableWidget(Widgets.button(cx - 100, 58, 200, 20, "CREATE SERVER", b -> this.minecraft.gui.setScreen(new BlazeHostCreateServerScreen(this))));
        int y = 86;
        if (loaded && servers.isEmpty()) {
            String detail = statusPayload != null && statusPayload.error != null
                    ? "Cloud hosting is not provisioned on this API yet."
                    : "You have no cloud servers.";
            this.addRenderableWidget(Widgets.subtitle(this, this.font, y, detail));
        }
        for (CloudServer server : servers) {
            if (y > this.height - 60) {
                break;
            }
            String line = server.name + "  " + (server.status == null ? "?" : server.status)
                    + (server.hostname != null ? "  " + server.hostname : "");
            this.addRenderableWidget(Widgets.label(this.font, cx - 150, y, 300, line));
            y += 16;
        }
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 300, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (!loaded) {
            BlazeHostClient.get().executor().execute(() -> {
                try {
                    CloudStatus cloud = BlazeHostClient.get().api().cloudStatus();
                    List<CloudServer> list = BlazeHostClient.get().api().cloudServers();
                    this.minecraft.execute(() -> {
                        statusPayload = cloud;
                        servers.clear();
                        servers.addAll(list);
                        loaded = true;
                        statusText = cloud.available ? "Hosting node online." : (cloud.error == null ? "Unavailable." : "Needs a hosting node.");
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
}
