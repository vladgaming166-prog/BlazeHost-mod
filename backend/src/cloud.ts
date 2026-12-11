import { createReadStream, existsSync, readFileSync } from "node:fs";
import type { FastifyInstance, FastifyRequest } from "fastify";
import { z } from "zod";
import type { Db } from "./db.js";
import { generateAccessCode, normalizeUsername, randomToken, sha256 } from "./crypto.js";
import type { EventHub } from "./events.js";
import { startMcBridge, type McBridge } from "./mcBridge.js";
import type { WsRelay } from "./wsRelay.js";
import {
  listEntries,
  makeFolder,
  mergeProperties,
  parseProperties,
  publicProperties,
  readTextFile,
  removeEntry,
  stringifyProperties,
  writeTextFile,
} from "./files.js";
import {
  cloudRuntimeStatus,
  consoleLines,
  createBackupArchive,
  isRunning,
  listPlayers,
  provisionerEnabled,
  provisionServer,
  sendCommand,
  serverDir,
  startServer,
  stopServer,
} from "./provisioner.js";

export interface CloudUser {
  id: string;
  username: string;
}

export interface CloudContext {
  db: Db;
  events: EventHub;
  authenticate: (request: FastifyRequest) => Promise<CloudUser>;
  acceptedFriendIds: (userId: string) => Promise<Set<string>>;
  wsRelay?: WsRelay;
  apiPort?: number;
}

const bridges = new Map<string, McBridge>();

export function cloudStatusPayload() {
  return cloudRuntimeStatus();
}

const createSchema = z.object({
  name: z.string().min(3).max(48),
  description: z.string().max(200).optional().default(""),
  visibility: z.enum(["private", "public"]).default("private"),
  software: z.enum(["vanilla", "paper", "fabric", "forge", "neoforge"]),
  mcVersion: z.string().min(1).max(32),
  maxPlayers: z.number().int().min(2).max(80).default(20),
  region: z.string().min(1).max(32).default("auto"),
  ramMb: z.number().int().min(512).max(1024).optional(),
});

