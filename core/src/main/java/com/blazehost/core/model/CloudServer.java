package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class CloudServer {
    @SerializedName("id")
    public String id;
    @SerializedName("name")
    public String name;
    @SerializedName("description")
    public String description;
    @SerializedName("visibility")
    public String visibility;
    @SerializedName("software")
    public String software;
    @SerializedName("mcVersion")
    public String mcVersion;
    @SerializedName("maxPlayers")
    public int maxPlayers;
    @SerializedName("region")
    public String region;
    @SerializedName("hostname")
    public String hostname;
    @SerializedName("joinCode")
    public String joinCode;
    @SerializedName("status")
    public String status;
    @SerializedName("errorMessage")
    public String errorMessage;
    @SerializedName("ramMb")
    public int ramMb;
    @SerializedName("createdAt")
    public String createdAt;
}
