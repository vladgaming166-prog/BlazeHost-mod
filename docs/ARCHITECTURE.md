# BlazeHost architecture

BlazeHost does **not** reimplement Minecraft's world protocol. Singleplayer already runs an `IntegratedServer`. BlazeHost publishes that server, then tunnels vanilla Minecraft TCP through a relay so guests can join without port forwarding.

```
Guest Minecraft client  --vanilla TCP-->  Relay public port
                                              |
                                              | reverse tunnel (host outbound only)
                                              v
Host Minecraft IntegratedServer (LAN / offline-mode for BlazeHost identities)
```

## Components

| Piece | Role |
| --- | --- |
| `core/` | Minecraft-free Java library: API client, access codes, config, reverse-tunnel client |
| `backend/` | Accounts, friends, invites, public session directory, join grants |
| `relay/` | Authenticated TCP splice. Guests never receive the host's IP |
| `minecraft/family-*` | Version-specific Fabric/Forge/NeoForge mods: native GUI, mixins, LAN publish, gamerules |

Each Minecraft version + loader is a **separate Gradle project and JAR**. See `minecraft/versions.json`.

## Identity

BlazeHost accounts are independent of Mojang/Microsoft.

- Offline / "cracked" launchers sign into BlazeHost with username + password.
- Premium clients may *link* the local Minecraft profile UUID as a claim (`premium_linked`). BlazeHost never accepts a Minecraft access token and never pretends an offline account is a premium Mojang account.
- Hosts choose whether offline and/or premium-linked players may join.

Session tokens are random 256-bit values stored as SHA-256 hashes. New passwords use Argon2id (legacy scrypt hashes still verify). Access codes are hashed; only the host client displays the plaintext code.

Private messages, friend search, privacy settings, and world invitations (including hosted-session invites) live in `backend/src/social.ts`. Dedicated 24/7 cloud servers are specified in [CLOUD_SERVERS.md](CLOUD_SERVERS.md); provisioning stays off until a Docker hosting node is configured.

## Joining

1. Guest clicks Join or enters a code.
2. Backend checks visibility, friends-only, blocks, account kind, and live status.
3. Backend creates a short-lived **join grant** for that BlazeHost username.
4. Guest's Minecraft client connects to the **relay public host:port** (vanilla handshake).
5. Relay notifies the host tunnel (`OPEN connId`). The host opens a DATA stream and splices it onto `127.0.0.1:<lanPort>`.
6. Vanilla IntegratedServer syncs chunks, entities, inventory, chat, time, weather, dimensions, death/respawn and world saves. The host remains authoritative.
7. Extra guests beyond `maxPlayers` are refused at the relay. Unknown names can be kicked by the host allowlist.

The host's private IP is never sent to guests.

## Invites to arbitrary servers

When you are already connected to a normal multiplayer server, Invite Friends sends that **exact client address and port** (the same destination you used). The friend then uses vanilla `ConnectScreen` to connect there.

This does **not** require the target server to install BlazeHost. It also cannot bypass:

- online-mode / Microsoft authentication
- whitelist, ban list, VPN blocks
- Velocity/Bungee logins that require a specific forwarding secret
- servers that transfer you to an internal backend IP (we invite to the address the *client* connected to, which is usually the proxy)

Private RFC1918 addresses are rejected so we do not send unroutable LAN IPs to friends.

## NAT / CGNAT

Direct inbound connections are not assumed. The host always makes an **outbound** control connection to the relay. Optional `prefer_direct` only advertises a public address if the host configured one; otherwise traffic stays on the relay.
