package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class FriendEntry {
    @SerializedName("id")
    public String id;
    @SerializedName("username")
    public String username;
    @SerializedName("status")
    public String status;
    @SerializedName("online")
    public boolean online;
    @SerializedName("location")
    public String location;
    @SerializedName("incoming")
    public boolean incoming;
    @SerializedName("accountKind")
    public AccountKind accountKind;
}
