package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class RelayEndpoint {
    @SerializedName("mode")
    public String mode;
    @SerializedName("controlHost")
    public String controlHost;
    @SerializedName("controlPort")
    public int controlPort;
    @SerializedName("publicHost")
    public String publicHost;
    @SerializedName("publicPort")
    public int publicPort;

    public boolean websocket() {
        return "websocket".equalsIgnoreCase(mode) || "ws".equalsIgnoreCase(controlHost) || "ws".equalsIgnoreCase(publicHost);
    }
}
