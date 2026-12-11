package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class HostSession {
    @SerializedName("id")
    public String id;
    @SerializedName("accessCode")
    public String accessCode;
    @SerializedName("visibility")
    public Visibility visibility;
    @SerializedName("worldName")
    public String worldName;
    @SerializedName("mcVersion")
    public String mcVersion;
    @SerializedName("protocolVersion")
    public int protocolVersion;
    @SerializedName("maxPlayers")
    public int maxPlayers;
    @SerializedName("playerCount")
    public int playerCount;
    @SerializedName("friendsOnly")
    public boolean friendsOnly;
    @SerializedName("allowOffline")
    public boolean allowOffline;
    @SerializedName("allowPremium")
    public boolean allowPremium;
    @SerializedName("chatEnabled")
    public boolean chatEnabled;
    @SerializedName("pvpEnabled")
    public boolean pvpEnabled;
    @SerializedName("playerDamageEnabled")
    public boolean playerDamageEnabled;
    @SerializedName("status")
    public String status;
    @SerializedName("relay")
    public RelayEndpoint relay;
    @SerializedName("hostRelayToken")
    public String hostRelayToken;
}
