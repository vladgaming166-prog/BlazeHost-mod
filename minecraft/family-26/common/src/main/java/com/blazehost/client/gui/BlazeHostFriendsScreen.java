package com.blazehost.client.gui;

import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.FriendEntry;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostFriendsScreen extends Screen {
    private final Screen parent;
    private final List<FriendEntry> friends = new ArrayList<>();
    private EditBox addBox;
    private EditBox search;
    private StringWidget status;

    public BlazeHostFriendsScreen(Screen parent) {
        super(Component.literal("BlazeHost Friends"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 12));
        long accepted = friends.stream().filter(f -> "accepted".equals(f.status)).count();
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 26, accepted + " friends"));
        this.addBox = new EditBox(this.font, cx - 154, 42, 140, 20, Component.literal("Add friend"));
        this.addBox.setHint(Component.literal("BlazeHost username"));
        this.addRenderableWidget(this.addBox);
        this.addRenderableWidget(Widgets.button(cx - 10, 42, 60, 20, "Add", b -> addFriend()));
        this.search = new EditBox(this.font, cx + 54, 42, 100, 20, Component.literal("Search"));
        this.search.setHint(Component.literal("Search"));
        this.search.setResponder(text -> this.rebuildWidgets());
        this.addRenderableWidget(this.search);
        this.status = Widgets.subtitle(this, this.font, 66, "");
        this.addRenderableWidget(this.status);
        String query = this.search.getValue() == null ? "" : this.search.getValue().toLowerCase();
        int y = 84;
        int shown = 0;
        for (FriendEntry friend : friends) {
            if (!query.isEmpty() && (friend.username == null || !friend.username.toLowerCase().contains(query))) {
                continue;
            }
            if (shown >= 7) {
                break;
            }
            String label = friend.username + "  " + friend.status
                    + (friend.online ? "  online" : "  offline")
                    + (friend.location != null && !friend.location.isBlank() ? "  " + friend.location : "");
            this.addRenderableWidget(Widgets.button(cx - 154, y, 188, 20, label, b -> {}));
            if ("pending".equals(friend.status) && friend.incoming) {
                this.addRenderableWidget(Widgets.button(cx + 38, y, 50, 20, "Accept", b -> act(() -> BlazeHostClient.get().api().acceptFriend(friend.id))));
                this.addRenderableWidget(Widgets.button(cx + 92, y, 62, 20, "Decline", b -> act(() -> BlazeHostClient.get().api().declineFriend(friend.id))));
            } else if ("accepted".equals(friend.status)) {
                this.addRenderableWidget(Widgets.button(cx + 38, y, 50, 20, "Remove", b -> act(() -> BlazeHostClient.get().api().removeFriend(friend.id))));
                this.addRenderableWidget(Widgets.button(cx + 92, y, 62, 20, "Block", b -> act(() -> BlazeHostClient.get().api().blockUser(friend.username))));
            }
            y += 22;
            shown++;
        }
        this.addRenderableWidget(Widgets.button(cx - 154, this.height - 28, 308, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.gui.setScreen(this.parent)));
        if (friends.isEmpty()) {
            reload();
        }
    }

    private void addFriend() {
        String username = this.addBox.getValue() == null ? "" : this.addBox.getValue().trim();
        act(() -> BlazeHostClient.get().addFriend(username));
    }

    private void act(Runnable action) {
        BlazeHostClient.get().executor().execute(() -> {
            try {
                action.run();
                List<FriendEntry> updated = BlazeHostClient.get().friends();
                this.minecraft.execute(() -> {
                    friends.clear();
                    friends.addAll(updated);
                    this.status.setMessage(Component.literal("Friends updated."));
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Could not update friends." : e.getMessage();
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(message)));
            }
        });
    }

    private void reload() {
        act(() -> {});
    }
}
