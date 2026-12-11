package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class UserProfile {
    @SerializedName("id")
    public String id;
    @SerializedName("username")
    public String username;
    @SerializedName("accountKind")
    public AccountKind accountKind;
    @SerializedName("minecraftUuid")
    public String minecraftUuid;
    @SerializedName("minecraftName")
    public String minecraftName;
    @SerializedName("premiumVerified")
    public boolean premiumVerified;
    @SerializedName("createdAt")
    public String createdAt;
    @SerializedName("usernameChangedAt")
    public String usernameChangedAt;
    @SerializedName("friendCount")
    public int friendCount;
    @SerializedName("isSelf")
    public boolean isSelf;
    @SerializedName("isFriend")
    public boolean isFriend;
    @SerializedName("online")
    public boolean online;
    @SerializedName("location")
    public String location;
    @SerializedName("mcVersion")
    public String mcVersion;
    @SerializedName("activity")
    public String activity;
    @SerializedName("hosting")
    public boolean hosting;
    @SerializedName("hostSessionId")
    public String hostSessionId;
}
