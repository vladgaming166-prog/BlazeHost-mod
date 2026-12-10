package com.blazehost.client.gui;

import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.ChatMessage;
import com.blazehost.core.model.Conversation;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostMessagesScreen extends Screen {
    private final Screen parent;
    private String withUser;
    private final List<Conversation> conversations = new ArrayList<>();
    private final List<ChatMessage> messages = new ArrayList<>();
    private EditBox compose;
    private StringWidget status;
    private String composeValue = "";
    private String statusText = "";
    private boolean loaded;
    private boolean sending;

    public BlazeHostMessagesScreen(Screen parent) {
        this(parent, null);
    }

    public BlazeHostMessagesScreen(Screen parent, String withUser) {
        super(Component.literal("Messages"));
        this.parent = parent;
        this.withUser = withUser;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 8));
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 22, this.withUser == null ? "Private messages" : "Chat with " + this.withUser));
        this.status = Widgets.subtitle(this, this.font, 36, this.statusText);
        this.addRenderableWidget(this.status);
        int y = 52;
        if (this.withUser == null) {
            if (loaded && conversations.isEmpty()) {
                this.addRenderableWidget(Widgets.subtitle(this, this.font, y, "No conversations yet. Open a friend and click Msg."));
            }
            int shown = 0;
            for (Conversation conversation : conversations) {
                if (shown >= 8) {
                    break;
                }
                String label = conversation.username
                        + (conversation.unread > 0 ? "  (" + conversation.unread + " new)" : "")
                        + (conversation.online ? "  online" : "");
                this.addRenderableWidget(Widgets.button(cx - 150, y, 300, 20, truncate(label, 36), b -> {
                    this.withUser = conversation.username;
                    this.loaded = false;
                    this.rebuildWidgets();
                }));
                y += 22;
                shown++;
            }
        } else {
            int shown = Math.min(8, messages.size());
            int start = Math.max(0, messages.size() - shown);
            if (loaded && messages.isEmpty()) {
                this.addRenderableWidget(Widgets.subtitle(this, this.font, y, "No messages yet. Say hello."));
                y += 16;
            }
            for (int i = start; i < messages.size(); i++) {
                ChatMessage message = messages.get(i);
                String prefix = message.mine ? "You: " : message.fromUsername + ": ";
                this.addRenderableWidget(Widgets.label(this.font, cx - 150, y, 300, truncate(prefix + message.body.replace('\n', ' '), 42)));
                y += 14;
            }
            this.compose = new EditBox(this.font, cx - 150, this.height - 52, 230, 20, Component.literal("Message"));
            this.compose.setMaxLength(4000);
            this.compose.setHint(Component.literal("Message  ·  Enter to send"));
            this.compose.setValue(this.composeValue);
            this.compose.setResponder(text -> this.composeValue = text);
            this.addRenderableWidget(this.compose);
            this.addRenderableWidget(Widgets.button(cx + 84, this.height - 52, 66, 20, "Send", b -> send()));
            this.setInitialFocus(this.compose);
        }
        this.addRenderableWidget(Widgets.button(cx - 150, this.height - 28, 148, 20, this.withUser == null ? CommonComponents.GUI_DONE.getString() : "Back", b -> {
            if (this.withUser != null) {
                this.withUser = null;
                this.loaded = false;
                this.rebuildWidgets();
            } else {
                this.minecraft.setScreen(this.parent);
            }
        }));
        this.addRenderableWidget(Widgets.button(cx + 2, this.height - 28, 148, 20, "Refresh", b -> reload()));
        if (!loaded) {
            reload();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.compose != null && this.compose.isFocused() && (keyCode == 257 || keyCode == 335)) {
            if ((modifiers & 1) != 0) {
                this.composeValue = (this.composeValue == null ? "" : this.composeValue) + "\n";
                this.compose.setValue(this.composeValue);
                return true;
            }
            send();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void send() {
        if (this.withUser == null || sending) {
            return;
        }
        String body = this.composeValue == null ? "" : this.composeValue.trim();
        if (body.isEmpty()) {
            return;
        }
        sending = true;
        setStatus("Sending...");
        BlazeHostClient.get().executor().execute(() -> {
            try {
                BlazeHostClient.get().sendMessage(this.withUser, body);
                List<ChatMessage> updated = BlazeHostClient.get().messages(this.withUser);
                this.minecraft.execute(() -> {
                    messages.clear();
                    messages.addAll(updated);
                    this.composeValue = "";
                    sending = false;
                    loaded = true;
                    setStatus("Sent.");
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    sending = false;
                    setStatus(e.getMessage());
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void reload() {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                if (this.withUser == null) {
                    List<Conversation> updated = BlazeHostClient.get().conversations();
                    this.minecraft.execute(() -> {
                        conversations.clear();
                        conversations.addAll(updated);
                        loaded = true;
                        setStatus(updated.isEmpty() ? "" : updated.size() + " conversations");
                        this.rebuildWidgets();
                    });
                } else {
                    List<ChatMessage> updated = BlazeHostClient.get().messages(this.withUser);
                    this.minecraft.execute(() -> {
                        messages.clear();
                        messages.addAll(updated);
                        loaded = true;
                        setStatus("");
                        this.rebuildWidgets();
                    });
                }
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    loaded = true;
                    setStatus(e.getMessage());
                    this.rebuildWidgets();
                });
            }
        });
    }

    private void setStatus(String text) {
        this.statusText = text == null ? "" : text;
        if (this.status != null) {
            this.status.setMessage(Component.literal(this.statusText));
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
