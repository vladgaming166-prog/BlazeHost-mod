package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class CloudStatus {
    @SerializedName("available")
    public boolean available;
    @SerializedName("nodeConfigured")
    public boolean nodeConfigured;
    @SerializedName("dockerAvailable")
    public boolean dockerAvailable;
    @SerializedName("hostnameDomain")
    public String hostnameDomain;
    @SerializedName("error")
    public String error;
    @SerializedName("vanillaJoin")
    public boolean vanillaJoin;
    @SerializedName("requiresClientMod")
    public boolean requiresClientMod;
}
