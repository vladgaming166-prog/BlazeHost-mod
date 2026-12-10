package com.blazehost.client.host;

import com.blazehost.client.platform.McBridge;
import com.blazehost.core.BlazeHostClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.model.HostSession;
import com.blazehost.core.model.HostSettings;
import net.minecraft.client.Minecraft;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class HostingController {
    private final McBridge bridge;
    private int lanPort = -1;
    private long lastHeartbeat;
    private final Set<String> knownPlayers = new HashSet<>();
    private boolean playerDamageAllowed = true;
    private boolean chatAllowed = true;

    public HostingController(McBridge bridge) {
        this.bridge = bridge;
    }

    public int lanPort() {
        return lanPort;
    }

    public synchronized int ensureLan(Minecraft minecraft) {
        if (!bridge.isSingleplayer(minecraft)) {
            throw new ApiException(400, "not_singleplayer", "You can only host from a singleplayer world.");
        }
        if (lanPort > 0) {
            return lanPort;
        }
        lanPort = bridge.publishLan(minecraft, true);
        return lanPort;
    }

    public synchronized HostSession start(Minecraft minecraft, HostSettings settings) {
        if (ensureLan(minecraft) <= 0) {
            throw new ApiException(500, "lan_failed", "Minecraft could not open this world to LAN.");
        }
        settings.worldName = bridge.worldName(minecraft);
        settings.mcVersion = bridge.minecraftVersion();
        settings.protocolVersion = bridge.protocolVersion();
        HostSession session = BlazeHostClient.get().startHosting(settings);
        bridge.applyHostRules(minecraft, settings.chatEnabled, settings.pvpEnabled, settings.playerDamageEnabled);
        this.playerDamageAllowed = settings.playerDamageEnabled;
        this.chatAllowed = settings.chatEnabled;
        bridge.setPlayerDamageAllowed(settings.playerDamageEnabled);
        bridge.setChatAllowed(settings.chatEnabled);
        knownPlayers.clear();
        knownPlayers.addAll(bridge.playerNames(minecraft));
        lastHeartbeat = 0;
        return session;
    }

    public synchronized void stop(Minecraft minecraft) {
        BlazeHostClient.get().stopHosting();
        bridge.stopLan(minecraft);
        lanPort = -1;
        knownPlayers.clear();
    }

    public void tick(Minecraft minecraft) {
        HostSession hosting = BlazeHostClient.get().hosting();
        if (hosting == null) {
            return;
        }
        if (!bridge.isSingleplayer(minecraft)) {
            stop(minecraft);
            return;
        }
        List<String> names = bridge.playerNames(minecraft);
        for (String name : names) {
            if (knownPlayers.add(name)) {
                BlazeHostClient.get().notifyToast("§a" + name + " joined your world.");
            }
        }
        Set<String> current = new HashSet<>(names);
        knownPlayers.removeIf(name -> {
            if (!current.contains(name)) {
                BlazeHostClient.get().notifyToast("§7" + name + " left your world.");
                return true;
            }
            return false;
        });
        long now = System.currentTimeMillis();
        if (now - lastHeartbeat > 15_000) {
            lastHeartbeat = now;
            BlazeHostClient.get().executor().execute(() -> {
                try {
                    BlazeHostClient.get().heartbeat(names.size(), names);
                    refreshGrants(minecraft, hosting.id, names);
                } catch (Exception ignored) {
                }
            });
        }
    }

    private void refreshGrants(Minecraft minecraft, String sessionId, List<String> online) {
        try {
            var json = BlazeHostClient.get().api().request("GET", "/v1/sessions/" + sessionId + "/grants", null, true);
            Set<String> allowed = new HashSet<>();
            allowed.add(BlazeHostClient.get().user().username);
            if (json.has("grants")) {
                json.getAsJsonArray("grants").forEach(el -> allowed.add(el.getAsJsonObject().get("username").getAsString()));
            }
            allowed.addAll(online);
            minecraft.execute(() -> bridge.disconnectUnauthorized(minecraft, allowed, BlazeHostClient.get().user().username));
        } catch (Exception ignored) {
        }
    }

    public boolean isPlayerDamageAllowed() {
        return playerDamageAllowed;
    }

    public boolean isChatAllowed() {
        return chatAllowed;
    }
}
