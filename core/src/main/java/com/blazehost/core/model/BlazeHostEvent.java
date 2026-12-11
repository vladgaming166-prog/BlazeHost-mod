package com.blazehost.core.model;

import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;

public final class BlazeHostEvent {
    @SerializedName("type")
    public String type;
    @SerializedName("payload")
    public JsonObject payload;
}
