package com.blazehost.core.model;

import com.google.gson.annotations.SerializedName;

public enum RelayPreference {
    @SerializedName("always_relay")
    ALWAYS_RELAY,
    @SerializedName("relay_fallback")
    RELAY_FALLBACK,
    @SerializedName("direct_only")
    DIRECT_ONLY
}
