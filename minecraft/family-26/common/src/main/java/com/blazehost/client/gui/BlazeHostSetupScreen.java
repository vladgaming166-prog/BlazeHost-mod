package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.util.Usernames;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class BlazeHostSetupScreen extends Screen {
    private final Screen parent;
    private EditBox username;
    private EditBox password;
    private EditBox apiUrl;
    private StringWidget status;
    private boolean registerMode = true;

    public BlazeHostSetupScreen(Screen parent) {
        super(Component.literal("BlazeHost"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = this.height / 6;
        this.addRenderableWidget(Widgets.title(this, this.font, y));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, y + 14, "Choose a unique BlazeHost username"));
        this.username = new EditBox(this.font, cx - 100, y + 40, 200, 20, Component.literal("Username"));
        this.username.setMaxLength(16);
        this.username.setHint(Component.literal("Username"));
        this.addRenderableWidget(this.username);
        this.password = new EditBox(this.font, cx - 100, y + 68, 200, 20, Component.literal("Password"));
        this.password.setMaxLength(128);
        this.password.setHint(Component.literal("Password"));
        this.addRenderableWidget(this.password);
        this.apiUrl = new EditBox(this.font, cx - 100, y + 96, 200, 20, Component.literal("API URL"));
        this.apiUrl.setMaxLength(200);
        String currentApi = BlazeHostClient.get().config().apiBaseUrl;
        this.apiUrl.setValue(currentApi == null || currentApi.isBlank() ? "auto" : currentApi);
        this.apiUrl.setHint(Component.literal("API URL (auto)"));
        this.addRenderableWidget(this.apiUrl);
        this.addRenderableWidget(CycleButton.onOffBuilder(this.registerMode)
                .create(cx - 100, y + 120, 200, 20, Component.literal("Create account"), (button, value) -> this.registerMode = value));
        this.status = Widgets.subtitle(this, this.font, y + 144, "");
        this.addRenderableWidget(this.status);
        this.addRenderableWidget(Button.builder(Component.literal(this.registerMode ? "Register" : "Log in"), button -> submit())
                .bounds(cx - 100, y + 168, 200, 20).build());
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> this.minecraft.gui.setScreen(this.parent))
                .bounds(cx - 100, y + 192, 200, 20).build());
        this.setInitialFocus(this.username);
    }

    private void submit() {
        String name = this.username.getValue();
        String error = Usernames.validate(name);
        if (error != null) {
            this.status.setMessage(Component.literal(error));
            return;
        }
        String pass = this.password.getValue();
        if (pass.length() < 8) {
            this.status.setMessage(Component.literal("Password must be at least 8 characters."));
            return;
        }
        this.status.setMessage(Component.literal("Connecting..."));
        String server = this.apiUrl.getValue().isBlank() ? "auto" : this.apiUrl.getValue().trim();
        BlazeHostClient.get().config().apiBaseUrl = server;
        BlazeHostClient.get().saveConfigQuietly();
        BlazeHostClient.get().executor().execute(() -> {
            try {
                if (this.registerMode) {
                    var kind = BlazeHostRuntime.get().detectAccountKind(this.minecraft);
                    String uuid = this.minecraft.getUser() != null ? String.valueOf(this.minecraft.getUser().getProfileId()) : null;
                    String mcName = this.minecraft.getUser() != null ? this.minecraft.getUser().getName() : null;
                    BlazeHostClient.get().register(name, pass, kind, uuid, mcName);
                } else {
                    BlazeHostClient.get().login(name, pass);
                }
                this.minecraft.execute(() -> this.minecraft.gui.setScreen(new BlazeHostMenuScreen(this.parent)));
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            }
        });
    }
}
