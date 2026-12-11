# BlazeHost Cloud Servers

Cloud servers are **dedicated Minecraft Java processes** (Vanilla, Paper, Fabric, Forge, or NeoForge) that keep running when the owner closes Minecraft. They are **not** LAN worlds hosted from a player's PC.

Vanilla Minecraft clients join with a normal hostname. BlazeHost is **not** required on the guest client. There is no custom handshake.

## What this repository implements

| Layer | Status |
| --- | --- |
| Minecraft UI: My Servers, create wizard, status, honest errors | Implemented |
| HTTP API: `/v1/cloud/*` contracts, auth, ownership, share rules | Implemented |
| Database: `cloud_servers`, collaborators, backups | Implemented |
| Provisioning (Docker / VM / DNS) | **Not active** until a hosting node is configured |

`GET /v1/cloud/status` reports whether a node is ready. Java hosting is off unless `BLAZEHOST_CLOUD_NODE=1` on a dedicated API host (never the published Grok Build app). Processes bind `127.0.0.1` unless you also set `BLAZEHOST_CLOUD_BIND=0.0.0.0` and `BLAZEHOST_CLOUD_PUBLIC_HOST`. It still **does not invent** `*.blazemc.host` DNS names.

## Hosting node

Run a dedicated machine (not the Minecraft client):

1. Install Docker Engine.
2. Point a wildcard DNS record `*.blazemc.host` (or your domain) at the node.
3. Set environment:

```bash
export BLAZEHOST_CLOUD_NODE=1
export BLAZEHOST_CLOUD_BIND=127.0.0.1
export BLAZEHOST_CLOUD_DATA_DIR=/var/lib/blazehost/servers
# never put these in the Minecraft mod
export DATABASE_URL=postgres://...
```

4. Start `backend` on that machine. The Minecraft mod talks only to the public HTTPS API.

The node must:

- Create one container (or VM) per server with CPU/RAM limits
- Persist `/world`, `/plugins`, `/mods`, `server.properties`
- Expose TCP 25565 (or a unique port) through the hostname
- Restart on crash
- Take backups on a retention schedule
- Never expose the Docker socket, DB password, or admin keys to clients

Until that node exists, the in-game panel shows that 24/7 hosting is not provisioned. That is intentional.

## Vanilla join path

```
Official launcher → Multiplayer → Add Server → survival-123.blazemc.host → Join
```

Paper and Vanilla servers accept unmodified clients. Fabric/Forge/NeoForge servers do too when no client-side mods are installed.

## Player-hosted worlds vs cloud servers

| | Player-hosted world | Cloud server |
| --- | --- | --- |
| Process | IntegratedServer in the owner's Minecraft | Dedicated server jar in a container |
| Owner closes Minecraft | World goes offline | Server stays up |
| Guest needs BlazeHost | Yes (relay + account) | No (vanilla IP) |
| Address | Relay / access code | Public hostname |
