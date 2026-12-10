package com.blazehost.client;

import com.blazehost.client.gui.BlazeHostMenuScreen;
import com.blazehost.client.gui.BlazeHostSetupScreen;
import com.blazehost.client.host.HostingController;
import com.blazehost.client.notify.Notifications;
import com.blazehost.client.platform.McBridge;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.config.BlazeHostConfig;
import com.blazehost.core.model.AccountKind;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

public final class BlazeHostRuntime {
    public static final String MOD_ID = "blazehost";
    private static BlazeHostRuntime instance;
    private final McBridge bridge;
    private final HostingController hosting;
    private KeyMapping openMenuKey;

    public BlazeHostRuntime(McBridge bridge) {
        this.bridge = bridge;
        this.hosting = new HostingController(bridge);
        instance = this;
    }

    public static BlazeHostRuntime get() {
        return instance;
    }

    public McBridge bridge() {
        return bridge;
    }

    public HostingController hosting() {
        return hosting;
    }

    public KeyMapping openMenuKey() {
        return openMenuKey;
    }

    public void initialize(Path gameDir) {
        Path configPath = gameDir.resolve("config").resolve("blazehost.json");
        BlazeHostClient client = BlazeHostClient.initialize(configPath);
        client.addChatListener(Notifications::chat);
        client.addToastListener(Notifications::toast);
        client.setLocalGamePort(hosting::lanPort);
        this.openMenuKey = new KeyMapping(
                "key.blazehost.open",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MISC
        );
        if (client.config().openMenuKey != null) {
            client.config().openMenuKey = "key.keyboard.unknown";
        }
    }

    public void clientTick(Minecraft minecraft) {
        if (openMenuKey != null && openMenuKey.consumeClick() && minecraft.gui.screen() == null) {
            openMenu(minecraft);
        }
        hosting.tick(minecraft);
        Notifications.tick(minecraft);
        pollInvites(minecraft);
    }

    private long lastInvitePoll;
    private final Set<String> seenInvites = new HashSet<>();

    private void pollInvites(Minecraft minecraft) {
        BlazeHostClient client = BlazeHostClient.get();
        if (client == null || !client.isLoggedIn()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastInvitePoll < 8_000) {
            return;
        }
        lastInvitePoll = now;
        client.executor().execute(() -> {
            try {
                for (var invite : client.api().invites()) {
                    if (!"pending".equals(invite.status) || invite.toUsername == null) {
                        continue;
                    }
                    if (client.user() != null && client.user().username.equals(invite.toUsername) && seenInvites.add(invite.id)) {
                        client.notifyToast("§e" + invite.fromUsername + " invited you to " + (invite.serverName == null ? invite.serverAddress : invite.serverName));
                        if (client.config().autoAcceptInvitesFromFriends) {
                            var info = client.acceptInvite(invite.id);
                            minecraft.execute(() -> {
                                Screen parent = minecraft.gui.screen();
                                bridge.connect(minecraft, parent, info.connectHost, info.connectPort, info.worldName);
                            });
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void openMenu(Minecraft minecraft) {
        if (!BlazeHostClient.get().isLoggedIn()) {
            minecraft.gui.setScreen(new BlazeHostSetupScreen(minecraft.gui.screen()));
            return;
        }
        minecraft.gui.setScreen(new BlazeHostMenuScreen(minecraft.gui.screen()));
    }

    public AccountKind detectAccountKind(Minecraft minecraft) {
        try {
            if (minecraft.getUser() != null && minecraft.getUser().getProfileId() != null
                    && minecraft.services() != null && !minecraft.isOfflineDeveloperMode()) {
                return AccountKind.PREMIUM_LINKED;
            }
        } catch (Exception ignored) {
        }
        return AccountKind.OFFLINE;
    }
}
