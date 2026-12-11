import type { FastifyInstance, FastifyRequest } from "fastify";
import { z } from "zod";
import type { Db } from "./db.js";
import { normalizeUsername } from "./crypto.js";
import type { EventHub } from "./events.js";
import {
  cloudRuntimeStatus,
  consoleLines,
  isRunning,
  provisionerEnabled,
  provisionServer,
  sendCommand,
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
}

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
  ramMb: z.number().int().min(512).max(8192).optional(),
});

export async function registerCloud(app: FastifyInstance, ctx: CloudContext): Promise<void> {
  const { db, events, authenticate, acceptedFriendIds } = ctx;

  app.get("/v1/cloud/status", async () => cloudStatusPayload());

  app.get("/v1/cloud/servers", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query(`SELECT * FROM cloud_servers WHERE owner_id = $1 AND deleted_at IS NULL ORDER BY created_at DESC`, [
      user.id,
    ]);
    return { servers: rows.rows.map(toServer), ...cloudStatusPayload() };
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
    if (Number((existing.rows[0] as { n: number }).n) >= 4) {
      return reply.code(429).send({ code: "server_limit", error: "You can have at most 4 cloud servers." });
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
        await db.query(
          `UPDATE cloud_servers SET status = 'online', hostname = $2, mc_version = $3, software = $4, updated_at = NOW(), error_message = NULL WHERE id = $1`,
          [row.id, result.hostname, result.mcVersion, result.software],
        );
        events.send(user.id, "cloud_ready", { id: row.id, hostname: result.hostname });
      } catch (error) {
        const message = error instanceof Error ? error.message : "Provisioning failed.";
        await db.query(`UPDATE cloud_servers SET status = 'error', error_message = $2, updated_at = NOW() WHERE id = $1`, [
          row.id,
          message,
        ]);
      }
    })();
    return toServer(row);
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
      await db.query(`UPDATE cloud_servers SET status = 'online', hostname = $2, updated_at = NOW(), error_message = NULL WHERE id = $1`, [
        server.id,
        result.hostname,
      ]);
      return { ok: true, hostname: result.hostname, status: "online" };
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
    await new Promise((resolve) => setTimeout(resolve, 1500));
    const result = await startServer(id, String(server.software), String(server.mc_version), Number(server.ram_mb ?? 1024));
    await db.query(`UPDATE cloud_servers SET status = 'online', hostname = $2, updated_at = NOW() WHERE id = $1`, [id, result.hostname]);
    return { ok: true, hostname: result.hostname, status: "online" };
  });

  app.delete("/v1/cloud/servers/:id", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const server = await loadServer(db, id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    stopServer(id);
    await db.query(`UPDATE cloud_servers SET deleted_at = NOW(), status = 'deleted', updated_at = NOW() WHERE id = $1`, [id]);
    return { ok: true };
  });

  app.get("/v1/cloud/servers/:id/console", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    return { lines: consoleLines(String(server.id)), running: isRunning(String(server.id)) };
  });

  app.post("/v1/cloud/servers/:id/console", async (request, reply) => {
    const user = await authenticate(request);
    const body = z.object({ command: z.string().min(1).max(500) }).parse(request.body);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    if (!sendCommand(String(server.id), body.command)) {
      return reply.code(409).send({ code: "offline", error: "That server is not running." });
    }
    return { ok: true };
  });

  app.get("/v1/cloud/servers/:id/files", async (request, reply) => {
    await authenticate(request);
    return { entries: ["server.properties", "world/", "logs/latest.log"] };
  });

  app.get("/v1/cloud/servers/:id/players", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    sendCommand(String(server.id), "list");
    return { players: [] };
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
    return { servers: rows.rows.map(toServer), ...cloudStatusPayload() };
  });
}

async function loadServer(db: Db, id: string, userId: string) {
  const rows = await db.query(`SELECT * FROM cloud_servers WHERE id = $1 AND owner_id = $2 AND deleted_at IS NULL`, [id, userId]);
  return rows.rows[0] ?? null;
}

function toServer(row: Record<string, unknown>) {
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
    status: row.status,
    errorMessage: row.error_message,
    ramMb: row.ram_mb,
    cpuMillis: row.cpu_millis,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}
