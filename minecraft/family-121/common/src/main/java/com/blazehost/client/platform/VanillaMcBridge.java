package com.blazehost.client.platform;

import com.blazehost.client.BlazeHostRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class VanillaMcBridge implements McBridge {
    private final AtomicBoolean playerDamageAllowed = new AtomicBoolean(true);
    private final AtomicBoolean chatAllowed = new AtomicBoolean(true);
    private String lastAddress;
    private int lastPort = 25565;
    private String lastName;

    @Override
    public int publishLan(Minecraft minecraft, boolean commands) {
        if (minecraft == null) {
            return -1;
        }
        if (minecraft.isSameThread()) {
            try {
                return publishLanNow(minecraft, commands);
            } catch (Throwable t) {
                return -1;
            }
        }
        CompletableFuture<Integer> future = new CompletableFuture<>();
        minecraft.execute(() -> {
            try {
                future.complete(publishLanNow(minecraft, commands));
            } catch (Throwable t) {
                future.complete(-1);
            }
        });
        try {
            Integer port = future.get(15, TimeUnit.SECONDS);
            return port == null ? -1 : port;
        } catch (Exception e) {
            return -1;
        }
    }

    private int publishLanNow(Minecraft minecraft, boolean commands) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return -1;
        }
        if (server.isPublished()) {
            int existing = server.getPort();
            return existing > 0 ? existing : -1;
        }
        int port = availableLanPort();
        boolean published = server.publishServer(net.minecraft.world.level.GameType.SURVIVAL, commands, port);
        if (!published && !server.isPublished()) {
            return -1;
        }
        int bound = server.getPort();
        return bound > 0 ? bound : port;
    }

    private static int availableLanPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        } catch (IOException e) {
            return 25565;
        }
    }

    @Override
    public void stopLan(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null) {
            /* unpublishServer is 26.x+; relay shutdown is enough */
        }
    }

    @Override
    public void connect(Minecraft minecraft, Screen parent, String host, int port, String name) {
        rememberServer(host, port, name);
        ServerData.Type type = isLoopback(host) ? ServerData.Type.LAN : ServerData.Type.OTHER;
        ServerData data = new ServerData(name == null ? "BlazeHost" : name, host + ":" + port, type);
        ConnectScreen.startConnecting(parent, minecraft, ServerAddress.parseString(host + ":" + port), data, false, null);
    }

    @Override
    public void applyHostRules(Minecraft minecraft, boolean chat, boolean pvp, boolean playerDamage) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return;
        }
        run(server, "gamerule pvp " + pvp);
        run(server, "gamerule fallDamage " + playerDamage);
        run(server, "gamerule fireDamage " + playerDamage);
        run(server, "gamerule drowningDamage " + playerDamage);
        setChatAllowed(chat);
        setPlayerDamageAllowed(playerDamage);
    }

    private void run(IntegratedServer server, String command) {
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
    }

    @Override
    public List<String> playerNames(Minecraft minecraft) {
        List<String> names = new ArrayList<>();
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return names;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            names.add(player.getGameProfile().getName());
        }
        return names;
    }

    @Override
    public String currentServerAddress(Minecraft minecraft) {
        if (minecraft.getCurrentServer() != null) {
            String ip = minecraft.getCurrentServer().ip;
            if (ip.contains(":")) {
                return ip.substring(0, ip.lastIndexOf(':'));
            }
            return ip;
        }
        return lastAddress;
    }

    @Override
    public int currentServerPort(Minecraft minecraft) {
        if (minecraft.getCurrentServer() != null) {
            String ip = minecraft.getCurrentServer().ip;
            int split = ip.lastIndexOf(':');
            if (split > 0) {
                try {
                    return Integer.parseInt(ip.substring(split + 1));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return lastPort;
    }

    @Override
    public String currentServerName(Minecraft minecraft) {
        if (minecraft.getCurrentServer() != null) {
            return minecraft.getCurrentServer().name;
        }
        return lastName;
    }

    @Override
    public boolean isSingleplayer(Minecraft minecraft) {
        return minecraft.isLocalServer() && minecraft.getSingleplayerServer() != null;
    }

    @Override
    public boolean isMultiplayer(Minecraft minecraft) {
        return minecraft.getConnection() != null && !minecraft.isLocalServer();
    }

    @Override
    public String worldName(Minecraft minecraft) {
        if (minecraft.getSingleplayerServer() != null) {
            return minecraft.getSingleplayerServer().getWorldData().getLevelName();
        }
        return "World";
    }

    @Override
    public String minecraftVersion() {
        return SharedConstants.getCurrentVersion().getName();
    }

    @Override
    public int protocolVersion() {
        return SharedConstants.getProtocolVersion();
    }

    @Override
    public void disconnectUnauthorized(Minecraft minecraft, Set<String> allowedUsernames, String hostUsername) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
                String name = player.getGameProfile().getName();
                if (name.equals(hostUsername) || allowedUsernames.contains(name)) {
                    continue;
                }
                player.connection.disconnect(Component.literal("BlazeHost: you are not authorized to join this world."));
            }
        });
    }

    @Override
    public void setPlayerDamageAllowed(boolean allowed) {
        playerDamageAllowed.set(allowed);
    }

    @Override
    public void setChatAllowed(boolean allowed) {
        chatAllowed.set(allowed);
    }

    @Override
    public boolean isPlayerDamageAllowed() {
        return playerDamageAllowed.get();
    }

    @Override
    public boolean isChatAllowed() {
        return chatAllowed.get();
    }

    public void rememberServer(String host, int port, String name) {
        this.lastAddress = host;
        this.lastPort = port;
        this.lastName = name;
    }

    private static boolean isLoopback(String host) {
        return host == null
                || host.equals("127.0.0.1")
                || host.equals("::1")
                || host.equalsIgnoreCase("localhost");
    }
}
