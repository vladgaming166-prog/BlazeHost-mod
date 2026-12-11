package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

/**
 * BlazeHost identity is independent of Mojang/Microsoft authentication.
 * PREMIUM_LINKED means the local Minecraft session reported an online-mode profile.
 * That is a client-side claim used for host filters; it is never treated as a stolen Mojang login.
 */
public enum AccountKind {
    @SerializedName("offline")
    OFFLINE,
    @SerializedName("premium_linked")
    PREMIUM_LINKED
}
