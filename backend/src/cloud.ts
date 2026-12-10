import { execFileSync } from "node:child_process";
import type { FastifyInstance, FastifyRequest } from "fastify";
import { z } from "zod";
import type { Db } from "./db.js";
import { normalizeUsername } from "./crypto.js";
import type { EventHub } from "./events.js";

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

function dockerAvailable(): boolean {
  try {
    execFileSync("docker", ["info"], { stdio: "ignore", timeout: 2500 });
    return true;
  } catch {
    return false;
  }
}

export function cloudNodeReady(): boolean {
  return process.env.BLAZEHOST_CLOUD_NODE === "1" && dockerAvailable();
}

export function cloudStatusPayload() {
  const node = process.env.BLAZEHOST_CLOUD_NODE === "1";
  const docker = dockerAvailable();
  const available = node && docker;
  return {
    available,
    nodeConfigured: node,
    dockerAvailable: docker,
    hostnameDomain: process.env.BLAZEHOST_CLOUD_DOMAIN ?? "blazemc.host",
    error: available
      ? null
      : "24/7 cloud servers need a dedicated BlazeHost hosting node with Docker, DNS for *.blazemc.host, and BLAZEHOST_CLOUD_NODE=1. This API will not invent IP addresses. See docs/CLOUD_SERVERS.md.",
    plans: [
      { id: "starter", ramMb: 2048, cpuMillis: 1000, maxPlayers: 20, storageGb: 10 },
      { id: "standard", ramMb: 4096, cpuMillis: 2000, maxPlayers: 40, storageGb: 25 },
      { id: "pro", ramMb: 8192, cpuMillis: 4000, maxPlayers: 80, storageGb: 50 },
    ],
    vanillaJoin: true,
    requiresClientMod: false,
  };
}

const createSchema = z.object({
  name: z.string().min(3).max(48),
  description: z.string().max(200).optional(),
  visibility: z.enum(["private", "public"]).default("private"),
  software: z.enum(["vanilla", "paper", "fabric", "forge", "neoforge"]),
  mcVersion: z.string().min(1).max(32),
  maxPlayers: z.number().int().min(2).max(80).default(20),
  region: z.string().min(1).max(32).default("auto"),
  ramMb: z.number().int().min(1024).max(8192).optional(),
});

export async function registerCloud(app: FastifyInstance, ctx: CloudContext): Promise<void> {
  const { db, events, authenticate, acceptedFriendIds } = ctx;

  app.get("/v1/cloud/status", async () => cloudStatusPayload());

  app.get("/v1/cloud/servers", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query(
      `SELECT * FROM cloud_servers WHERE owner_id = $1 AND deleted_at IS NULL ORDER BY created_at DESC`,
      [user.id],
    );
    return { servers: rows.rows.map(toServer), ...cloudStatusPayload() };
  });

  app.post("/v1/cloud/servers", async (request, reply) => {
    const user = await authenticate(request);
    createSchema.parse(request.body);
    const status = cloudStatusPayload();
    if (!status.available) {
      return reply.code(501).send({
        code: "provisioning_unavailable",
        error: status.error,
        available: false,
      });
    }
    return reply.code(501).send({
      code: "provisioning_unavailable",
      error: "A hosting node is marked ready, but instance provisioning is not wired to this process yet. See docs/CLOUD_SERVERS.md.",
      available: false,
    });
  });

  app.get("/v1/cloud/servers/:id", async (request, reply) => {
    const user = await authenticate(request);
    const server = await loadServer(db, (request.params as { id: string }).id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    return toServer(server);
  });

  for (const action of ["start", "stop", "restart"] as const) {
    app.post(`/v1/cloud/servers/:id/${action}`, async (request, reply) => {
      await authenticate(request);
      return reply.code(501).send({
        code: "provisioning_unavailable",
        error: cloudStatusPayload().error,
      });
    });
  }

  app.delete("/v1/cloud/servers/:id", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const server = await loadServer(db, id, user.id);
    if (!server) {
      return reply.code(404).send({ code: "not_found", error: "Server not found." });
    }
    await db.query(`UPDATE cloud_servers SET deleted_at = NOW(), status = 'deleted', updated_at = NOW() WHERE id = $1`, [id]);
    return { ok: true };
  });

  app.get("/v1/cloud/servers/:id/console", async (request, reply) => {
    await authenticate(request);
    return reply.code(501).send({
      code: "provisioning_unavailable",
      error: "Console requires a running cloud node. See docs/CLOUD_SERVERS.md.",
      lines: [],
    });
  });

  app.post("/v1/cloud/servers/:id/console", async (request, reply) => {
    await authenticate(request);
    z.object({ command: z.string().min(1).max(500) }).parse(request.body);
    return reply.code(501).send({
      code: "provisioning_unavailable",
      error: "Commands require a running cloud node. See docs/CLOUD_SERVERS.md.",
    });
  });

  app.get("/v1/cloud/servers/:id/files", async (request, reply) => {
    await authenticate(request);
    return reply.code(501).send({
      code: "provisioning_unavailable",
      error: "File management requires a running cloud node.",
      entries: [],
    });
  });

  app.get("/v1/cloud/servers/:id/players", async (request, reply) => {
    await authenticate(request);
    return reply.code(501).send({
      code: "provisioning_unavailable",
      error: "Player management requires a running Minecraft server process.",
      players: [],
    });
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
    return reply.code(501).send({
      code: "provisioning_unavailable",
      error: "Collaborators are stored after a server is provisioned on a hosting node.",
    });
  });

  app.get("/v1/cloud/public", async (request) => {
    await authenticate(request);
    const rows = await db.query(
      `SELECT id, name, description, software, mc_version, max_players, hostname, status, region
       FROM cloud_servers WHERE visibility = 'public' AND deleted_at IS NULL AND status = 'online'
       ORDER BY updated_at DESC LIMIT 50`,
    );
    return { servers: rows.rows.map(toServer), ...cloudStatusPayload() };
  });

  void events;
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
