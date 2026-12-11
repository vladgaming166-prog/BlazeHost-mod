package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class PublicSession {
    @SerializedName("id")
    public String id;
    @SerializedName("hostUsername")
    public String hostUsername;
    @SerializedName("worldName")
    public String worldName;
    @SerializedName("mcVersion")
    public String mcVersion;
    @SerializedName("protocolVersion")
    public int protocolVersion;
    @SerializedName("playerCount")
    public int playerCount;
    @SerializedName("maxPlayers")
    public int maxPlayers;
    @SerializedName("friendsOnly")
    public boolean friendsOnly;
    @SerializedName("visibility")
    public Visibility visibility;
    @SerializedName("pingMs")
    public int pingMs = -1;
    @SerializedName("allowOffline")
    public boolean allowOffline;
    @SerializedName("allowPremium")
    public boolean allowPremium;
}
