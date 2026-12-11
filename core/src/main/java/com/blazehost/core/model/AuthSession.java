package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class AuthSession {
    @SerializedName("token")
    public String token;
    @SerializedName("expiresAt")
    public String expiresAt;
    @SerializedName("user")
    public UserProfile user;
}