export async function registerCloud(app: FastifyInstance, ctx: CloudContext): Promise<void> {
  const { db, events, authenticate, acceptedFriendIds, wsRelay } = ctx;
  const apiPort = ctx.apiPort ?? Number(process.env.PORT ?? 8787);

  app.get("/v1/cloud/status", async () => cloudStatusPayload());

  app.get("/v1/cloud/servers", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query(`SELECT * FROM cloud_servers WHERE owner_id = $1 AND deleted_at IS NULL ORDER BY created_at DESC`, [
      user.id,
    ]);
    const servers = [];
    for (const row of rows.rows) {
      servers.push(await toServer(row));
    }
    return { servers, ...cloudStatusPayload() };
  });

  app.post("/v1/cloud/servers", async (request, reply) => {
    const user = await authenticate(request);
    const body = createSchema.parse(request.body);
    if (!provisionerEnabled()) {
      return reply.code(501).send({
        code: "provisioning_unavailable",
        error: cloudStatusPayload().error,
        available: false,
      });
    }
    const existing = await db.query(
      `SELECT COUNT(*)::int AS n FROM cloud_servers WHERE owner_id = $1 AND deleted_at IS NULL`,
      [user.id],
    );
    if (Number((existing.rows[0] as { n: number }).n) >= 2) {
      return reply.code(429).send({ code: "server_limit", error: "You can have at most 2 cloud servers." });
    }
    const software = body.software === "paper" ? "paper" : "vanilla";
    const ramMb = body.ramMb ?? 1024;
    const inserted = await db.query(
      `INSERT INTO cloud_servers (owner_id, name, description, visibility, software, mc_version, max_players, region, status, ram_mb, error_message)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,'provisioning',$9,$10)
       RETURNING *`,
      [
        user.id,
        body.name,
        body.description || null,
        body.visibility,
        software,
        body.mcVersion,
        body.maxPlayers,
        body.region,
        ramMb,
        body.software === software ? null : `${body.software} installer is not bundled; a ${software} server will be created so vanilla clients can join.`,
      ],
    );
    const row = inserted.rows[0] as Record<string, unknown>;
    void (async () => {
      try {
        const result = await provisionServer({
          id: String(row.id),
          name: body.name,
          software,
          mcVersion: body.mcVersion,
          maxPlayers: body.maxPlayers,
          ramMb,
          motd: body.name,
        });
        const join = await publishJoin(db, wsRelay, apiPort, {
          id: String(row.id),
          ownerId: user.id,
          name: body.name,
          mcVersion: result.mcVersion,
          visibility: body.visibility,
          maxPlayers: body.maxPlayers,
          mcPort: result.port,
        });
        const hostname = publicHostname(result.hostname);
        await db.query(
          `UPDATE cloud_servers SET status = 'online', hostname = $2, mc_version = $3, software = $4, join_code = $5, updated_at = NOW(), error_message = NULL WHERE id = $1`,
          [row.id, hostname, result.mcVersion, result.software, join.code],
        );
        events.send(user.id, "cloud_ready", { id: row.id, hostname, joinCode: join.code });
      } catch (error) {
        const message = error instanceof Error ? error.message : "Provisioning failed.";
        await db.query(`UPDATE cloud_servers SET status = 'error', error_message = $2, updated_at = NOW() WHERE id = $1`, [
          row.id,
          message,
        ]);
      }
    })();
    return await toServer(row);
  });

  app.get("/v1/cloud/servers/:id", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    return toServer(server);
  });

  app.post("/v1/cloud/servers/:id/start", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    if (!provisionerEnabled()) {
      return reply.code(501).send({ code: "provisioning_unavailable", error: cloudStatusPayload().error });
    }
    await db.query(`UPDATE cloud_servers SET status = 'provisioning', updated_at = NOW() WHERE id = $1`, [server.id]);
    try {
      const result = await startServer(String(server.id), String(server.software), String(server.mc_version), Number(server.ram_mb ?? 1024));
      const join = await publishJoin(db, wsRelay, apiPort, {
        id: String(server.id),
        ownerId: user.id,
        name: String(server.name),
        mcVersion: result.mcVersion,
        visibility: String(server.visibility),
        maxPlayers: Number(server.max_players ?? 20),
        mcPort: result.port,
      });
      const hostname = publicHostname(result.hostname);
      await db.query(`UPDATE cloud_servers SET status = 'online', hostname = $2, join_code = $3, updated_at = NOW(), error_message = NULL WHERE id = $1`, [
        server.id,
        hostname,
        join.code,
      ]);
      return { ok: true, hostname, joinCode: join.code, status: "online" };
    } catch (error) {
      const message = error instanceof Error ? error.message : "Start failed.";
      await db.query(`UPDATE cloud_servers SET status = 'error', error_message = $2, updated_at = NOW() WHERE id = $1`, [
        server.id,
        message,
      ]);
      return reply.code(500).send({ code: "start_failed", error: message });
    }
  });

  app.post("/v1/cloud/servers/:id/stop", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    stopServer(String(server.id));
    unpublishJoin(db, wsRelay, String(server.id));
    await db.query(`UPDATE cloud_servers SET status = 'offline', updated_at = NOW() WHERE id = $1`, [server.id]);
    return { ok: true, status: "offline" };
  });

  app.post("/v1/cloud/servers/:id/restart", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const server = await loadServer(db, id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    stopServer(id);
    await new Promise((resolve) => setTimeout(resolve, 2500));
    const result = await startServer(id, String(server.software), String(server.mc_version), Number(server.ram_mb ?? 1024));
    const join = await publishJoin(db, wsRelay, apiPort, {
      id,
      ownerId: user.id,
      name: String(server.name),
      mcVersion: result.mcVersion,
      visibility: String(server.visibility),
      maxPlayers: Number(server.max_players ?? 20),
      mcPort: result.port,
    });
    const hostname = publicHostname(result.hostname);
    await db.query(`UPDATE cloud_servers SET status = 'online', hostname = $2, join_code = $3, updated_at = NOW() WHERE id = $1`, [id, hostname, join.code]);
    return { ok: true, hostname, joinCode: join.code, status: "online" };
  });

  app.delete("/v1/cloud/servers/:id", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const server = await loadServer(db, id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    stopServer(id);
    unpublishJoin(db, wsRelay, id);
    await db.query(`UPDATE cloud_servers SET deleted_at = NOW(), status = 'deleted', updated_at = NOW() WHERE id = $1`, [id]);
    return { ok: true };
  });

  app.get("/v1/cloud/servers/:id/console", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    return { lines: consoleLines(String(server.id)), running: await isRunning(String(server.id)) };
  });

  app.post("/v1/cloud/servers/:id/console", async (request, reply) => {
    const user = await authenticate(request);
    const body = z.object({ command: z.string().min(1).max(500) }).parse(request.body);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    if (!await sendCommand(String(server.id), body.command)) {
      return reply.code(409).send({ code: "offline", error: "That server is not running." });
    }
    return { ok: true };
  });

  app.get("/v1/cloud/servers/:id/files", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const path = String((request.query as { path?: string }).path || ".");
    try {
      return { path, entries: listEntries(serverDir(String(server.id)), path) };
    } catch (error) {
      return sendFileError(reply, error);
    }
  });

  app.get("/v1/cloud/servers/:id/files/content", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    try {
      return readTextFile(serverDir(String(server.id)), String((request.query as { path?: string }).path || ""));
    } catch (error) {
      return sendFileError(reply, error);
    }
  });

  app.put("/v1/cloud/servers/:id/files/content", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const body = z.object({ path: z.string().min(1).max(240), content: z.string().max(512 * 1024) }).parse(request.body);
    try {
      return writeTextFile(serverDir(String(server.id)), body.path, body.content);
    } catch (error) {
      return sendFileError(reply, error);
    }
  });

  app.post("/v1/cloud/servers/:id/files/mkdir", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const body = z.object({ path: z.string().min(1).max(240) }).parse(request.body);
    try {
      return makeFolder(serverDir(String(server.id)), body.path);
    } catch (error) {
      return sendFileError(reply, error);
    }
  });

  app.delete("/v1/cloud/servers/:id/files", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const path = String((request.query as { path?: string }).path || "");
    try {
      removeEntry(serverDir(String(server.id)), path);
      return { ok: true };
    } catch (error) {
      return sendFileError(reply, error);
    }
  });

  app.get("/v1/cloud/servers/:id/properties", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const file = `${serverDir(String(server.id))}/server.properties`;
    if (!existsSync(file)) {
      return { properties: {} };
    }
    return { properties: publicProperties(parseProperties(readFileSync(file, "utf8"))) };
  });

  app.put("/v1/cloud/servers/:id/properties", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const body = z.object({ properties: z.record(z.string(), z.string()) }).parse(request.body);
    const file = `${serverDir(String(server.id))}/server.properties`;
    const current = existsSync(file) ? parseProperties(readFileSync(file, "utf8")) : {};
    const merged = mergeProperties(current, body.properties);
    writeTextFile(serverDir(String(server.id)), "server.properties", stringifyProperties(merged));
    return { properties: publicProperties(merged), restartRequired: true };
  });

  app.get("/v1/cloud/servers/:id/players", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    return { players: await listPlayers(String(server.id)), running: await isRunning(String(server.id)) };
  });

  app.post("/v1/cloud/servers/:id/backups", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    try {
      const archive = createBackupArchive(String(server.id));
      const inserted = await db.query(
        `INSERT INTO cloud_backups (server_id, label, size_bytes) VALUES ($1,$2,$3) RETURNING id, label, size_bytes, created_at`,
        [server.id, archive.fileName, archive.size],
      );
      return inserted.rows[0];
    } catch (error) {
      return sendFileError(reply, error);
    }
  });

  app.get("/v1/cloud/servers/:id/backups", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const rows = await db.query(
      `SELECT id, label, size_bytes AS sizeBytes, created_at AS createdAt FROM cloud_backups WHERE server_id = $1 ORDER BY created_at DESC LIMIT 20`,
      [server.id],
    );
    return { backups: rows.rows };
  });

  app.get("/v1/cloud/servers/:id/backups/:backupId", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const backup = await db.query<{ label: string }>(
      `SELECT label FROM cloud_backups WHERE id = $1 AND server_id = $2`,
      [(request.params as { backupId: string }).backupId, server.id],
    );
    if (!backup.rows.length) {
      return reply.code(404).send({ code: "not_found", error: "Backup not found." });
    }
    const file = `${serverDir(String(server.id))}/backups/${backup.rows[0].label}`;
    if (!existsSync(file)) {
      return reply.code(404).send({ code: "not_found", error: "Backup file is gone." });
    }
    reply.header("content-type", "application/gzip");
    reply.header("content-disposition", `attachment; filename="${backup.rows[0].label}"`);
    return reply.send(createReadStream(file));
  });

  app.post("/v1/cloud/servers/:id/share", async (request, reply) => {
    const user = await authenticate(request);
    const body = z.object({ username: z.string(), role: z.enum(["view", "manage", "admin"]).default("view") }).parse(request.body);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    const friends = await acceptedFriendIds(user.id);
    const target = await db.query<{ id: string }>(`SELECT id FROM users WHERE username_normalized = $1`, [
      normalizeUsername(body.username),
    ]);
    if (!target.rows.length || !friends.has(target.rows[0].id)) {
      return reply.code(403).send({ code: "not_friends", error: "You can only share cloud servers with accepted friends." });
    }
    await db.query(
      `INSERT INTO cloud_collaborators (server_id, user_id, role) VALUES ($1,$2,$3)
       ON CONFLICT (server_id, user_id) DO UPDATE SET role = $3`,
      [server.id, target.rows[0].id, body.role],
    );
    return { ok: true };
  });

  app.get("/v1/cloud/public", async (request) => {
    await authenticate(request);
    const rows = await db.query(
      `SELECT * FROM cloud_servers WHERE visibility = 'public' AND deleted_at IS NULL AND status = 'online' ORDER BY updated_at DESC LIMIT 50`,
    );
    const servers = [];
    for (const row of rows.rows) {
      servers.push(await toServer(row));
    }
    return { servers, ...cloudStatusPayload() };
  });
}

