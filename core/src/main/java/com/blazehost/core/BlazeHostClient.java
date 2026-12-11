package com.blazehost.core;

import com.blazehost.core.api.ApiClient;
import com.blazehost.core.api.ApiException;
import com.blazehost.core.api.EndpointDiscovery;
import com.blazehost.core.config.BlazeHostConfig;
import com.blazehost.core.model.AccountKind;
import com.blazehost.core.model.AuthSession;
import com.blazehost.core.model.FriendEntry;
import com.blazehost.core.model.HostSession;
import com.blazehost.core.model.HostSettings;
import com.blazehost.core.model.Invite;
import com.blazehost.core.model.JoinInfo;
import com.blazehost.core.model.PublicSession;
import com.blazehost.core.model.UserProfile;
import com.blazehost.core.model.Visibility;
import com.blazehost.core.model.ChatMessage;
import com.blazehost.core.model.Conversation;
import com.blazehost.core.net.EventSocket;
import com.blazehost.core.net.GuestLocalBridge;
import com.blazehost.core.net.HostRelayTunnel;
import com.blazehost.core.net.HostWsTunnel;
import com.blazehost.core.net.WsUrls;
import com.blazehost.core.util.AccessCodes;
import com.blazehost.core.util.Usernames;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

public final class BlazeHostClient {
    private static BlazeHostClient instance;

