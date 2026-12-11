# BlazeHost

## Fabric JAR downloads

One JAR cannot run on every Minecraft version. Download the file that matches your game:

- **Minecraft 26.3 (Fabric):** https://github.com/vladgaming166-prog/BlazeHost-mod/raw/cursor/blazehost-complete-mod-b244/dist/blazehost-fabric-26.3-1.0.7.jar
- **Minecraft 26.2 (Fabric):** https://github.com/vladgaming166-prog/BlazeHost-mod/raw/cursor/blazehost-complete-mod-b244/dist/blazehost-fabric-26.2-1.0.7.jar
- **Minecraft 26.1.2 (Fabric):** https://github.com/vladgaming166-prog/BlazeHost-mod/raw/cursor/blazehost-complete-mod-b244/dist/blazehost-fabric-26.1.2-1.0.7.jar
- **Minecraft 1.21.11 (Fabric):** https://github.com/vladgaming166-prog/BlazeHost-mod/raw/cursor/blazehost-complete-mod-b244/dist/blazehost-fabric-1.21.11-1.0.10.jar
- **Minecraft 1.21.1 (Fabric):** https://github.com/vladgaming166-prog/BlazeHost-mod/raw/cursor/blazehost-complete-mod-b244/dist/blazehost-fabric-1.21.1-1.0.0.jar
- **Minecraft 1.20.1 (Forge):** https://github.com/vladgaming166-prog/BlazeHost-mod/raw/cursor/blazehost-complete-mod-b244/dist/blazehost-forge-1.20.1-1.0.9.jar
- **Minecraft 1.20.1 (Fabric):** https://github.com/vladgaming166-prog/BlazeHost-mod/raw/cursor/blazehost-complete-mod-b244/dist/blazehost-fabric-1.20.1-1.0.0.jar

Drop the JAR into `.minecraft/mods` with Fabric Loader installed. Files also live in [`dist/`](dist/).


BlazeHost turns a Minecraft **singleplayer world** into a joinable multiplayer world for other BlazeHost players — without buying a dedicated server or opening ports.

The in-game UI is vanilla Minecraft (buttons, fonts, pause menu, multiplayer screen). Dedicated servers also have a web manager (login, create, console) on the BlazeHost API home page.

## What works

- **Private worlds** with a unique 6-character access code, regenerate, stop hosting
- **Public worlds** in a BlazeHost server browser (search, version filter, friends filter, sort by players/ping)
- **START HOSTING** publishes the integrated server, opens a reverse relay tunnel, and registers the session
- Chat message: `§aHost started! §7The code is: §eXXXXXX`
- **BlazeHost accounts** for premium and offline launchers (separate from Mojang auth; usernames are unique)
- **Friends** (add / search / accept / decline / remove / block / online status / Minecraft version / hosting) stored on the backend
- **Private messages** between friends (history, unread, live events)
- **Invite friends** from inside a world (BlazeHost-hosted sessions use the relay, not a LAN IP)
- **My Servers** panel for 24/7 cloud hosting (provisioning requires a Docker node; see `docs/CLOUD_SERVERS.md`)
- **Relay**: guests never see the host IP; NAT/CGNAT is handled by an outbound host tunnel
- **World sync** is vanilla Minecraft (host IntegratedServer is authoritative)

## Layout

```
core/        Minecraft-free Java client (API, codes, relay tunnel)
relay/       TCP relay + admin API
backend/     TypeScript API + PGlite/Postgres
minecraft/   Per-version, per-loader mods (separate JARs)
  family-26/     Minecraft 26.1–26.3  (Java 25, Fabric + NeoForge)
  family-121/    1.20.4–1.21.11       (Java 21, Fabric + NeoForge)
  family-120/    1.20.1               (Java 17, Fabric + Forge)
  family-116/    1.16.5–1.19.4        (Java 17, Fabric + Forge)
```

One compiled JAR is **not** valid for every Minecraft version. `minecraft/versions.json` is the matrix.

Supported loaders:

- Fabric for every family
- Forge for 1.16.5 and 1.20.1
- NeoForge for 1.21.1 and 26.3 (Forge does not exist on those versions)

## Run the backend and relay

```bash
# tests (no Docker required — backend uses embedded PGlite)
./scripts/test.sh

# local services
./scripts/dev-relay.sh          # :25580 control, :8788 admin
./scripts/dev-backend.sh        # :8787 API  (PGlite by default)
```

Production-style Postgres + Redis:

```bash
cp backend/.env.example backend/.env
# set DATABASE_URL, BLAZEHOST_RELAY_SECRET, BLAZEHOST_RELAY_PUBLIC_HOST
docker compose up postgres redis
cd backend && npm install && npm start
./gradlew :relay:run
```

Point the mod at the API with **Settings → API URL** (default `http://127.0.0.1:8787`). Never put relay secrets in the client.

## Build the mods

Java 25 is required to *run Gradle* for the 26.x family. Older families use toolchains.

Java **25** is required to run Gradle for the 26.x family (Minecraft 26.3 itself needs Java 25). Older families select their own toolchains.

Verified in this repository against **real Minecraft 26.3**:

```bash
export JAVA_HOME=/path/to/jdk-25
./scripts/test.sh
./gradlew :fabric-26.3:build -PincludeMinecraft=true -PminecraftFamily=26
```

The Fabric 26.3 JAR is written to `minecraft/family-26/fabric/build/libs/`. It nests `core` (API client + relay tunnel).

Other version/loader modules are separate Gradle projects. Include one family at a time so Loom/Forge plugins do not mix:

```bash
./gradlew :neoforge-26.3:build -PincludeMinecraft=true -PminecraftFamily=26
./gradlew :fabric-1.21.1:build -PincludeMinecraft=true -PminecraftFamily=121
./gradlew :neoforge-1.21.1:build -PincludeMinecraft=true -PminecraftFamily=121
./gradlew :fabric-1.20.1:build -PincludeMinecraft=true -PminecraftFamily=120
./gradlew :forge-1.20.1:build -PincludeMinecraft=true -PminecraftFamily=120
./gradlew :fabric-1.16.5:build -PincludeMinecraft=true -PminecraftFamily=116
./gradlew :forge-1.16.5:build -PincludeMinecraft=true -PminecraftFamily=116
```

Drop the resulting JAR from `*/build/libs/` into `.minecraft/mods` for that exact game version and loader.

Adding another version: copy the closest `minecraft/family-*` module, pin `minecraft` / loader / API versions, keep using `:core`. Do not reuse another version's remapped JAR.

## In-game

1. First launch: register a unique BlazeHost username (ESC is not required; the BlazeHost button also opens setup).
2. Singleplayer → ESC → **BlazeHost** → Host World → Private or Public → **START HOSTING**.
3. Multiplayer → **BlazeHost** → browse public worlds or **Enter Code**.
4. On any server, default keybind (unassigned) or the BlazeHost menu → **Invite Friends**.

## Security notes

- Host files and other worlds are never shared; guests only speak Minecraft protocol to the integrated server.
- Disconnecting a guest is a normal Minecraft disconnect; the host continues saving as usual.
- Cracked/offline support means *BlazeHost accounts*, not a Mojang session bypass.
- Invite-to-any-server cannot log a friend into a premium-only or whitelisted server they are not allowed to use.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the networking design.
