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
}
