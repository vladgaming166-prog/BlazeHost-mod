package com.blazehost.client.gui;

import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class BlazeHostCreateServerScreen extends Screen {
    private final Screen parent;
    private EditBox name;
    private EditBox description;
    private String visibility = "private";
    private String software = "paper";
    private String version = "26.3";
    private StringWidget status;
    private boolean busy;

    public BlazeHostCreateServerScreen(Screen parent) {
        super(Component.literal("Create Server"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = 20;
        this.addRenderableWidget(Widgets.title(this, this.font, y));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, y + 14, "Dedicated 24/7 Minecraft server"));
        this.name = new EditBox(this.font, cx - 150, y + 36, 300, 20, Component.literal("Server name"));
        this.name.setHint(Component.literal("Server name"));
        this.name.setMaxLength(48);
        this.addRenderableWidget(this.name);
        this.description = new EditBox(this.font, cx - 150, y + 60, 300, 20, Component.literal("Description"));
        this.description.setHint(Component.literal("Description (optional)"));
        this.description.setMaxLength(200);
        this.addRenderableWidget(this.description);
        this.addRenderableWidget(CycleButton.<String>builder(value -> Component.literal(value))
                .withValues("private", "public")
                .withInitialValue(this.visibility)
                .create(cx - 150, y + 84, 300, 20, Component.literal("Visibility"), (b, v) -> this.visibility = v));
        this.addRenderableWidget(CycleButton.<String>builder(value -> Component.literal(value))
                .withValues("paper", "vanilla", "fabric", "forge", "neoforge")
                .withInitialValue(this.software)
                .create(cx - 150, y + 108, 300, 20, Component.literal("Software"), (b, v) -> this.software = v));
        EditBox versionBox = new EditBox(this.font, cx - 150, y + 132, 300, 20, Component.literal("Minecraft version"));
        versionBox.setValue(this.version);
        versionBox.setResponder(text -> this.version = text);
        this.addRenderableWidget(versionBox);
        this.status = Widgets.subtitle(this, this.font, y + 160, "Creates a real dedicated server. Vanilla clients join with the IP.");
        this.addRenderableWidget(this.status);
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 52, 300, 20, busy ? "Creating..." : "Create Server", b -> create()));
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 300, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.setScreen(this.parent)));
        this.setInitialFocus(this.name);
    }

    private void create() {
        if (busy) {
            return;
        }
        String serverName = this.name.getValue() == null ? "" : this.name.getValue().trim();
        if (serverName.length() < 3) {
            this.status.setMessage(Component.literal("Enter a server name of at least 3 characters."));
            return;
        }
        busy = true;
        this.status.setMessage(Component.literal("Contacting BlazeHost cloud..."));
        JsonObject body = new JsonObject();
        body.addProperty("name", serverName);
        body.addProperty("description", this.description.getValue());
        body.addProperty("visibility", this.visibility);
        body.addProperty("software", this.software);
        body.addProperty("mcVersion", this.version);
        body.addProperty("maxPlayers", 20);
        body.addProperty("region", "auto");
        BlazeHostClient.get().executor().execute(() -> {
            try {
                BlazeHostClient.get().api().createCloudServer(body);
                this.minecraft.execute(() -> this.minecraft.setScreen(new BlazeHostServersScreen(this.parent)));
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    busy = false;
                    this.status.setMessage(Component.literal(e.getMessage()));
                    this.rebuildWidgets();
                });
            }
        });
    }
}
