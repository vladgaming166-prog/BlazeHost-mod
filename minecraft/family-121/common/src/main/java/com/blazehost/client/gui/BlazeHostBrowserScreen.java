package com.blazehost.client.gui;

import com.blazehost.client.BlazeHostRuntime;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.JoinInfo;
import com.blazehost.core.model.PublicSession;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class BlazeHostBrowserScreen extends Screen {
    private final Screen parent;
    private final List<PublicSession> sessions = new ArrayList<>();
    private EditBox search;
    private String versionFilter = "";
    private boolean friendsOnly;
    private String sort = "players";
    private StringWidget status;
    private int page;

    public BlazeHostBrowserScreen(Screen parent) {
        super(Component.literal("BlazeHost Browser"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Widgets.title(this, this.font, 12));
        this.search = new EditBox(this.font, cx - 154, 30, 180, 20, Component.literal("Search"));
        this.search.setHint(Component.literal("Search"));
        this.addRenderableWidget(this.search);
        this.addRenderableWidget(Widgets.button(cx + 30, 30, 70, 20, "Refresh", b -> refresh()));
        this.addRenderableWidget(Widgets.button(cx + 104, 30, 50, 20, "Code", b -> this.minecraft.setScreen(new BlazeHostCodeScreen(this))));
        this.addRenderableWidget(CycleButton.onOffBuilder(this.friendsOnly)
                .create(cx - 154, 54, 120, 20, Component.literal("Friends"), (b, v) -> this.friendsOnly = v));
        this.addRenderableWidget(CycleButton.builder((String value) -> Component.literal(value.isEmpty() ? "Any version" : value))
                .withValues("", "1.16.5", "1.20.1", "1.21.1", "26.3")
                .withInitialValue(this.versionFilter)
                .create(cx - 30, 54, 120, 20, Component.literal("Version"), (b, v) -> this.versionFilter = v));
        this.addRenderableWidget(CycleButton.builder((String value) -> Component.literal(value))
                .withValues("players", "ping")
                .withInitialValue(this.sort)
                .create(cx + 94, 54, 60, 20, Component.literal("Sort"), (b, v) -> this.sort = v));
        this.status = Widgets.subtitle(this, this.font, 78, sessions.isEmpty() ? "Press Refresh to load public worlds." : "");
        this.addRenderableWidget(this.status);
        int start = page * 6;
        int y = 96;
        for (int i = start; i < Math.min(sessions.size(), start + 6); i++) {
            PublicSession session = sessions.get(i);
            String label = session.hostUsername + " - " + session.worldName + "  "
                    + session.playerCount + "/" + session.maxPlayers
                    + "  " + session.mcVersion
                    + (session.pingMs >= 0 ? "  " + session.pingMs + "ms" : "")
                    + "  public";
            this.addRenderableWidget(Widgets.button(cx - 154, y, 250, 20, trim(label, 42), b -> join(session)));
            this.addRenderableWidget(Widgets.button(cx + 100, y, 54, 20, "Join", b -> join(session)));
            y += 22;
        }
        this.addRenderableWidget(Widgets.button(cx - 154, this.height - 28, 70, 20, "Prev", b -> {
            if (page > 0) {
                page--;
                this.rebuildWidgets();
            }
        }));
        this.addRenderableWidget(Widgets.button(cx - 80, this.height - 28, 70, 20, "Next", b -> {
            if ((page + 1) * 6 < sessions.size()) {
                page++;
                this.rebuildWidgets();
            }
        }));
        this.addRenderableWidget(Widgets.button(cx + 4, this.height - 28, 150, 20, CommonComponents.GUI_DONE.getString(), b -> this.minecraft.setScreen(this.parent)));
        if (sessions.isEmpty()) {
            refresh();
        }
    }

    private void refresh() {
        this.status.setMessage(Component.literal("Loading public worlds..."));
        String query = this.search == null ? "" : this.search.getValue();
        BlazeHostClient.get().executor().execute(() -> {
            try {
                List<PublicSession> result = BlazeHostClient.get().browse(query, versionFilter, friendsOnly, sort);
                this.minecraft.execute(() -> {
                    sessions.clear();
                    sessions.addAll(result);
                    page = 0;
                    this.rebuildWidgets();
                    this.status.setMessage(Component.literal(result.isEmpty() ? "No public BlazeHost worlds are online." : result.size() + " worlds"));
                });
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            }
        });
    }

    private void join(PublicSession session) {
        this.status.setMessage(Component.literal("Connecting to " + session.worldName + "..."));
        BlazeHostClient.get().executor().execute(() -> {
            try {
                JoinInfo info = BlazeHostClient.get().joinPublic(session.id);
                this.minecraft.execute(() -> BlazeHostRuntime.get().bridge().connect(this.minecraft, this, info.connectHost, info.connectPort, info.worldName));
            } catch (ApiException e) {
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(e.getMessage())));
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Could not join that world." : e.getMessage();
                this.minecraft.execute(() -> this.status.setMessage(Component.literal(message)));
            }
        });
    }

    private static String trim(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "...";
    }
}
