package com.blazehost.core.model;

public final class HostSettings {
    public Visibility visibility = Visibility.PRIVATE;
    public String worldName = "World";
    public String mcVersion;
    public int protocolVersion;
    public int maxPlayers = 8;
    public boolean friendsOnly;
    public boolean allowOffline = true;
    public boolean allowPremium = true;
    public boolean chatEnabled = true;
    public boolean pvpEnabled = true;
    public boolean playerDamageEnabled = true;
    public RelayPreference relayPreference = RelayPreference.RELAY_FALLBACK;

    public HostSettings copy() {
        HostSettings copy = new HostSettings();
        copy.visibility = visibility;
        copy.worldName = worldName;
        copy.mcVersion = mcVersion;
        copy.protocolVersion = protocolVersion;
        copy.maxPlayers = maxPlayers;
        copy.friendsOnly = friendsOnly;
        copy.allowOffline = allowOffline;
        copy.allowPremium = allowPremium;
        copy.chatEnabled = chatEnabled;
        copy.pvpEnabled = pvpEnabled;
        copy.playerDamageEnabled = playerDamageEnabled;
        copy.relayPreference = relayPreference;
        return copy;
    }
}
