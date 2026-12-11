package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public final class AccountSettings {
    @SerializedName("onlineVisible")
    public boolean onlineVisible = true;
    @SerializedName("allowInvites")
    public boolean allowInvites = true;
    @SerializedName("allowFriendRequests")
    public boolean allowFriendRequests = true;
    @SerializedName("notifyMessages")
    public boolean notifyMessages = true;
    @SerializedName("notifyInvites")
    public boolean notifyInvites = true;
    @SerializedName("notifyFriendOnline")
    public boolean notifyFriendOnline = true;
}