async function loadServer(db: Db, id: string, userId: string) {
  const rows = await db.query(`SELECT * FROM cloud_servers WHERE id = $1 AND owner_id = $2 AND deleted_at IS NULL`, [id, userId]);
  return rows.rows[0] ?? null;
}

function sendFileError(reply: { code: (status: number) => { send: (body: unknown) => unknown } }, error: unknown) {
  const status = typeof (error as { statusCode?: number }).statusCode === "number"
    ? (error as { statusCode: number }).statusCode
    : 400;
  const message = error instanceof Error ? error.message : "File request failed.";
  return reply.code(status).send({ code: "files", error: message });
}

async function toServer(row: Record<string, unknown>) {
  const id = String(row.id);
  const running = await isRunning(id);
  return {
    id: row.id,
    name: row.name,
    description: row.description,
    visibility: row.visibility,
    software: row.software,
    mcVersion: row.mc_version,
    maxPlayers: row.max_players,
    region: row.region,
    hostname: row.hostname,
    status: running ? "online" : row.status === "provisioning" ? "provisioning" : row.status === "error" ? "error" : "offline",
    errorMessage: row.error_message,
    ramMb: row.ram_mb,
    cpuMillis: row.cpu_millis,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    running,
    joinCode: row.join_code ?? null,
  };
}

