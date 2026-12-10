package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class RelayEndpoint {
    @SerializedName("controlHost")
    public String controlHost;
    @SerializedName("controlPort")
    public int controlPort;
    @SerializedName("publicHost")
    public String publicHost;
    @SerializedName("publicPort")
    public int publicPort;
}
