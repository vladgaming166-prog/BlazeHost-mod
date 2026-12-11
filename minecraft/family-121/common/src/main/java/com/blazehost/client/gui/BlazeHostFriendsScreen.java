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
import java.util.Locale;

public class BlazeHostFriendsScreen extends Screen {
    private final Screen parent;
    private final List<FriendEntry> friends = new ArrayList<>();
    private EditBox addBox;
    private EditBox search;
    private StringWidget status;
    private String addValue = "";
    private String searchValue = "";
    private String statusText = "Loading friends...";
    private boolean loaded;
    private boolean loading;
    private int page;

    public BlazeHostFriendsScreen(Screen parent) {
        super(Component.literal("Friends"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 8));
        long online = friends.stream().filter(f -> "accepted".equals(f.status) && f.online).count();
        long accepted = friends.stream().filter(f -> "accepted".equals(f.status)).count();
        this.addRenderableWidget(Widgets.subtitle(this, this.font, 22, online + " online  ·  " + accepted + " friends"));

        this.addBox = new EditBox(this.font, cx - 154, 38, 168, 20, Component.literal("Add friend"));
        this.addBox.setHint(Component.literal("BlazeHost username"));
        this.addBox.setMaxLength(16);
        this.addBox.setValue(this.addValue);
        this.addBox.setResponder(text -> this.addValue = text);
        this.addRenderableWidget(this.addBox);
        this.addRenderableWidget(Widgets.button(cx + 18, 38, 50, 20, "Add", b -> addFriend()));
        this.addRenderableWidget(Widgets.button(cx + 72, 38, 82, 20, "Refresh", b -> reload(true)));

        this.search = new EditBox(this.font, cx - 154, 62, 308, 20, Component.literal("Search"));
        this.search.setHint(Component.literal("Search friends"));
        this.search.setMaxLength(32);
        this.search.setValue(this.searchValue);
        this.search.setResponder(text -> this.searchValue = text == null ? "" : text);
        this.addRenderableWidget(this.search);

        this.status = Widgets.subtitle(this, this.font, 86, this.statusText);
        this.addRenderableWidget(this.status);

        String query = this.searchValue.toLowerCase(Locale.ROOT);
        List<FriendEntry> visible = new ArrayList<>();
        for (FriendEntry friend : friends) {
            if (!query.isEmpty() && (friend.username == null || !friend.username.toLowerCase(Locale.ROOT).contains(query))) {
                continue;
            }
            visible.add(friend);
        }
        int perPage = Math.max(4, (this.height - 160) / 22);
        int maxPage = Math.max(0, (visible.size() - 1) / perPage);
        if (this.page > maxPage) {
            this.page = maxPage;
        }
        int start = this.page * perPage;
        int y = 102;
        if (loaded && visible.isEmpty()) {
            this.addRenderableWidget(Widgets.subtitle(this, this.font, y, friends.isEmpty() ? "No friends yet. Type a BlazeHost username and click Add." : "No friends match that search."));
        }
        for (int i = start; i < visible.size() && i < start + perPage; i++) {
            FriendEntry friend = visible.get(i);
            this.addRenderableWidget(Widgets.label(this.font, cx - 154, y, 176, truncate(friend.statusLine(), 28)));
            if ("pending".equals(friend.status) && friend.incoming) {
                this.addRenderableWidget(Widgets.button(cx + 26, y, 58, 20, "Accept", b -> act("Accepted " + friend.username, () -> BlazeHostClient.get().api().acceptFriend(friend.id))));
                this.addRenderableWidget(Widgets.button(cx + 88, y, 66, 20, "Decline", b -> act("Declined " + friend.username, () -> BlazeHostClient.get().api().declineFriend(friend.id))));
            } else if ("accepted".equals(friend.status)) {
                this.addRenderableWidget(Widgets.button(cx + 26, y, 58, 20, "Msg", b -> this.minecraft.setScreen(new BlazeHostMessagesScreen(this, friend.username))));
                this.addRenderableWidget(Widgets.button(cx + 88, y, 36, 20, "···", b -> this.minecraft.setScreen(new BlazeHostProfileScreen(this, friend.username))));
            }
            y += 22;
        }
        if (maxPage > 0) {
            this.addRenderableWidget(Widgets.button(cx - 154, this.height - 52, 70, 20, "Prev", b -> {
                this.page = Math.max(0, this.page - 1);
                this.rebuildWidgets();
            }));
            this.addRenderableWidget(Widgets.button(cx + 84, this.height - 52, 70, 20, "Next", b -> {
                this.page = Math.min(maxPage, this.page + 1);
                this.rebuildWidgets();
            }));
        }
        this.addRenderableWidget(Widgets.button(cx - 154, this.height - 28, 308, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.setScreen(this.parent)));
        this.setInitialFocus(this.addBox);
        if (!loaded && !loading) {
            reload(false);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.addBox != null && this.addBox.isFocused() && (keyCode == 257 || keyCode == 335)) {
            addFriend();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void addFriend() {
        String username = this.addValue == null ? "" : this.addValue.trim();
        if (username.isEmpty()) {
            setStatus("Type a BlazeHost username first.");
            return;
        }
        act("Friend request sent to " + username, () -> BlazeHostClient.get().addFriend(username));
    }

    private void reload(boolean force) {
        if (loading && !force) {
            return;
        }
        act(null, () -> {});
    }

    private void act(String ok, Runnable action) {
        if (loading) {
            return;
        }
        loading = true;
        setStatus("Working...");
        BlazeHostClient.get().executor().execute(() -> {
            try {
                action.run();
                List<FriendEntry> updated = BlazeHostClient.get().friends();
                this.minecraft.execute(() -> {
                    friends.clear();
                    friends.addAll(updated);
                    loaded = true;
                    loading = false;
                    if (ok != null) {
                        this.addValue = "";
                    }
                    setStatus(ok == null ? (updated.isEmpty() ? "No friends yet." : updated.size() + " entries.") : ok);
                    this.rebuildWidgets();
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> {
                    loading = false;
                    loaded = true;
                    setStatus(e.getMessage());
                    this.rebuildWidgets();
                });
            } catch (Exception e) {
                this.minecraft.execute(() -> {
                    loading = false;
                    setStatus(e.getMessage() == null ? "Could not update friends." : e.getMessage());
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
