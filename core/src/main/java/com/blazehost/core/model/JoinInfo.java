package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class JoinInfo {
    @SerializedName("sessionId")
    public String sessionId;
    @SerializedName("hostUsername")
    public String hostUsername;
    @SerializedName("worldName")
    public String worldName;
    @SerializedName("mcVersion")
    public String mcVersion;
    @SerializedName("protocolVersion")
    public int protocolVersion;
    @SerializedName("connectHost")
    public String connectHost;
    @SerializedName("connectPort")
    public int connectPort;
    @SerializedName("viaRelay")
    public boolean viaRelay;
    @SerializedName("offlineUsername")
    public String offlineUsername;
}
