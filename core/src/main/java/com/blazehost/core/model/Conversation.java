package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class Conversation {
    @SerializedName("username")
    public String username;
    @SerializedName("lastMessage")
    public String lastMessage;
    @SerializedName("lastAt")
    public String lastAt;
    @SerializedName("unread")
    public int unread;
    @SerializedName("online")
    public boolean online;
}
