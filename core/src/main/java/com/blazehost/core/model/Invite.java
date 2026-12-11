package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class Invite {
    @SerializedName("id")
    public String id;
    @SerializedName("fromUsername")
    public String fromUsername;
    @SerializedName("toUsername")
    public String toUsername;
    @SerializedName("serverAddress")
    public String serverAddress;
    @SerializedName("serverPort")
    public int serverPort;
    @SerializedName("serverName")
    public String serverName;
    @SerializedName("sessionId")
    public String sessionId;
    @SerializedName("inviteKind")
    public String inviteKind;
    @SerializedName("status")
    public String status;
    @SerializedName("expiresAt")
    public String expiresAt;
    @SerializedName("createdAt")
    public String createdAt;
}
