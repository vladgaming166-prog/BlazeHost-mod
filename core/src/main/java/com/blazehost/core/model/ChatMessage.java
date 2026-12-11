package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class ChatMessage {
    @SerializedName("id")
    public String id;
    @SerializedName("fromUsername")
    public String fromUsername;
    @SerializedName("body")
    public String body;
    @SerializedName("createdAt")
    public String createdAt;
    @SerializedName("mine")
    public boolean mine;
    @SerializedName("read")
    public boolean read;
}
