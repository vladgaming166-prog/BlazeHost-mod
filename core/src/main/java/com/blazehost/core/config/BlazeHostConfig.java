package com.blazehost.core.config;

import com.blazehost.core.model.RelayPreference;
import com.blazehost.core.model.Visibility;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class BlazeHostConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    @SerializedName("apiBaseUrl")
    public String apiBaseUrl = "auto";
    @SerializedName("notifications")
    public boolean notifications = true;
    @SerializedName("notifyFriendOnline")
    public boolean notifyFriendOnline = true;
    @SerializedName("notifyFriendOffline")
    public boolean notifyFriendOffline = true;
    @SerializedName("notifyMessages")
    public boolean notifyMessages = true;
    @SerializedName("notifyInvites")
    public boolean notifyInvites = true;
    @SerializedName("rememberMe")
    public boolean rememberMe = true;
    @SerializedName("autoAcceptInvitesFromFriends")
    public boolean autoAcceptInvitesFromFriends = false;
    @SerializedName("defaultVisibility")
    public Visibility defaultVisibility = Visibility.PRIVATE;
    @SerializedName("defaultMaxPlayers")
    public int defaultMaxPlayers = 8;
    @SerializedName("relayPreference")
    public RelayPreference relayPreference = RelayPreference.RELAY_FALLBACK;
    @SerializedName("sharePresenceLocation")
    public boolean sharePresenceLocation = true;
    @SerializedName("openMenuKey")
    public String openMenuKey = "key.keyboard.unknown";
    @SerializedName("sessionToken")
    public String sessionToken;

    public static BlazeHostConfig load(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return new BlazeHostConfig();
        }
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            BlazeHostConfig config = GSON.fromJson(json, BlazeHostConfig.class);
            return config == null ? new BlazeHostConfig() : config;
        } catch (IOException e) {
            return new BlazeHostConfig();
        }
    }

    public void save(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, GSON.toJson(this), StandardCharsets.UTF_8);
    }

    public BlazeHostConfig copyWithoutSecrets() {
        BlazeHostConfig copy = GSON.fromJson(GSON.toJson(this), BlazeHostConfig.class);
        copy.sessionToken = null;
        return copy;
    }
}
