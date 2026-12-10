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
    @SerializedName("mcVersion")
    public String mcVersion;
    @SerializedName("activity")
    public String activity;
    @SerializedName("hosting")
    public boolean hosting;
    @SerializedName("hostSessionId")
    public String hostSessionId;
    @SerializedName("incoming")
    public boolean incoming;
    @SerializedName("accountKind")
    public AccountKind accountKind;

    public String statusLine() {
        StringBuilder line = new StringBuilder();
        line.append(username == null ? "?" : username);
        if ("pending".equals(status)) {
            line.append(incoming ? "  request" : "  sent");
        } else if (online) {
            line.append("  online");
            if (mcVersion != null && !mcVersion.isBlank()) {
                line.append("  ").append(mcVersion);
            }
            if (hosting) {
                line.append("  hosting");
            } else if (activity != null && !activity.isBlank()) {
                line.append("  ").append(activity);
            } else if (location != null && !location.isBlank()) {
                line.append("  ").append(location);
            }
        } else {
            line.append("  offline");
        }
        return line.toString();
    }
}
