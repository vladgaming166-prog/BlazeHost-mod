# What is implemented and what was tested

## Implemented (real, not placeholders)

- BlazeHost backend: registration, login, unique usernames, scrypt passwords, hashed session tokens
- Private access codes (6-character, hashed at rest, regenerable)
- Public session directory with search, version filter, friends filter
- Join grants, friends, blocks, invites to an exact `host:port`
- Relay: host outbound reverse tunnel, per-session public port, authenticated DATA splice
- Minecraft 26.3 Fabric mod: pause/multiplayer **BlazeHost** buttons, native screens, IntegratedServer LAN publish, gamerules, chat/damage toggles, keybind, notifications
- World synchronization: vanilla IntegratedServer (chunks, entities, inventory, chat, time, weather, dimensions, death/respawn, saves). The host remains authoritative; guests never receive host filesystem access or the host IP.

## Tested here

| Check | Result |
| --- | --- |
| `./gradlew :core:test :relay:test` | Pass, including a guest TCP byte-splice through the relay onto a local "Minecraft" port |
| `cd backend && npm test` | Pass: duplicate usernames, private code join, public listing/stop, friends + invite to `mc.hypixel.net:25565`, RFC1918 invite rejected |
| `./gradlew :fabric-26.3:build -PincludeMinecraft=true -PminecraftFamily=26` | Pass against downloaded Minecraft 26.3 |

## Not launched in this environment

A full Minecraft client was not started (no GPU game runtime). Mixin injection of `PauseScreen.init` / `JoinMultiplayerScreen.init` matches 26.3 source, but in-game layout at every resolution still needs a player to click through.

## Other Minecraft families

`family-121`, `family-120` and `family-116` share the same backend/relay/core. Their GUI sources are adapted copies and must be compiled with `-PminecraftFamily=...` against that version's jar. Screen method names differ (`setScreen` vs `gui.setScreen`, `GameType` vs `MultiplayerScope`, etc.).