    private final BlazeHostConfig config;
    private final Path configPath;
    private volatile ApiClient api;
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "blazehost-client");
        t.setDaemon(true);
        return t;
    });
    private final List<Consumer<String>> chatListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> toastListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<JsonObject>> eventListeners = new CopyOnWriteArrayList<>();

    private volatile AuthSession auth;
    private volatile HostSession hosting;
    private volatile AutoCloseable tunnel;
    private volatile GuestLocalBridge guestBridge;
    private volatile boolean tunnelRunning;
    private volatile IntSupplier localGamePort = () -> -1;
    private final EventSocket events = new EventSocket();
    private volatile Invite pendingInvite;

    public static synchronized BlazeHostClient initialize(Path configPath) {
        BlazeHostConfig config = BlazeHostConfig.load(configPath);
        instance = new BlazeHostClient(config, configPath);
        if (config.sessionToken != null && !config.sessionToken.isBlank()) {
            instance.api().setBearerToken(config.sessionToken);
            try {
                UserProfile me = instance.api().me();
                AuthSession session = new AuthSession();
                session.token = config.sessionToken;
                session.user = me;
                instance.auth = session;
                instance.startEvents();
            } catch (ApiException e) {
                config.sessionToken = null;
                instance.api().setBearerToken(null);
            }
        }
        return instance;
    }

    public static BlazeHostClient get() {
        return instance;
    }

    public BlazeHostClient(BlazeHostConfig config, Path configPath) {
        this.config = Objects.requireNonNull(config);
        this.configPath = configPath;
        this.api = new ApiClient(EndpointDiscovery.resolve(config.apiBaseUrl));
    }

    public BlazeHostConfig config() {
        return config;
    }

    public synchronized ApiClient api() {
        String resolved = EndpointDiscovery.resolve(config.apiBaseUrl);
        if (api == null || !resolved.equals(api.getBaseUrl())) {
            String token = api != null ? api.getBearerToken() : config.sessionToken;
            api = new ApiClient(resolved);
            if (token != null && !token.isBlank()) {
                api.setBearerToken(token);
            }
        }
        return api;
    }

    public boolean isLoggedIn() {
        return auth != null && auth.user != null && api().getBearerToken() != null;
    }

    public UserProfile user() {
        return auth == null ? null : auth.user;
    }

    public HostSession hosting() {
        return hosting;
    }

    public boolean isHosting() {
        return hosting != null && tunnel != null && tunnelRunning;
    }

    public void setLocalGamePort(IntSupplier localGamePort) {
        this.localGamePort = localGamePort;
    }

    public void addChatListener(Consumer<String> listener) {
        chatListeners.add(listener);
    }

    public void addToastListener(Consumer<String> listener) {
        toastListeners.add(listener);
    }

    public void notifyChat(String message) {
        for (Consumer<String> listener : chatListeners) {
            listener.accept(message);
        }
    }

    public void notifyToast(String message) {
        if (!config.notifications) {
            return;
        }
        for (Consumer<String> listener : toastListeners) {
            listener.accept(message);
        }
        notifyChat(message);
    }

    public Invite pendingInvite() {
        return pendingInvite;
    }

    public void clearPendingInvite() {
        pendingInvite = null;
    }

    public void offerPendingInvite(Invite invite) {
        if (invite != null && pendingInvite == null) {
            pendingInvite = invite;
        }
    }

    public AuthSession register(String username, String password, AccountKind kind, String uuid, String mcName) {
        String error = Usernames.validate(username);
        if (error != null) {
            throw new ApiException(400, "invalid_username", error);
        }
        if (password == null || password.length() < 8) {
            throw new ApiException(400, "invalid_password", "Password must be at least 8 characters.");
        }
        try {
            AuthSession session = api().register(username, password, kind, uuid, mcName);
            storeAuth(session);
            return session;
        } catch (ApiException first) {
            AuthSession session = retryAfterNetworkDrop(() -> api().register(username, password, kind, uuid, mcName), first);
            storeAuth(session);
            return session;
        }
    }

    public AuthSession login(String username, String password) {
        try {
            AuthSession session = api().login(username, password);
            storeAuth(session);
            return session;
        } catch (ApiException first) {
            AuthSession session = retryAfterNetworkDrop(() -> api().login(username, password), first);
            storeAuth(session);
            return session;
        }
    }

    private AuthSession retryAfterNetworkDrop(java.util.function.Supplier<AuthSession> again, ApiException first) {
        if (first.status != 0 && !"network".equals(first.code)) {
            throw first;
        }
        EndpointDiscovery.forget();
        this.api = null;
        return again.get();
    }

    public void logout() {
        try {
            if (isLoggedIn()) {
                api().logout();
            }
        } catch (ApiException ignored) {
        }
        stopHostingQuietly();
        closeGuestBridge();
        events.close();
        auth = null;
        api().setBearerToken(null);
        config.sessionToken = null;
        pendingInvite = null;
        saveConfigQuietly();
    }

    public HostSession startHosting(HostSettings settings) {
        if (!isLoggedIn()) {
            throw new ApiException(401, "unauthenticated", "Sign in to BlazeHost first.");
        }
        if (settings.maxPlayers < 2) {
            settings.maxPlayers = 2;
        }
        HostSession session = api().startHosting(settings);
        hosting = session;
        try {
            if (session.relay != null && session.relay.websocket()) {
                HostWsTunnel ws = new HostWsTunnel(WsUrls.relay(api().getBaseUrl()), session.id, session.hostRelayToken, localGamePort);
                ws.start();
                tunnel = ws;
                tunnelRunning = true;
            } else {
                HostRelayTunnel tcp = new HostRelayTunnel(session.relay, session.id, session.hostRelayToken, localGamePort);
                tcp.start();
                tunnel = tcp;
                tunnelRunning = tcp.isRunning();
            }
        } catch (IOException e) {
            try {
                api().stopHosting(session.id);
            } catch (ApiException ignored) {
            }
            hosting = null;
            tunnel = null;
            tunnelRunning = false;
            throw new ApiException(502, "relay_failed", "Could not open the BlazeHost relay: " + e.getMessage());
        }
        String code = session.accessCode == null ? "------" : session.accessCode;
        notifyChat("§aHost started! §7The code is: §e" + code);
        notifyToast("§aBlazeHost is now hosting this world.");
        return session;
    }

    public HostSession regenerateCode() {
        requireHosting();
        HostSession session = api().regenerateCode(hosting.id);
        hosting.accessCode = session.accessCode;
        notifyChat("§aHost started! §7The code is: §e" + session.accessCode);
        return hosting;
    }

    public HostSession setVisibility(Visibility visibility) {
        requireHosting();
        JsonObject patch = new JsonObject();
        patch.addProperty("visibility", visibility == Visibility.PUBLIC ? "public" : "private");
        HostSession session = api().updateHosting(hosting.id, patch);
        hosting.visibility = session.visibility;
        return hosting;
    }

    public void heartbeat(int playerCount, List<String> names) {
        if (hosting == null) {
            return;
        }
        try {
            HostSession updated = api().heartbeat(hosting.id, playerCount, names);
            hosting.playerCount = updated.playerCount;
            hosting.status = updated.status;
        } catch (ApiException ignored) {
        }
    }

    public void stopHosting() {
        stopHostingQuietly();
        notifyToast("§7BlazeHost hosting stopped.");
    }

    public List<PublicSession> browse(String query, String version, boolean friendsOnly, String sort) {
        List<PublicSession> sessions = api().browse(query, version, friendsOnly, sort);
        for (PublicSession session : sessions) {
            try {
                session.pingMs = api().pingSession(session.id);
            } catch (ApiException e) {
                session.pingMs = -1;
            }
        }
        if ("ping".equals(sort)) {
            sessions.sort((a, b) -> Integer.compare(pingOrMax(a.pingMs), pingOrMax(b.pingMs)));
        } else if ("players".equals(sort)) {
            sessions.sort((a, b) -> Integer.compare(b.playerCount, a.playerCount));
        }
        return sessions;
    }

    public JoinInfo joinByCode(String code) {
        String normalized = AccessCodes.normalize(code);
        if (!AccessCodes.isValid(normalized) && !AccessCodes.isValid(code == null ? "" : code.trim().toUpperCase())) {
            String attempt = code == null ? "" : code.trim().toUpperCase();
            if (!AccessCodes.isValid(attempt)) {
                throw new ApiException(400, "invalid_code", "Enter a valid 6-character access code.");
            }
            normalized = attempt;
        }
        if (!AccessCodes.isValid(normalized)) {
            normalized = code.trim().toUpperCase();
        }
        return openJoin(api().joinByCode(normalized));
    }

    public JoinInfo joinPublic(String sessionId) {
        return openJoin(api().joinSession(sessionId));
    }

    public JoinInfo openJoin(JoinInfo info) {
        if (info == null) {
            throw new ApiException(404, "not_found", "That world is no longer hosted.");
        }
        closeGuestBridge();
        if (info.usesWebSocketRelay()) {
            try {
                GuestLocalBridge bridge = new GuestLocalBridge(WsUrls.relay(api().getBaseUrl()), info.sessionId, api().getBearerToken());
                int port = bridge.start();
                guestBridge = bridge;
                info.connectHost = "127.0.0.1";
                info.connectPort = port;
            } catch (IOException e) {
                throw new ApiException(502, "relay_failed", "Could not open a local join tunnel: " + e.getMessage());
            }
        }
        if (info.connectHost == null || info.connectHost.isBlank() || info.connectPort <= 0) {
            throw new ApiException(409, "host_starting", "The host is still opening the world. Try again in a moment.");
        }
        return info;
    }

    public FriendEntry addFriend(String username) {
        String error = Usernames.validate(username);
        if (error != null) {
            throw new ApiException(400, "invalid_username", error);
        }
        return api().requestFriend(username.trim());
    }

    public List<FriendEntry> friends() {
        return api().friends();
    }

    public List<FriendEntry> searchFriends(String query) {
        List<FriendEntry> all = api().friends();
        if (query == null || query.isBlank()) {
            return all;
        }
        String q = query.toLowerCase();
        List<FriendEntry> filtered = new ArrayList<>();
        for (FriendEntry friend : all) {
            if (friend.username != null && friend.username.toLowerCase().contains(q)) {
                filtered.add(friend);
            }
        }
        return filtered;
    }

    public Invite inviteFriend(String username, String address, int port, String name) {
        return api().createInvite(username, address, port, name);
    }

    public Invite inviteFriendToSession(String username, String sessionId, String worldName) {
        return api().createSessionInvite(username, sessionId, worldName);
    }

    public List<Conversation> conversations() {
        return api().conversations();
    }

    public List<ChatMessage> messages(String username) {
        return api().messages(username);
    }

    public ChatMessage sendMessage(String username, String body) {
        return api().sendMessage(username, body);
    }

    public JoinInfo acceptInvite(String id) {
        return openJoin(api().acceptInvite(id));
    }

    public ExecutorService executor() {
        return executor;
    }

    public void saveConfigQuietly() {
        if (configPath == null) {
            return;
        }
        try {
            config.save(configPath);
        } catch (IOException ignored) {
        }
    }

    private void storeAuth(AuthSession session) {
        this.auth = session;
        api().setBearerToken(session.token);
        if (config.rememberMe) {
            config.sessionToken = session.token;
        } else {
            config.sessionToken = null;
        }
        saveConfigQuietly();
        startEvents();
    }

    private void startEvents() {
        events.close();
        events.start(api(), json -> {
            if (json == null || !json.has("type")) {
                return;
            }
            String type = json.get("type").getAsString();
            JsonObject payload = json.has("payload") && json.get("payload").isJsonObject()
                    ? json.getAsJsonObject("payload") : new JsonObject();
            for (Consumer<JsonObject> listener : eventListeners) {
                listener.accept(json);
            }
            if ("invite".equals(type)) {
                Invite invite = new Invite();
                invite.id = payload.has("id") ? payload.get("id").getAsString() : null;
                invite.fromUsername = payload.has("from") ? payload.get("from").getAsString() : "Friend";
                invite.serverName = payload.has("serverName") ? payload.get("serverName").getAsString() : "a world";
                invite.sessionId = payload.has("sessionId") && !payload.get("sessionId").isJsonNull()
                        ? payload.get("sessionId").getAsString() : null;
                invite.status = "pending";
                pendingInvite = invite;
                if (config.notifyInvites) {
                    notifyToast("§a" + invite.fromUsername + " invited you to " + invite.serverName);
                }
            } else if ("message".equals(type) && config.notifyMessages) {
                String from = payload.has("from") ? payload.get("from").getAsString() : "Friend";
                notifyToast("§aNew message from " + from);
            } else if ("friend_online".equals(type) && config.notifyFriendOnline) {
                String from = payload.has("username") ? payload.get("username").getAsString() : "Friend";
                notifyToast("§a" + from + " is online");
            } else if ("friend_request".equals(type)) {
                String from = payload.has("from") ? payload.get("from").getAsString() : "Someone";
                notifyToast("§eFriend request from " + from);
            }
        });
    }

    private void requireHosting() {
        if (hosting == null) {
            throw new ApiException(400, "not_hosting", "You are not hosting a world.");
        }
    }

    private void closeGuestBridge() {
        GuestLocalBridge current = guestBridge;
        guestBridge = null;
        if (current != null) {
            current.close();
        }
    }

    private void stopHostingQuietly() {
        AutoCloseable currentTunnel = tunnel;
        tunnel = null;
        tunnelRunning = false;
        if (currentTunnel != null) {
            try {
                currentTunnel.close();
            } catch (Exception ignored) {
            }
        }
        HostSession current = hosting;
        hosting = null;
        if (current != null) {
            try {
                api().stopHosting(current.id);
            } catch (ApiException ignored) {
            }
        }
    }

    private static int pingOrMax(int ping) {
        return ping < 0 ? Integer.MAX_VALUE : ping;
    }
}
