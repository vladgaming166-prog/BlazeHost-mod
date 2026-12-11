package com.blazehost.client.platform;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Set;

public interface McBridge {
    int publishLan(Minecraft minecraft, boolean commands);

    void stopLan(Minecraft minecraft);

    void connect(Minecraft minecraft, Screen parent, String host, int port, String name);

    void applyHostRules(Minecraft minecraft, boolean chat, boolean pvp, boolean playerDamage);

    List<String> playerNames(Minecraft minecraft);

    String currentServerAddress(Minecraft minecraft);

    int currentServerPort(Minecraft minecraft);

    String currentServerName(Minecraft minecraft);

    boolean isSingleplayer(Minecraft minecraft);

    boolean isMultiplayer(Minecraft minecraft);

    String worldName(Minecraft minecraft);

    String minecraftVersion();

    int protocolVersion();

    void disconnectUnauthorized(Minecraft minecraft, Set<String> allowedUsernames, String hostUsername);

    void setPlayerDamageAllowed(boolean allowed);

    void setChatAllowed(boolean allowed);

    boolean isPlayerDamageAllowed();

    boolean isChatAllowed();

    default void onGuestLogin(ServerPlayer player) {
    }
}
