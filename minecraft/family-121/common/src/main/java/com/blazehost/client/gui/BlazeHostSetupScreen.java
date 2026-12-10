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
    private EditBox confirm;
    private StringWidget status;
    private boolean registerMode = true;
    private boolean rememberMe = true;
    private boolean busy;

    public BlazeHostSetupScreen(Screen parent) {
        super(Component.literal("BlazeHost"));
        this.parent = parent;
        if (BlazeHostClient.get() != null) {
            this.rememberMe = BlazeHostClient.get().config().rememberMe;
        }
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = 24;
        this.addRenderableWidget(Widgets.title(this, this.font, y));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, y + 14, registerMode ? "Create a BlazeHost account" : "Sign in to BlazeHost"));
        this.username = new EditBox(this.font, cx - 100, y + 36, 200, 20, Component.literal("Username"));
        this.username.setMaxLength(16);
        this.username.setHint(Component.literal("Username"));
        this.addRenderableWidget(this.username);
        this.password = new EditBox(this.font, cx - 100, y + 60, 200, 20, Component.literal("Password"));
        this.password.setMaxLength(128);
        this.password.setHint(Component.literal("Password"));
        this.password.setFormatter((text, unused) -> Component.literal("*".repeat(Math.min(text.length(), 32))).getVisualOrderText());
        this.addRenderableWidget(this.password);
        this.confirm = new EditBox(this.font, cx - 100, y + 84, 200, 20, Component.literal("Confirm password"));
        this.confirm.setMaxLength(128);
        this.confirm.setHint(Component.literal("Confirm password"));
        this.confirm.setFormatter((text, unused) -> Component.literal("*".repeat(Math.min(text.length(), 32))).getVisualOrderText());
        this.confirm.setEditable(this.registerMode);
        this.addRenderableWidget(this.confirm);
        this.addRenderableWidget(CycleButton.onOffBuilder(this.registerMode)
                .create(cx - 100, y + 108, 200, 20, Component.literal("Create account"), (button, value) -> {
                    this.registerMode = value;
                    this.rebuildWidgets();
                }));
        this.addRenderableWidget(CycleButton.onOffBuilder(this.rememberMe)
                .create(cx - 100, y + 132, 200, 20, Component.literal("Remember me"), (button, value) -> this.rememberMe = value));
        this.status = Widgets.subtitle(this, this.font, y + 156, "");
        this.addRenderableWidget(this.status);
        this.addRenderableWidget(Button.builder(Component.literal(busy ? "Please wait..." : (this.registerMode ? "Register" : "Log in")), button -> submit())
                .bounds(cx - 100, y + 176, 200, 20).build());
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> this.minecraft.setScreen(this.parent))
                .bounds(cx - 100, y + 200, 200, 20).build());
        this.setInitialFocus(this.username);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 257 || keyCode == 335) {
            submit();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void submit() {
        if (busy) {
            return;
        }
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
        if (this.registerMode && !pass.equals(this.confirm.getValue())) {
            this.status.setMessage(Component.literal("Passwords do not match."));
            return;
        }
        this.status.setMessage(Component.literal("Connecting..."));
        this.busy = true;
        BlazeHostClient.get().config().rememberMe = this.rememberMe;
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
                this.minecraft.execute(() -> this.minecraft.setScreen(new BlazeHostMenuScreen(this.parent)));
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    this.busy = false;
                    this.status.setMessage(Component.literal(e.getMessage()));
                    this.rebuildWidgets();
                });
            }
        });
    }
}
