package com.blazehost.client.gui;

import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.CloudServer;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostConsoleScreen extends Screen {
    private final Screen parent;
    private final CloudServer server;
    private final List<String> lines = new ArrayList<>();
    private EditBox command;
    private String statusText = "Loading console...";
    private boolean sending;
    private int ticks;

    public BlazeHostConsoleScreen(Screen parent, CloudServer server) {
        super(Component.literal("Server Console"));
        this.parent = parent;
        this.server = server;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 8));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 22, server.name + "  ·  type commands below"));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 34, statusText));
        int logTop = 50;
        int logBottom = this.height - 56;
        int visible = Math.max(4, (logBottom - logTop) / 12);
        List<String> shown = lines.size() <= visible ? lines : lines.subList(lines.size() - visible, lines.size());
        int y = logTop;
        if (shown.isEmpty()) {
            this.addRenderableWidget(Widgets.label(this.font, cx - 154, y, 308, "(no output yet — wait for the server to start)"));
        }
        for (String line : shown) {
            this.addRenderableWidget(Widgets.label(this.font, cx - 154, y, 308, truncate(line, 52)));
            y += 12;
        }
        this.command = new EditBox(this.font, cx - 154, this.height - 52, 232, 20, Component.literal("Command"));
        this.command.setMaxLength(500);
        this.command.setHint(Component.literal("say Hello  ·  Enter to send"));
        this.addRenderableWidget(this.command);
        this.addRenderableWidget(Widgets.button(cx + 82, this.height - 52, 72, 20, "SEND", b -> send()));
        this.addRenderableWidget(Widgets.button(cx - 154, this.height - 28, 150, 20, "Refresh", b -> reload()));
        this.addRenderableWidget(Widgets.button(cx + 4, this.height - 28, 150, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        this.setInitialFocus(this.command);
        if (lines.isEmpty() && "Loading console...".equals(statusText)) {
            reload();
        }
    }

    @Override
    public void tick() {
        super.tick();
        ticks++;
        if (ticks % 40 == 0 && !sending) {
            reload();
        }
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (this.command != null && this.command.isFocused() && (event.key() == 257 || event.key() == 335)) {
            send();
            return true;
        }
        return super.keyPressed(event);
    }

    private void send() {
        if (sending || this.command == null) {
            return;
        }
        String value = this.command.getValue() == null ? "" : this.command.getValue().trim();
        if (value.isEmpty()) {
            return;
        }
        sending = true;
        this.command.setValue("");
        statusText = "Sending...";
        BlazeHostClient.get().executor().execute(() -> {
            try {
                BlazeHostClient.get().api().sendCloudCommand(server.id, value);
                List<String> next = BlazeHostClient.get().api().cloudConsole(server.id);
                this.minecraft.execute(() -> {
                    sending = false;
                    lines.clear();
                    lines.addAll(next);
                    statusText = "Sent. Output updates every couple of seconds.";
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    sending = false;
                    statusText = e.getMessage();
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void reload() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                List<String> next = BlazeHostClient.get().api().cloudConsole(server.id);
                this.minecraft.execute(() -> {
                    lines.clear();
                    lines.addAll(next);
                    if (!statusText.startsWith("Sent") && !statusText.startsWith("Sending")) {
                        statusText = next.isEmpty() ? "Waiting for server output..." : next.size() + " log lines.";
                    }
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

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
