package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.JoinInfo;
import com.blazehost.core.util.AccessCodes;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class BlazeHostCodeScreen extends Screen {
    private final Screen parent;
    private EditBox code;
    private StringWidget status;

    public BlazeHostCodeScreen(Screen parent) {
        super(Component.literal("Enter Code"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, this.height / 4));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, this.height / 4 + 14, "Enter a 6-character private access code"));
        this.code = new EditBox(this.font, cx - 50, this.height / 4 + 40, 100, 20, Component.literal("Code"));
        this.code.setMaxLength(6);
        this.code.setHint(Component.literal("XXXXXX"));
        this.addRenderableWidget(this.code);
        this.status = Widgets.subtitle(this, this.font, this.height / 4 + 68, "");
        this.addRenderableWidget(this.status);
        this.addRenderableWidget(Widgets.button(cx - 100, this.height / 4 + 92, 200, 20, "Join", b -> join()));
        this.addRenderableWidget(Widgets.button(cx - 100, this.height / 4 + 116, 200, 20, CommonComponents.GUI_CANCEL.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        this.setInitialFocus(this.code);
    }

    private void join() {
        String value = this.code.getValue().trim().toUpperCase();
        if (!AccessCodes.isValid(value)) {
            this.status.setMessage(Component.literal("Enter a valid 6-character access code."));
            return;
        }
        this.status.setMessage(Component.literal("Checking code..."));
        BlazeHostClient.get().executor().execute(() -> {
            try {
                JoinInfo info = BlazeHostClient.get().joinByCode(value);
                this.minecraft.execute(() -> BlazeHostRuntime.get().bridge().connect(this.minecraft, this, info.connectHost, info.connectPort, info.worldName));
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Could not join with that code." : e.getMessage();
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(message)));
            }
        });
    }
}
