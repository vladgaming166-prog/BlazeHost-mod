package com.blazehost.core.api;

import com.blazehost.core.model.AccountKind;
import com.blazehost.core.model.AccountSettings;
import com.blazehost.core.model.AuthSession;
import com.blazehost.core.model.ChatMessage;
import com.blazehost.core.model.CloudServer;
import com.blazehost.core.model.CloudStatus;
import com.blazehost.core.model.Conversation;
import com.blazehost.core.model.FriendEntry;
import com.blazehost.core.model.HostSession;
import com.blazehost.core.model.HostSettings;
import com.blazehost.core.model.Invite;
import com.blazehost.core.model.JoinInfo;
import com.blazehost.core.model.PublicSession;
import com.blazehost.core.model.UserProfile;
import com.blazehost.core.model.Visibility;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public final class ApiClient {
    private static final Gson GSON = new Gson();
    private final HttpClient http;
    private final String baseUrl;
    private volatile String bearerToken;

    public ApiClient(String baseUrl) {
        this.baseUrl = EndpointDiscovery.trimSlash(baseUrl);
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBearerToken(String token) {
        this.bearerToken = token;
    }

    public String getBearerToken() {
        return bearerToken;
    }

    public AuthSession register(String username, String password, AccountKind kind, String minecraftUuid, String minecraftName) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("password", password);
        body.addProperty("accountKind", kind == AccountKind.PREMIUM_LINKED ? "premium_linked" : "offline");
        if (minecraftUuid != null) {
            body.addProperty("minecraftUuid", minecraftUuid);
        }
        if (minecraftName != null) {
            body.addProperty("minecraftName", minecraftName);
        }
        return GSON.fromJson(request("POST", "/v1/auth/register", body, false), AuthSession.class);
    }

    public AuthSession login(String username, String password) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("password", password);
        return GSON.fromJson(request("POST", "/v1/auth/login", body, false), AuthSession.class);
    }

    public void logout() {
        request("POST", "/v1/auth/logout", new JsonObject(), true);
    }

    public UserProfile me() {
        return GSON.fromJson(request("GET", "/v1/me", null, true), UserProfile.class);
    }

    public UserProfile changeUsername(String username) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        return GSON.fromJson(request("POST", "/v1/me/username", body, true), UserProfile.class);
    }

    public HostSession startHosting(HostSettings settings) {
        JsonObject body = GSON.toJsonTree(settings).getAsJsonObject();
        body.addProperty("visibility", settings.visibility == Visibility.PUBLIC ? "public" : "private");
        body.addProperty("relayPreference", settings.relayPreference.name().toLowerCase());
        return GSON.fromJson(request("POST", "/v1/sessions/host", body, true), HostSession.class);
    }

    public HostSession regenerateCode(String sessionId) {
        return GSON.fromJson(request("POST", "/v1/sessions/" + sessionId + "/regenerate-code", new JsonObject(), true), HostSession.class);
    }

    public HostSession updateHosting(String sessionId, JsonObject patch) {
        return GSON.fromJson(request("PATCH", "/v1/sessions/" + sessionId, patch, true), HostSession.class);
    }

    public void stopHosting(String sessionId) {
        request("DELETE", "/v1/sessions/" + sessionId, null, true);
    }

    public HostSession heartbeat(String sessionId, int playerCount, List<String> playerNames) {
        JsonObject body = new JsonObject();
        body.addProperty("playerCount", playerCount);
        JsonArray names = new JsonArray();
        if (playerNames != null) {
            for (String name : playerNames) {
                names.add(name);
            }
        }
        body.add("players", names);
        return GSON.fromJson(request("POST", "/v1/sessions/" + sessionId + "/heartbeat", body, true), HostSession.class);
    }

    public List<PublicSession> browse(String query, String version, boolean friendsOnly, String sort) {
        StringBuilder path = new StringBuilder("/v1/sessions/public?");
        if (query != null && !query.isBlank()) {
            path.append("q=").append(url(query)).append('&');
        }
        if (version != null && !version.isBlank()) {
            path.append("version=").append(url(version)).append('&');
        }
        if (friendsOnly) {
            path.append("friends=1&");
        }
        if (sort != null) {
            path.append("sort=").append(url(sort)).append('&');
        }
        JsonObject json = request("GET", path.toString(), null, true);
        List<PublicSession> sessions = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("sessions");
        if (array != null) {
            for (JsonElement el : array) {
                sessions.add(GSON.fromJson(el, PublicSession.class));
            }
        }
        return sessions;
    }

    public JoinInfo joinByCode(String code) {
        JsonObject body = new JsonObject();
        body.addProperty("code", code);
        return GSON.fromJson(request("POST", "/v1/sessions/join", body, true), JoinInfo.class);
    }

    public JoinInfo joinSession(String sessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("sessionId", sessionId);
        return GSON.fromJson(request("POST", "/v1/sessions/join", body, true), JoinInfo.class);
    }

    public int pingSession(String sessionId) {
        JsonObject json = request("GET", "/v1/sessions/" + sessionId + "/ping", null, true);
        return json.has("pingMs") ? json.get("pingMs").getAsInt() : -1;
    }

    public List<FriendEntry> friends() {
        JsonObject json = request("GET", "/v1/friends", null, true);
        return readFriends(json);
    }

    public FriendEntry requestFriend(String username) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        return GSON.fromJson(request("POST", "/v1/friends/request", body, true), FriendEntry.class);
    }

    public FriendEntry acceptFriend(String id) {
        return GSON.fromJson(request("POST", "/v1/friends/" + id + "/accept", new JsonObject(), true), FriendEntry.class);
    }

    public void declineFriend(String id) {
        request("POST", "/v1/friends/" + id + "/decline", new JsonObject(), true);
    }

    public void removeFriend(String id) {
        request("DELETE", "/v1/friends/" + id, null, true);
    }

    public void blockUser(String username) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        request("POST", "/v1/blocks", body, true);
    }

    public List<Invite> invites() {
        JsonObject json = request("GET", "/v1/invites", null, true);
        List<Invite> invites = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("invites");
        if (array != null) {
            for (JsonElement el : array) {
                invites.add(GSON.fromJson(el, Invite.class));
            }
        }
        return invites;
    }

    public Invite createInvite(String username, String serverAddress, int serverPort, String serverName) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("serverAddress", serverAddress);
        body.addProperty("serverPort", serverPort);
        if (serverName != null) {
            body.addProperty("serverName", serverName);
        }
        return GSON.fromJson(request("POST", "/v1/invites", body, true), Invite.class);
    }

    public Invite createSessionInvite(String username, String sessionId, String serverName) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("sessionId", sessionId);
        if (serverName != null) {
            body.addProperty("serverName", serverName);
        }
        return GSON.fromJson(request("POST", "/v1/invites", body, true), Invite.class);
    }

    public List<FriendEntry> searchUsers(String query) {
        JsonObject json = request("GET", "/v1/users/search?q=" + url(query == null ? "" : query), null, true);
        List<FriendEntry> users = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("users");
        if (array != null) {
            for (JsonElement el : array) {
                users.add(GSON.fromJson(el, FriendEntry.class));
            }
        }
        return users;
    }

    public UserProfile profile(String username) {
        return GSON.fromJson(request("GET", "/v1/users/" + url(username), null, true), UserProfile.class);
    }

    public AccountSettings settings() {
        return GSON.fromJson(request("GET", "/v1/me/settings", null, true), AccountSettings.class);
    }

    public AccountSettings updateSettings(AccountSettings settings) {
        return GSON.fromJson(request("PATCH", "/v1/me/settings", GSON.toJsonTree(settings).getAsJsonObject(), true), AccountSettings.class);
    }

    public List<FriendEntry> blockedUsers() {
        JsonObject json = request("GET", "/v1/blocks", null, true);
        List<FriendEntry> blocked = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("blocked");
        if (array != null) {
            for (JsonElement el : array) {
                blocked.add(GSON.fromJson(el, FriendEntry.class));
            }
        }
        return blocked;
    }

    public void unblockUser(String username) {
        request("DELETE", "/v1/blocks/" + url(username), null, true);
    }

    public List<Conversation> conversations() {
        JsonObject json = request("GET", "/v1/messages/conversations", null, true);
        List<Conversation> conversations = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("conversations");
        if (array != null) {
            for (JsonElement el : array) {
                conversations.add(GSON.fromJson(el, Conversation.class));
            }
        }
        return conversations;
    }

    public List<ChatMessage> messages(String username) {
        JsonObject json = request("GET", "/v1/messages?username=" + url(username), null, true);
        List<ChatMessage> messages = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("messages");
        if (array != null) {
            for (JsonElement el : array) {
                messages.add(GSON.fromJson(el, ChatMessage.class));
            }
        }
        return messages;
    }

    public ChatMessage sendMessage(String username, String bodyText) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("body", bodyText);
        return GSON.fromJson(request("POST", "/v1/messages", body, true), ChatMessage.class);
    }

    public int unreadCount() {
        JsonObject json = request("GET", "/v1/unread", null, true);
        return json.has("unread") ? json.get("unread").getAsInt() : 0;
    }

    public void presence(String status, String location, String mcVersion, String activity, boolean hosting, String hostSessionId) {
        JsonObject body = new JsonObject();
        body.addProperty("status", status);
        if (location != null) {
            body.addProperty("location", location);
        }
        if (mcVersion != null) {
            body.addProperty("mcVersion", mcVersion);
        }
        if (activity != null) {
            body.addProperty("activity", activity);
        }
        body.addProperty("hosting", hosting);
        if (hostSessionId != null) {
            body.addProperty("hostSessionId", hostSessionId);
        }
        request("POST", "/v1/presence", body, true);
    }

    public CloudStatus cloudStatus() {
        return GSON.fromJson(request("GET", "/v1/cloud/status", null, false), CloudStatus.class);
    }

    public List<CloudServer> cloudServers() {
        JsonObject json = request("GET", "/v1/cloud/servers", null, true);
        List<CloudServer> servers = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("servers");
        if (array != null) {
            for (JsonElement el : array) {
                servers.add(GSON.fromJson(el, CloudServer.class));
            }
        }
        return servers;
    }

    public CloudServer createCloudServer(JsonObject body) {
        return GSON.fromJson(request("POST", "/v1/cloud/servers", body, true), CloudServer.class);
    }

    public void startCloudServer(String id) {
        request("POST", "/v1/cloud/servers/" + id + "/start", new JsonObject(), true);
    }

    public void stopCloudServer(String id) {
        request("POST", "/v1/cloud/servers/" + id + "/stop", new JsonObject(), true);
    }

    public void deleteCloudServer(String id) {
        request("DELETE", "/v1/cloud/servers/" + id, null, true);
    }

    public List<String> cloudConsole(String id) {
        JsonObject json = request("GET", "/v1/cloud/servers/" + id + "/console", null, true);
        List<String> lines = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("lines");
        if (array != null) {
            for (JsonElement el : array) {
                if (el != null && !el.isJsonNull()) {
                    lines.add(el.getAsString());
                }
            }
        }
        return lines;
    }

    public void sendCloudCommand(String id, String command) {
        JsonObject body = new JsonObject();
        body.addProperty("command", command);
        request("POST", "/v1/cloud/servers/" + id + "/console", body, true);
    }

    public JoinInfo acceptInvite(String id) {
        return GSON.fromJson(request("POST", "/v1/invites/" + id + "/accept", new JsonObject(), true), JoinInfo.class);
    }

    public void declineInvite(String id) {
        request("POST", "/v1/invites/" + id + "/decline", new JsonObject(), true);
    }

    public void presence(String status, String location) {
        JsonObject body = new JsonObject();
        body.addProperty("status", status);
        if (location != null) {
            body.addProperty("location", location);
        }
        request("POST", "/v1/presence", body, true);
    }

    public JsonObject request(String method, String path, JsonObject body, boolean auth) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(12))
                    .header("Accept", "application/json")
                    .header("User-Agent", "BlazeHost-Client/1.0");
            if (auth && bearerToken != null) {
                builder.header("Authorization", "Bearer " + bearerToken);
            }
            if (body != null && !"GET".equals(method) && !"DELETE".equals(method)) {
                builder.header("Content-Type", "application/json");
                builder.method(method, HttpRequest.BodyPublishers.ofString(GSON.toJson(body)));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            String raw = response.body() == null || response.body().isBlank() ? "{}" : response.body();
            JsonObject json;
            try {
                json = GSON.fromJson(raw, JsonObject.class);
                if (json == null) {
                    json = new JsonObject();
                }
            } catch (Exception e) {
                throw new ApiException(response.statusCode(), "invalid_json", raw);
            }
            if (response.statusCode() >= 400) {
                String code = json.has("code") ? json.get("code").getAsString() : "error";
                String message = json.has("error") ? json.get("error").getAsString() : raw;
                throw new ApiException(response.statusCode(), code, message);
            }
            return json;
        } catch (ApiException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(0, "interrupted", "Request interrupted");
        } catch (IOException e) {
            String detail = e.getMessage() == null ? "Connection failed" : e.getMessage();
            throw new ApiException(0, "network", "Cannot reach BlazeHost at " + this.baseUrl + " (" + detail + ")");
        }
    }

    public String websocketUrl() {
        if (baseUrl.startsWith("https://")) {
            return "wss://" + baseUrl.substring("https://".length()) + "/v1/ws";
        }
        if (baseUrl.startsWith("http://")) {
            return "ws://" + baseUrl.substring("http://".length()) + "/v1/ws";
        }
        return baseUrl + "/v1/ws";
    }

    private static List<FriendEntry> readFriends(JsonObject json) {
        List<FriendEntry> friends = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("friends");
        if (array != null) {
            for (JsonElement el : array) {
                friends.add(GSON.fromJson(el, FriendEntry.class));
            }
        }
        return friends;
    }

    private static String trimSlash(String url) {
        return EndpointDiscovery.trimSlash(url);
    }

    private static String url(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }
}