function publicHostname(hostname: string): string | null {
  const host = hostname.replace(/:\d+$/, "");
  if (!host || host === "127.0.0.1" || host === "localhost") {
    return null;
  }
  return hostname;
}

async function publishJoin(
  db: Db,
  wsRelay: WsRelay | undefined,
  apiPort: number,
  server: { id: string; ownerId: string; name: string; mcVersion: string; visibility: string; maxPlayers: number; mcPort: number },
): Promise<{ code: string }> {
  const code = generateAccessCode();
  const hostToken = randomToken();
  await db.query(
    `INSERT INTO host_sessions (
        id, host_user_id, visibility, access_code_hash, world_name, mc_version, protocol_version,
        max_players, host_relay_token_hash, status, relay_preference, last_heartbeat_at)
     VALUES ($1,$2,$3,$4,$5,$6,0,$7,$8,'live','websocket', NOW())
     ON CONFLICT (id) DO UPDATE SET
        access_code_hash = $4,
        host_relay_token_hash = $8,
        status = 'live',
        world_name = $5,
        mc_version = $6,
        last_heartbeat_at = NOW(),
        stopped_at = NULL`,
    [server.id, server.ownerId, server.visibility === "public" ? "public" : "private", sha256(code), server.name, server.mcVersion, server.maxPlayers, sha256(hostToken)],
  );
  bridges.get(server.id)?.close();
  if (wsRelay) {
    wsRelay.prepare(server.id, hostToken);
    bridges.set(server.id, startMcBridge({ apiPort, sessionId: server.id, token: hostToken, mcPort: server.mcPort }));
  }
  return { code };
}

function unpublishJoin(db: Db, wsRelay: WsRelay | undefined, id: string): void {
  bridges.get(id)?.close();
  bridges.delete(id);
  wsRelay?.release(id);
  void db.query(`UPDATE host_sessions SET status = 'stopped', stopped_at = NOW() WHERE id = $1 AND status IN ('starting','live')`, [id]);
}
