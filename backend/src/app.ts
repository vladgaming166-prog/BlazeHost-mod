import Fastify, { type FastifyInstance, type FastifyRequest } from "fastify";
import cors from "@fastify/cors";
import websocket from "@fastify/websocket";
import { z } from "zod";
import { type Db } from "./db.js";
import {
  generateAccessCode,
  hashPassword,
  normalizeUsername,
  randomToken,
  sha256,
  validateUsername,
  verifyPassword,
} from "./crypto.js";
import { EventHub } from "./events.js";
import { LANDING_HTML } from "./landing.js";
import { RelayAdmin } from "./relay.js";
import { WsRelay } from "./wsRelay.js";
import { registerSocial } from "./social.js";
import { registerCloud } from "./cloud.js";
import { clearHits, hitLimit } from "./rate.js";

export interface AppOptions {
  db: Db;
  relay: RelayAdmin;
  relayPublicHost: string;
  wsRelay?: WsRelay;
  inviteTtlMs?: number;
  usernameChangeCooldownMs?: number;
  loginMaxAttempts?: number;
  loginWindowMs?: number;
  enableWebsocket?: boolean;
}

interface AuthedUser {
  id: string;
  username: string;
  account_kind: string;
  minecraft_uuid: string | null;
  minecraft_name: string | null;
  premium_verified: boolean;
  created_at: Date | string;
  username_changed_at: Date | string | null;
}

const registerSchema = z.object({
  username: z.string(),
  password: z.string().min(8).max(200),
  accountKind: z.enum(["offline", "premium_linked"]).default("offline"),
  minecraftUuid: z.string().max(64).optional(),
  minecraftName: z.string().max(32).optional(),
});

const loginSchema = z.object({
  username: z.string(),
  password: z.string(),
});

const hostSchema = z.object({
  visibility: z.enum(["private", "public"]).default("private"),
  worldName: z.string().min(1).max(64).default("World"),
  mcVersion: z.string().min(1).max(32),
  protocolVersion: z.number().int().default(0),
  maxPlayers: z.number().int().min(2).max(32).default(8),
  friendsOnly: z.boolean().default(false),
  allowOffline: z.boolean().default(true),
  allowPremium: z.boolean().default(true),
  chatEnabled: z.boolean().default(true),
  pvpEnabled: z.boolean().default(true),
  playerDamageEnabled: z.boolean().default(true),
  relayPreference: z.string().default("relay_fallback"),
});

function isPrivateAddress(host: string): boolean {
  const value = host.trim().toLowerCase();
  return (
    value === "localhost" ||
    value.startsWith("127.") ||
    value.startsWith("10.") ||
    value.startsWith("192.168.") ||
    /^172\.(1[6-9]|2\d|3[0-1])\./.test(value) ||
    value.endsWith(".local")
  );
}

export async function buildApp(options: AppOptions): Promise<FastifyInstance> {
  const inviteTtlMs = options.inviteTtlMs ?? 5 * 60 * 1000;
  const usernameCooldown = options.usernameChangeCooldownMs ?? 7 * 24 * 60 * 60 * 1000;
  const loginMaxAttempts = options.loginMaxAttempts ?? 8;
  const loginWindowMs = options.loginWindowMs ?? 15 * 60 * 1000;
  const events = new EventHub();
  const wsRelay = options.wsRelay ?? new WsRelay();
  const dummyPassword = await hashPassword(randomToken());
  const app = Fastify({ logger: false, trustProxy: true });
  await app.register(cors, {
    origin: true,
    allowedHeaders: ["Authorization", "Content-Type", "Accept"],
    methods: ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
    maxAge: 86400,
  });
  let websockets = options.enableWebsocket !== false;
  if (websockets) {
    try {
      await app.register(websocket, {
        options: {
          // Java HttpClient websockets do not speak permessage-deflate; compressed
          // frames drop the Minecraft handshake and the guest times out.
          perMessageDeflate: false,
          maxPayload: 8 * 1024 * 1024,
        },
      });
      app.addHook("onRequest", (request, _reply, done) => {
        const url = request.raw.url ?? "";
        if (url.startsWith("/v1/relay") || url.startsWith("/v1/ws")) {
          // Prevent @fastify/websocket from destroying the upgraded socket
          // when the HTTP request lifecycle ends.
          (request as { ws?: boolean }).ws = false;
        }
        done();
      });
    } catch {
      websockets = false;
    }
  }

  function httpError(statusCode: number, message: string): Error {
    const error = new Error(message) as Error & { statusCode: number };
    error.statusCode = statusCode;
    return error;
  }

  function bearerFromHeader(request: FastifyRequest): string | undefined {
    const header = request.headers.authorization;
    if (header?.startsWith("Bearer ")) {
      return header.slice("Bearer ".length).trim() || undefined;
    }
    return undefined;
  }

  async function authenticate(request: FastifyRequest, raw = bearerFromHeader(request)): Promise<AuthedUser> {
    if (!raw) {
      throw httpError(401, "Sign in to BlazeHost first.");
    }
    const tokenHash = sha256(raw);
    const result = await options.db.query<AuthedUser & { expires_at: Date | string; revoked_at: Date | string | null }>(
      `SELECT u.id, u.username, u.account_kind, u.minecraft_uuid, u.minecraft_name, u.premium_verified,
              u.created_at, u.username_changed_at, s.expires_at, s.revoked_at
       FROM auth_sessions s JOIN users u ON u.id = s.user_id
       WHERE s.token_hash = $1`,
      [tokenHash],
    );
    const row = result.rows[0];
    if (!row || row.revoked_at || new Date(row.expires_at).getTime() < Date.now()) {
      throw httpError(401, "Session expired. Sign in again.");
    }
    return row;
  }

  async function friendCount(userId: string): Promise<number> {
    const result = await options.db.query<{ count: string }>(
      `SELECT COUNT(*)::text AS count FROM friendships
       WHERE status = 'accepted' AND (requester_id = $1 OR addressee_id = $1)`,
      [userId],
    );
    return Number(result.rows[0]?.count ?? 0);
  }

  function publicUser(user: AuthedUser, extra: { friendCount?: number } = {}) {
    return {
      id: user.id,
      username: user.username,
      accountKind: user.account_kind,
      minecraftUuid: user.minecraft_uuid,
      minecraftName: user.minecraft_name,
      premiumVerified: user.premium_verified,
      createdAt: user.created_at,
      usernameChangedAt: user.username_changed_at,
      friendCount: extra.friendCount ?? 0,
    };
  }

  app.get("/", async (_request, reply) => {
    reply.type("text/html; charset=utf-8").send(LANDING_HTML);
  });

  app.get("/health", async () => ({ ok: true, service: "blazehost-backend" }));

  app.get("/v1/public/origin", async () => {
    if (!process.env.CURSOR_APP_ID) {
      return { origin: "" };
    }
    const discovery =
      process.env.BLAZEHOST_DISCOVERY_URL?.trim() ||
      "https://raw.githubusercontent.com/vladgaming166-prog/BlazeHost-mod/cursor/blazehost-complete-mod-b244/dist/servers.json";
    try {
      const response = await fetch(`${discovery}?t=${Date.now()}`, {
        headers: { Accept: "application/json", "Cache-Control": "no-cache" },
        signal: AbortSignal.timeout(8000),
      });
      if (!response.ok) {
        return { origin: "" };
      }
      const json = (await response.json()) as { apiBaseUrl?: string };
      const origin = typeof json.apiBaseUrl === "string" ? json.apiBaseUrl.replace(/\/$/, "") : "";
      if (!origin || origin.includes("127.0.0.1") || origin.includes("localhost")) {
        return { origin: "" };
      }
      return { origin };
    } catch {
      return { origin: "" };
    }
  });

  app.post("/v1/auth/register", async (request, reply) => {
    if (await hitLimit(options.db, `register:${request.ip}`, 8, 10 * 60 * 1000)) {
      return reply.code(429).send({ code: "rate_limited", error: "Too many accounts from this address. Try again later." });
    }
    const body = registerSchema.parse(request.body);
    const usernameError = validateUsername(body.username);
    if (usernameError) {
      return reply.code(400).send({ code: "invalid_username", error: usernameError });
    }
    const normalized = normalizeUsername(body.username);
    const existing = await options.db.query("SELECT id FROM users WHERE username_normalized = $1", [normalized]);
    if (existing.rows.length) {
      return reply.code(409).send({ code: "username_taken", error: "That BlazeHost username is already taken." });
    }
    const secret = await hashPassword(body.password);
    const created = await options.db.query<AuthedUser>(
      `INSERT INTO users (username, username_normalized, password_hash, password_salt, account_kind, minecraft_uuid, minecraft_name, premium_verified)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8)
       RETURNING id, username, account_kind, minecraft_uuid, minecraft_name, premium_verified, created_at, username_changed_at`,
      [
        body.username.trim(),
        normalized,
        secret.hash,
        secret.salt,
        "offline",
        null,
        null,
        false,
      ],
    );
    const user = created.rows[0];
    const token = randomToken();
    await options.db.query(
      `INSERT INTO auth_sessions (user_id, token_hash, expires_at) VALUES ($1,$2, NOW() + INTERVAL '30 days')`,
      [user.id, sha256(token)],
    );
    await options.db.query(
      `INSERT INTO presence (user_id, status, last_seen_at) VALUES ($1,'online', NOW())
       ON CONFLICT (user_id) DO UPDATE SET status = 'online', last_seen_at = NOW()`,
      [user.id],
    );
    return { token, user: publicUser(user, { friendCount: 0 }) };
  });

  app.post("/v1/auth/login", async (request, reply) => {
    const body = loginSchema.parse(request.body);
    const usernameKey = normalizeUsername(body.username);
    if (
      await hitLimit(options.db, `login-ip:${request.ip}`, loginMaxAttempts, loginWindowMs, false) ||
      await hitLimit(options.db, `login-user:${usernameKey}`, loginMaxAttempts, loginWindowMs, false)
    ) {
      return reply.code(429).send({ code: "rate_limited", error: "Too many sign-in attempts. Try again later." });
    }
    const result = await options.db.query<AuthedUser & { password_hash: string; password_salt: string }>(
      `SELECT id, username, account_kind, minecraft_uuid, minecraft_name, premium_verified, created_at, username_changed_at, password_hash, password_salt
       FROM users WHERE username_normalized = $1`,
      [usernameKey],
    );
    const user = result.rows[0];
    const passwordOk = user
      ? await verifyPassword(body.password, user.password_hash, user.password_salt)
      : await verifyPassword(body.password, dummyPassword.hash, dummyPassword.salt);
    if (!user || !passwordOk) {
      await hitLimit(options.db, `login-ip:${request.ip}`, loginMaxAttempts, loginWindowMs, true);
      await hitLimit(options.db, `login-user:${usernameKey}`, loginMaxAttempts, loginWindowMs, true);
      return reply.code(401).send({ code: "invalid_credentials", error: "Incorrect username or password." });
    }
    await clearHits(options.db, `login-user:${usernameKey}`);
    const token = randomToken();
    await options.db.query(
      `INSERT INTO auth_sessions (user_id, token_hash, expires_at) VALUES ($1,$2, NOW() + INTERVAL '30 days')`,
      [user.id, sha256(token)],
    );
    await options.db.query(
      `INSERT INTO presence (user_id, status) VALUES ($1,'online')
       ON CONFLICT (user_id) DO UPDATE SET status = 'online', last_seen_at = NOW()`,
      [user.id],
    );
    return { token, user: publicUser(user, { friendCount: await friendCount(user.id) }) };
  });

  app.post("/v1/auth/logout", async (request) => {
    const header = request.headers.authorization;
    if (header?.startsWith("Bearer ")) {
      await options.db.query(`UPDATE auth_sessions SET revoked_at = NOW() WHERE token_hash = $1`, [
        sha256(header.slice("Bearer ".length)),
      ]);
    }
    return { ok: true };
  });

  app.get("/v1/me", async (request) => {
    const user = await authenticate(request);
    return publicUser(user, { friendCount: await friendCount(user.id) });
  });

  app.post("/v1/me/username", async (request, reply) => {
    const user = await authenticate(request);
    const body = z.object({ username: z.string() }).parse(request.body);
    const usernameError = validateUsername(body.username);
    if (usernameError) {
      return reply.code(400).send({ code: "invalid_username", error: usernameError });
    }
    if (user.username_changed_at && Date.now() - new Date(user.username_changed_at).getTime() < usernameCooldown) {
      return reply.code(429).send({ code: "username_cooldown", error: "You can change your username once every 7 days." });
    }
    const normalized = normalizeUsername(body.username);
    const taken = await options.db.query("SELECT id FROM users WHERE username_normalized = $1 AND id <> $2", [
      normalized,
      user.id,
    ]);
    if (taken.rows.length) {
      return reply.code(409).send({ code: "username_taken", error: "That BlazeHost username is already taken." });
    }
    const updated = await options.db.query<AuthedUser>(
      `UPDATE users SET username = $1, username_normalized = $2, username_changed_at = NOW(), updated_at = NOW()
       WHERE id = $3
       RETURNING id, username, account_kind, minecraft_uuid, minecraft_name, premium_verified, created_at, username_changed_at`,
      [body.username.trim(), normalized, user.id],
    );
    return publicUser(updated.rows[0], { friendCount: await friendCount(user.id) });
  });

  app.post("/v1/sessions/host", async (request, reply) => {
    const user = await authenticate(request);
    const body = hostSchema.parse(request.body);
    await options.db.query(
      `UPDATE host_sessions SET status = 'stopped', stopped_at = NOW()
       WHERE host_user_id = $1 AND status IN ('starting','live')`,
      [user.id],
    );
    const accessCode = generateAccessCode();
    const hostToken = randomToken(24);
    const inserted = await options.db.query<{ id: string }>(
      `INSERT INTO host_sessions (
          host_user_id, visibility, access_code_hash, world_name, mc_version, protocol_version,
          max_players, friends_only, allow_offline, allow_premium, chat_enabled, pvp_enabled,
          player_damage_enabled, relay_preference, host_relay_token_hash, status)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,'starting')
       RETURNING id`,
      [
        user.id,
        body.visibility,
        sha256(accessCode),
        body.worldName,
        body.mcVersion,
        body.protocolVersion,
        body.maxPlayers,
        body.friendsOnly,
        body.allowOffline,
        body.allowPremium,
        body.chatEnabled,
        body.pvpEnabled,
        body.playerDamageEnabled,
        body.relayPreference,
        sha256(hostToken),
      ],
    );
    const sessionId = inserted.rows[0].id;
    let allocation: { controlHost: string; controlPort: number };
    let mode = "tcp";
    try {
      allocation = await options.relay.allocate(sessionId, hostToken, body.maxPlayers);
    } catch {
      mode = "websocket";
      wsRelay.prepare(sessionId, hostToken);
      allocation = { controlHost: "ws", controlPort: 0 };
    }
    await options.db.query(
      `UPDATE host_sessions SET relay_control_host = $1, relay_control_port = $2, relay_public_host = $3, relay_public_port = $4, status = 'live', last_heartbeat_at = NOW() WHERE id = $5`,
      [
        allocation.controlHost,
        allocation.controlPort,
        mode === "websocket" ? "ws" : options.relayPublicHost,
        mode === "websocket" ? 1 : 0,
        sessionId,
      ],
    );
    events.send(user.id, "hosting_started", { sessionId, visibility: body.visibility });
    return {
      id: sessionId,
      accessCode,
      visibility: body.visibility,
      worldName: body.worldName,
      mcVersion: body.mcVersion,
      protocolVersion: body.protocolVersion,
      maxPlayers: body.maxPlayers,
      playerCount: 1,
      friendsOnly: body.friendsOnly,
      allowOffline: body.allowOffline,
      allowPremium: body.allowPremium,
      chatEnabled: body.chatEnabled,
      pvpEnabled: body.pvpEnabled,
      playerDamageEnabled: body.playerDamageEnabled,
      status: "live",
      hostRelayToken: hostToken,
      relay: {
        mode,
        controlHost: allocation.controlHost,
        controlPort: allocation.controlPort,
        publicHost: mode === "websocket" ? "ws" : options.relayPublicHost,
        publicPort: mode === "websocket" ? 1 : 0,
      },
    };
  });

  app.post("/v1/sessions/:id/regenerate-code", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const session = await loadOwnedLiveSession(id, user.id);
    if (!session) {
      return reply.code(404).send({ code: "not_found", error: "Hosting session not found." });
    }
    const accessCode = generateAccessCode();
    await options.db.query(`UPDATE host_sessions SET access_code_hash = $1 WHERE id = $2`, [sha256(accessCode), id]);
    return { ...session, accessCode };
  });

  app.patch("/v1/sessions/:id", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const session = await loadOwnedLiveSession(id, user.id);
    if (!session) {
      return reply.code(404).send({ code: "not_found", error: "Hosting session not found." });
    }
    const body = z
      .object({
        visibility: z.enum(["private", "public"]).optional(),
        maxPlayers: z.number().int().min(2).max(32).optional(),
        friendsOnly: z.boolean().optional(),
        chatEnabled: z.boolean().optional(),
        pvpEnabled: z.boolean().optional(),
        playerDamageEnabled: z.boolean().optional(),
      })
      .parse(request.body ?? {});
    await options.db.query(
      `UPDATE host_sessions SET
         visibility = COALESCE($1, visibility),
         max_players = COALESCE($2, max_players),
         friends_only = COALESCE($3, friends_only),
         chat_enabled = COALESCE($4, chat_enabled),
         pvp_enabled = COALESCE($5, pvp_enabled),
         player_damage_enabled = COALESCE($6, player_damage_enabled)
       WHERE id = $7`,
      [
        body.visibility ?? null,
        body.maxPlayers ?? null,
        body.friendsOnly ?? null,
        body.chatEnabled ?? null,
        body.pvpEnabled ?? null,
        body.playerDamageEnabled ?? null,
        id,
      ],
    );
    return loadOwnedLiveSession(id, user.id);
  });

  app.delete("/v1/sessions/:id", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const session = await loadOwnedLiveSession(id, user.id);
    if (!session) {
      return reply.code(404).send({ code: "not_found", error: "Hosting session not found." });
    }
    await options.db.query(`UPDATE host_sessions SET status = 'stopped', stopped_at = NOW() WHERE id = $1`, [id]);
    await options.db.query(
      `UPDATE invites SET status = 'expired' WHERE session_id = $1 AND status = 'pending'`,
      [id],
    );
    wsRelay.release(id);
    await options.relay.release(id);
    events.send(user.id, "hosting_stopped", { sessionId: id });
    return { ok: true };
  });

  app.post("/v1/sessions/:id/heartbeat", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const session = await loadOwnedLiveSession(id, user.id);
    if (!session) {
      return reply.code(404).send({ code: "not_found", error: "Hosting session not found." });
    }
    const body = z.object({ playerCount: z.number().int().min(0).max(64), players: z.array(z.string()).optional() }).parse(request.body);
    let lookup: { live: boolean; publicHost?: string; publicPort?: number } | null = null;
    try {
      lookup = await options.relay.lookup(id);
    } catch {
      lookup = null;
    }
    await options.db.query(
      `UPDATE host_sessions SET player_count = $1, last_heartbeat_at = NOW(),
              relay_public_host = COALESCE($2, relay_public_host),
              relay_public_port = COALESCE($3, relay_public_port),
              status = 'live'
       WHERE id = $4`,
      [body.playerCount, lookup?.publicHost ?? null, lookup?.publicPort ?? null, id],
    );
    return loadOwnedLiveSession(id, user.id);
  });

  app.get("/v1/sessions/public", async (request) => {
    const user = await authenticate(request);
    const query = request.query as { q?: string; version?: string; friends?: string; sort?: string };
    await expireStaleSessions();
    const rows = await options.db.query<Record<string, unknown>>(
      `SELECT s.id, s.host_user_id, u.username AS host_username, s.world_name, s.mc_version, s.protocol_version,
              s.player_count, s.max_players, s.friends_only, s.visibility, s.allow_offline, s.allow_premium
       FROM host_sessions s
       JOIN users u ON u.id = s.host_user_id
       WHERE s.status = 'live' AND s.visibility = 'public'
         AND ($1::text IS NULL OR s.mc_version = $1)
         AND ($2::text IS NULL OR u.username ILIKE '%' || $2 || '%' OR s.world_name ILIKE '%' || $2 || '%')
       ORDER BY s.player_count DESC, s.created_at DESC
       LIMIT 200`,
      [query.version || null, query.q || null],
    );
    let sessions = rows.rows.map(toPublicSession);
    if (query.friends === "1") {
      const friends = await acceptedFriendIds(user.id);
      sessions = sessions.filter((session) => friends.has(String(session.hostUserId)));
    }
    return { sessions };
  });

  app.get("/v1/sessions/:id/grants", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const session = await loadOwnedLiveSession(id, user.id);
    if (!session) {
      return reply.code(404).send({ code: "not_found", error: "Hosting session not found." });
    }
    await options.db.query(`DELETE FROM join_grants WHERE expires_at < NOW()`);
    const grants = await options.db.query<{ username: string; expires_at: Date | string }>(
      `SELECT username, expires_at FROM join_grants WHERE session_id = $1 AND expires_at > NOW()`,
      [id],
    );
    return { grants: grants.rows.map((row) => ({ username: row.username, expiresAt: row.expires_at })) };
  });

  app.get("/v1/sessions/:id/ping", async (request) => {
    await authenticate(request);
    const { id } = request.params as { id: string };
    const started = Date.now();
    let lookup: { live: boolean; publicHost?: string; publicPort?: number } | null = null;
    try {
      lookup = await options.relay.lookup(id);
    } catch {
      lookup = null;
    }
    if (wsRelay.isLive(id)) {
      return { pingMs: Math.max(1, Date.now() - started) };
    }
    if (!lookup?.live) {
      return { pingMs: -1 };
    }
    return { pingMs: Math.max(1, Date.now() - started) };
  });

  app.post("/v1/sessions/join", async (request, reply) => {
    const user = await authenticate(request);
    if (await hitLimit(options.db, `join:${user.id}`, 20, 60 * 1000) || await hitLimit(options.db, `join-ip:${request.ip}`, 40, 60 * 1000)) {
      return reply.code(429).send({ code: "rate_limited", error: "Too many join attempts. Try again in a minute." });
    }
    const body = z.object({ code: z.string().optional(), sessionId: z.string().optional() }).parse(request.body);
    await expireStaleSessions();
    let sessionRow;
    if (body.code) {
      const code = body.code.trim().toUpperCase();
      if (!/^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}$/.test(code)) {
        return reply.code(400).send({ code: "invalid_code", error: "Enter a valid 6-character access code." });
      }
      sessionRow = await options.db.query<SessionRow>(
        `SELECT s.*, u.username AS host_username FROM host_sessions s JOIN users u ON u.id = s.host_user_id
         WHERE s.access_code_hash = $1 AND s.status IN ('starting','live')`,
        [sha256(code)],
      );
      if (!sessionRow.rows.length) {
        return reply.code(404).send({ code: "invalid_code", error: "That access code is invalid or expired." });
      }
    } else if (body.sessionId) {
      sessionRow = await options.db.query<SessionRow>(
        `SELECT s.*, u.username AS host_username FROM host_sessions s JOIN users u ON u.id = s.host_user_id
         WHERE s.id = $1 AND s.status IN ('starting','live')`,
        [body.sessionId],
      );
      if (!sessionRow.rows.length) {
        return reply.code(404).send({ code: "not_found", error: "That world is no longer hosted." });
      }
      const candidate = sessionRow.rows[0];
      if (candidate.visibility !== "public" && candidate.host_user_id !== user.id) {
        const friends = await acceptedFriendIds(user.id);
        if (!friends.has(candidate.host_user_id)) {
          return reply.code(403).send({
            code: "private_world",
            error: "This world is private. Ask the host for an access code.",
          });
        }
      }
    } else {
      return reply.code(400).send({ code: "bad_request", error: "Provide a code or session id." });
    }
    const session = sessionRow.rows[0];
    if (session.visibility === "public" && truthy(session.friends_only)) {
      const friends = await acceptedFriendIds(user.id);
      if (!friends.has(session.host_user_id) && session.host_user_id !== user.id) {
        return reply.code(403).send({ code: "friends_only", error: "This world is friends only." });
      }
    }
    if (user.account_kind === "offline" && !session.allow_offline) {
      return reply.code(403).send({ code: "offline_denied", error: "This host is not allowing BlazeHost offline accounts." });
    }
    if (user.account_kind === "premium_linked" && !session.allow_premium) {
      return reply.code(403).send({ code: "premium_denied", error: "This host is not allowing premium Minecraft accounts." });
    }
    const blocked = await options.db.query(
      `SELECT 1 FROM blocks WHERE (blocker_id = $1 AND blocked_id = $2) OR (blocker_id = $2 AND blocked_id = $1)`,
      [user.id, session.host_user_id],
    );
    if (blocked.rows.length) {
      return reply.code(403).send({ code: "blocked", error: "You cannot join this world." });
    }
    return grantJoin(user, session);
  });

  app.get("/v1/friends", async (request) => {
    const user = await authenticate(request);
    const rows = await options.db.query<FriendRow>(
      `SELECT f.id, f.status, f.requester_id, f.addressee_id,
              CASE WHEN f.requester_id = $1 THEN a.username ELSE r.username END AS username,
              CASE WHEN f.requester_id = $1 THEN a.id ELSE r.id END AS other_id,
              CASE WHEN f.requester_id = $1 THEN a.account_kind ELSE r.account_kind END AS account_kind,
              (f.addressee_id = $1 AND f.status = 'pending') AS incoming,
              CASE WHEN COALESCE(s.online_visible, TRUE) THEN COALESCE(p.status, 'offline') ELSE 'offline' END AS presence_status,
              CASE WHEN COALESCE(s.online_visible, TRUE) THEN p.location ELSE NULL END AS location,
              CASE WHEN COALESCE(s.online_visible, TRUE) THEN p.mc_version ELSE NULL END AS mc_version,
              CASE WHEN COALESCE(s.online_visible, TRUE) THEN p.activity ELSE NULL END AS activity,
              CASE WHEN COALESCE(s.online_visible, TRUE) THEN COALESCE(p.hosting, FALSE) ELSE FALSE END AS hosting,
              CASE WHEN COALESCE(s.online_visible, TRUE) THEN p.host_session_id ELSE NULL END AS host_session_id
       FROM friendships f
       JOIN users r ON r.id = f.requester_id
       JOIN users a ON a.id = f.addressee_id
       LEFT JOIN presence p ON p.user_id = CASE WHEN f.requester_id = $1 THEN a.id ELSE r.id END
       LEFT JOIN user_settings s ON s.user_id = CASE WHEN f.requester_id = $1 THEN a.id ELSE r.id END
       WHERE f.requester_id = $1 OR f.addressee_id = $1
       ORDER BY f.created_at DESC`,
      [user.id],
    );
    return {
      friends: rows.rows.map((row) => ({
        id: row.id,
        username: row.username,
        status: row.status,
        incoming: row.incoming,
        online: row.presence_status === "online",
        location: row.location,
        mcVersion: row.mc_version,
        activity: row.activity,
        hosting: truthy(row.hosting),
        hostSessionId: row.host_session_id,
        accountKind: row.account_kind,
      })),
    };
  });

  app.post("/v1/friends/request", async (request, reply) => {
    const user = await authenticate(request);
    const body = z.object({ username: z.string() }).parse(request.body);
    const wanted = normalizeUsername(body.username);
    const target = await options.db.query<AuthedUser>(
      `SELECT id, username, account_kind, minecraft_uuid, minecraft_name, premium_verified, created_at, username_changed_at
       FROM users WHERE username_normalized = $1 OR lower(coalesce(minecraft_name, '')) = $1`,
      [wanted],
    );
    if (!target.rows.length) {
      return reply.code(404).send({ code: "not_found", error: "No BlazeHost user has that username. Add them by their BlazeHost name, not their Minecraft name." });
    }
    const other = target.rows[0];
    if (other.id === user.id) {
      return reply.code(400).send({ code: "invalid", error: "You cannot add yourself." });
    }
    const targetSettings = await options.db.query<{ allow_friend_requests: boolean }>(
      `SELECT allow_friend_requests FROM user_settings WHERE user_id = $1`,
      [other.id],
    );
    if (targetSettings.rows[0] && targetSettings.rows[0].allow_friend_requests === false) {
      return reply.code(403).send({ code: "privacy", error: "That player is not accepting friend requests." });
    }
    const blocked = await options.db.query(`SELECT 1 FROM blocks WHERE blocker_id = $1 AND blocked_id = $2`, [
      other.id,
      user.id,
    ]);
    if (blocked.rows.length) {
      return reply.code(403).send({ code: "blocked", error: "You cannot send that player a request." });
    }
    const existing = await options.db.query<{ id: string; status: string; requester_id: string; addressee_id: string }>(
      `SELECT id, status, requester_id, addressee_id FROM friendships
       WHERE (requester_id = $1 AND addressee_id = $2) OR (requester_id = $2 AND addressee_id = $1)`,
      [user.id, other.id],
    );
    if (existing.rows.length) {
      const row = existing.rows[0];
      if (row.status === "accepted") {
        return { id: row.id, username: other.username, status: "accepted", incoming: false, online: false };
      }
      if (row.requester_id === other.id && row.status === "pending") {
        await options.db.query(`UPDATE friendships SET status = 'accepted', responded_at = NOW() WHERE id = $1`, [row.id]);
        events.send(other.id, "friend_accepted", { username: user.username });
        events.send(user.id, "friend_accepted", { id: row.id });
        return { id: row.id, username: other.username, status: "accepted", incoming: false, online: false };
      }
      return { id: row.id, username: other.username, status: row.status, incoming: false, online: false };
    }
    const inserted = await options.db.query<{ id: string }>(
      `INSERT INTO friendships (requester_id, addressee_id, status)
       VALUES ($1,$2,'pending')
       ON CONFLICT (requester_id, addressee_id) DO UPDATE SET status = 'pending'
       RETURNING id`,
      [user.id, other.id],
    );
    events.send(other.id, "friend_request", { from: user.username, id: inserted.rows[0].id });
    return { id: inserted.rows[0].id, username: other.username, status: "pending", incoming: false, online: false };
  });

  app.post("/v1/friends/:id/accept", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    const updated = await options.db.query<{ requester_id: string }>(
      `UPDATE friendships SET status = 'accepted', responded_at = NOW()
       WHERE id = $1 AND addressee_id = $2 AND status = 'pending'
       RETURNING requester_id`,
      [id, user.id],
    );
    if (!updated.rows.length) {
      return reply.code(404).send({ code: "not_found", error: "Friend request not found." });
    }
    events.send(updated.rows[0].requester_id, "friend_accepted", { username: user.username });
    events.send(user.id, "friend_accepted", { id });
    return { id, status: "accepted" };
  });

  app.post("/v1/friends/:id/decline", async (request) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    await options.db.query(
      `UPDATE friendships SET status = 'declined', responded_at = NOW()
       WHERE id = $1 AND addressee_id = $2 AND status = 'pending'`,
      [id, user.id],
    );
    return { ok: true };
  });

  app.delete("/v1/friends/:id", async (request) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    await options.db.query(
      `DELETE FROM friendships WHERE id = $1 AND (requester_id = $2 OR addressee_id = $2)`,
      [id, user.id],
    );
    return { ok: true };
  });

  app.post("/v1/blocks", async (request) => {
    const user = await authenticate(request);
    const body = z.object({ username: z.string() }).parse(request.body);
    const target = await options.db.query<{ id: string }>(`SELECT id FROM users WHERE username_normalized = $1`, [
      normalizeUsername(body.username),
    ]);
    if (target.rows.length && target.rows[0].id !== user.id) {
      await options.db.query(
        `INSERT INTO blocks (blocker_id, blocked_id) VALUES ($1,$2) ON CONFLICT DO NOTHING`,
        [user.id, target.rows[0].id],
      );
      await options.db.query(
        `DELETE FROM friendships WHERE (requester_id = $1 AND addressee_id = $2) OR (requester_id = $2 AND addressee_id = $1)`,
        [user.id, target.rows[0].id],
      );
    }
    return { ok: true };
  });

  app.get("/v1/invites", async (request) => {
    const user = await authenticate(request);
    await expireInvites();
    const rows = await options.db.query<InviteRow>(
      `SELECT i.*, f.username AS from_username, t.username AS to_username
       FROM invites i
       JOIN users f ON f.id = i.from_user_id
       JOIN users t ON t.id = i.to_user_id
       WHERE i.to_user_id = $1 OR i.from_user_id = $1
       ORDER BY i.created_at DESC
       LIMIT 50`,
      [user.id],
    );
    return {
      invites: rows.rows.map((row) => ({
        id: row.id,
        fromUsername: row.from_username,
        toUsername: row.to_username,
        serverAddress: row.invite_kind === "session" ? undefined : row.server_address,
        serverPort: row.server_port,
        serverName: row.server_name,
        sessionId: row.session_id,
        inviteKind: row.invite_kind ?? "address",
        status: row.status,
        expiresAt: row.expires_at,
        createdAt: row.created_at,
      })),
    };
  });

  app.post("/v1/invites", async (request, reply) => {
    const user = await authenticate(request);
    const body = z
      .object({
        username: z.string(),
        serverAddress: z.string().min(1).max(255).optional(),
        serverPort: z.number().int().min(1).max(65535).optional(),
        serverName: z.string().max(64).optional(),
        sessionId: z.string().uuid().optional(),
        ttlSeconds: z.number().int().min(30).max(3600).optional(),
      })
      .parse(request.body);
    const target = await options.db.query<{ id: string; username: string }>(
      `SELECT id, username FROM users WHERE username_normalized = $1`,
      [normalizeUsername(body.username)],
    );
    if (!target.rows.length) {
      return reply.code(404).send({ code: "not_found", error: "No BlazeHost user has that username." });
    }
    const friends = await acceptedFriendIds(user.id);
    if (!friends.has(target.rows[0].id)) {
      return reply.code(403).send({ code: "not_friends", error: "You can only invite accepted friends." });
    }
    const privacy = await options.db.query<{ allow_invites: boolean }>(
      `SELECT allow_invites FROM user_settings WHERE user_id = $1`,
      [target.rows[0].id],
    );
    if (privacy.rows[0] && privacy.rows[0].allow_invites === false) {
      return reply.code(403).send({ code: "privacy", error: "That player is not accepting world invitations." });
    }
    let serverAddress = body.serverAddress ?? "";
    let serverPort = body.serverPort ?? 0;
    let sessionId = body.sessionId ?? null;
    let inviteKind = "address";
    let serverName = body.serverName ?? serverAddress;
    if (sessionId) {
      const hosted = await options.db.query<SessionRow>(
        `SELECT s.*, u.username AS host_username FROM host_sessions s JOIN users u ON u.id = s.host_user_id
         WHERE s.id = $1 AND s.host_user_id = $2 AND s.status IN ('starting','live')`,
        [sessionId, user.id],
      );
      if (!hosted.rows.length) {
        return reply.code(409).send({ code: "not_hosting", error: "You are not hosting that world anymore." });
      }
      inviteKind = "session";
      serverAddress = "blazehost-session";
      serverPort = 0;
      serverName = body.serverName ?? hosted.rows[0].world_name;
    } else {
      if (!serverAddress || !serverPort) {
        return reply.code(400).send({ code: "bad_request", error: "Provide a live BlazeHost session or a public server address." });
      }
      if (isPrivateAddress(serverAddress.split(":")[0])) {
        return reply.code(400).send({
          code: "private_address",
          error: "That server address is a private/LAN address, so your friend cannot use it over the internet. Host with BlazeHost and invite from inside the world instead.",
        });
      }
    }
    const ttlSec = body.ttlSeconds ?? Math.max(30, Math.round(inviteTtlMs / 1000));
    const duplicate = await options.db.query<{ id: string }>(
      `SELECT id FROM invites
       WHERE from_user_id = $1 AND to_user_id = $2 AND status = 'pending' AND expires_at > NOW()
         AND COALESCE(session_id::text, '') = COALESCE($3::text, '')
         AND server_address = $4 AND server_port = $5`,
      [user.id, target.rows[0].id, sessionId, serverAddress, serverPort],
    );
    if (duplicate.rows.length) {
      return reply.code(409).send({ code: "duplicate_invite", error: "That friend already has a pending invitation to this world." });
    }
    const inserted = await options.db.query<{ id: string; expires_at: Date | string; created_at: Date | string }>(
      `INSERT INTO invites (from_user_id, to_user_id, server_address, server_port, server_name, session_id, invite_kind, expires_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7, NOW() + ($8 * INTERVAL '1 second'))
       RETURNING id, expires_at, created_at`,
      [user.id, target.rows[0].id, serverAddress, serverPort, serverName, sessionId, inviteKind, ttlSec],
    );
    const invite = inserted.rows[0];
    events.send(target.rows[0].id, "invite", {
      id: invite.id,
      from: user.username,
      serverName,
      sessionId,
    });
    return {
      id: invite.id,
      fromUsername: user.username,
      toUsername: target.rows[0].username,
      serverAddress: inviteKind === "session" ? undefined : serverAddress,
      serverPort: inviteKind === "session" ? 0 : serverPort,
      serverName,
      sessionId,
      inviteKind,
      status: "pending",
      expiresAt: invite.expires_at,
      createdAt: invite.created_at,
    };
  });

  app.post("/v1/invites/:id/accept", async (request, reply) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    await expireInvites();
    const rows = await options.db.query<InviteRow>(
      `SELECT i.*, f.username AS from_username, t.username AS to_username
       FROM invites i JOIN users f ON f.id = i.from_user_id JOIN users t ON t.id = i.to_user_id
       WHERE i.id = $1 AND i.to_user_id = $2`,
      [id, user.id],
    );
    const invite = rows.rows[0];
    if (!invite || invite.status !== "pending") {
      return reply.code(404).send({ code: "expired", error: "That invitation is invalid or expired." });
    }
    await options.db.query(`UPDATE invites SET status = 'accepted' WHERE id = $1`, [id]);
    events.send(invite.from_user_id, "invite_accepted", { username: user.username, id });
    if (invite.session_id) {
      const sessionRow = await options.db.query<SessionRow>(
        `SELECT s.*, u.username AS host_username FROM host_sessions s JOIN users u ON u.id = s.host_user_id
         WHERE s.id = $1 AND s.status IN ('starting','live')`,
        [invite.session_id],
      );
      if (!sessionRow.rows.length) {
        return reply.code(410).send({
          code: "world_unavailable",
          error: "That world is no longer hosted.",
        });
      }
      return grantJoin(user, sessionRow.rows[0]);
    }
    if (!invite.server_address || isPrivateAddress(invite.server_address.split(":")[0])) {
      return reply.code(410).send({
        code: "world_unavailable",
        error: "That world is no longer available.",
      });
    }
    return {
      sessionId: null,
      hostUsername: invite.from_username,
      worldName: invite.server_name ?? invite.server_address,
      mcVersion: "",
      protocolVersion: 0,
      connectHost: invite.server_address,
      connectPort: invite.server_port,
      viaRelay: false,
      offlineUsername: user.username,
    };
  });

  app.post("/v1/invites/:id/decline", async (request) => {
    const user = await authenticate(request);
    const { id } = request.params as { id: string };
    await options.db.query(`UPDATE invites SET status = 'declined' WHERE id = $1 AND to_user_id = $2`, [id, user.id]);
    return { ok: true };
  });

  app.post("/v1/presence", async (request) => {
    const user = await authenticate(request);
    const body = z
      .object({
        status: z.enum(["online", "offline"]),
        location: z.string().max(128).optional(),
        mcVersion: z.string().max(32).optional(),
        activity: z.string().max(64).optional(),
        hosting: z.boolean().optional(),
        hostSessionId: z.string().uuid().nullable().optional(),
      })
      .parse(request.body);
    const settings = await options.db.query<{ online_visible: boolean }>(
      `SELECT online_visible FROM user_settings WHERE user_id = $1`,
      [user.id],
    );
    const visible = settings.rows[0]?.online_visible !== false;
    const status = visible ? body.status : "offline";
    const previous = await options.db.query<{ status: string }>(`SELECT status FROM presence WHERE user_id = $1`, [user.id]);
    await options.db.query(
      `INSERT INTO presence (user_id, status, location, last_seen_at, mc_version, activity, hosting, host_session_id)
       VALUES ($1,$2,$3,NOW(),$4,$5,$6,$7)
       ON CONFLICT (user_id) DO UPDATE SET
         status = $2, location = $3, last_seen_at = NOW(), mc_version = $4, activity = $5, hosting = $6, host_session_id = $7`,
      [
        user.id,
        status,
        visible ? body.location ?? null : null,
        body.mcVersion ?? null,
        body.activity ?? null,
        body.hosting ?? false,
        body.hostSessionId ?? null,
      ],
    );
    const friends = await acceptedFriendIds(user.id);
    const type = previous.rows[0]?.status !== body.status
      ? body.status === "online"
        ? "friend_online"
        : "friend_offline"
      : null;
    if (type) {
      for (const friendId of friends) {
        events.send(friendId, type, { username: user.username, location: body.location ?? null });
      }
    }
    return { ok: true };
  });

  await registerSocial(app, {
    db: options.db,
    events,
    authenticate,
    acceptedFriendIds,
    httpError,
  });
  await registerCloud(app, {
    db: options.db,
    events,
    authenticate,
    acceptedFriendIds,
    wsRelay,
    apiPort: Number(process.env.PORT ?? 8787),
  });

  if (!websockets) {
    app.get("/v1/relay", async (_request, reply) =>
      reply.code(501).send({ code: "no_websocket", error: "WebSocket relay is not available on this host." }),
    );
    app.get("/v1/ws", async (_request, reply) =>
      reply.code(501).send({ code: "no_websocket", error: "Live events are not available on this host." }),
    );
  }

  if (websockets) {
  function keepWebsocket(request: FastifyRequest): void {
    // @fastify/websocket marks upgrade requests as `ws` and destroys the
    // socket in onResponse when the handler promise settles. Leave the pipe
    // open until the client actually disconnects.
    (request as { ws?: boolean }).ws = false;
  }

  function waitUntilClosed(socket: { readyState: number; CLOSED: number; on: (event: string, fn: () => void) => void }): Promise<void> {
    return new Promise((resolve) => {
      if (socket.readyState === socket.CLOSED) {
        resolve();
        return;
      }
      socket.on("close", () => resolve());
    });
  }

  app.get("/v1/relay", { websocket: true }, async (socket, request) => {
    keepWebsocket(request);
    const query = request.query as { role?: string; session?: string; conn?: string };
    const session = query.session ?? "";
    const role = query.role ?? "";
    const token = bearerFromHeader(request) ?? "";
    if (!session || !token || !role) {
      socket.close();
      await waitUntilClosed(socket);
      return;
    }
    if (role === "host") {
      if (!wsRelay.attachHost(session, token, socket)) {
        socket.close();
      }
      await waitUntilClosed(socket);
      return;
    }
    if (role === "data") {
      if (!wsRelay.attachData(session, token, query.conn ?? "", socket)) {
        socket.close();
      }
      await waitUntilClosed(socket);
      return;
    }
    if (role === "guest") {
      try {
        const user = await authenticate(request, token);
        const grant = await options.db.query(
          `SELECT 1 FROM join_grants WHERE session_id = $1 AND user_id = $2 AND expires_at > NOW()`,
          [session, user.id],
        );
        if (!grant.rows.length || !wsRelay.attachGuest(session, socket)) {
          socket.close();
        }
      } catch {
        socket.close();
      }
      await waitUntilClosed(socket);
      return;
    }
    socket.close();
    await waitUntilClosed(socket);
  });

  app.get("/v1/ws", { websocket: true }, async (socket, request) => {
    keepWebsocket(request);
    try {
      const user = await authenticate(request, bearerFromHeader(request));
      const unsubscribe = events.subscribe(user.id, socket);
      socket.send(JSON.stringify({ type: "hello", payload: { username: user.username } }));
      socket.on("close", () => unsubscribe());
    } catch {
      socket.close();
    }
    await waitUntilClosed(socket);
  });
  }

  app.setErrorHandler((error, request, reply) => {
    if (error instanceof z.ZodError) {
      return reply.code(400).send({ code: "invalid", error: error.issues[0]?.message ?? "Invalid request" });
    }
    const status = typeof (error as { statusCode?: number }).statusCode === "number"
      ? (error as { statusCode: number }).statusCode
      : 500;
    if (status >= 500) {
      console.error(request.method, request.url, error);
    }
    const message = status >= 500 ? "Internal error" : error instanceof Error ? error.message : "Request failed";
    return reply.code(status).send({ code: status === 401 ? "unauthenticated" : "error", error: message });
  });

  async function loadOwnedLiveSession(id: string, userId: string) {
    const result = await options.db.query<SessionRow>(
      `SELECT s.*, u.username AS host_username FROM host_sessions s JOIN users u ON u.id = s.host_user_id
       WHERE s.id = $1 AND s.host_user_id = $2 AND s.status IN ('starting','live')`,
      [id, userId],
    );
    const row = result.rows[0];
    if (!row) {
      return null;
    }
    return {
      id: row.id,
      visibility: row.visibility,
      worldName: row.world_name,
      mcVersion: row.mc_version,
      protocolVersion: row.protocol_version,
      maxPlayers: row.max_players,
      playerCount: row.player_count,
      friendsOnly: row.friends_only,
      allowOffline: row.allow_offline,
      allowPremium: row.allow_premium,
      chatEnabled: row.chat_enabled,
      pvpEnabled: row.pvp_enabled,
      playerDamageEnabled: row.player_damage_enabled,
      status: row.status,
      relay: {
        controlHost: row.relay_control_host,
        controlPort: row.relay_control_port,
        publicHost: row.relay_public_host,
        publicPort: row.relay_public_port,
      },
    };
  }

  async function acceptedFriendIds(userId: string): Promise<Set<string>> {
    const rows = await options.db.query<{ id: string }>(
      `SELECT CASE WHEN requester_id = $1 THEN addressee_id ELSE requester_id END AS id
       FROM friendships WHERE status = 'accepted' AND (requester_id = $1 OR addressee_id = $1)`,
      [userId],
    );
    return new Set(rows.rows.map((row) => row.id));
  }

  async function expireStaleSessions(): Promise<void> {
    await options.db.query(
      `UPDATE host_sessions SET status = 'stopped', stopped_at = NOW()
       WHERE status IN ('starting','live') AND last_heartbeat_at < NOW() - INTERVAL '10 minutes'
         AND id NOT IN (SELECT id FROM cloud_servers WHERE deleted_at IS NULL AND status IN ('online','provisioning'))`,
    );
  }

  async function expireInvites(): Promise<void> {
    await options.db.query(
      `UPDATE invites SET status = 'expired' WHERE status = 'pending' AND expires_at < NOW()`,
    );
  }

  async function grantJoin(user: AuthedUser, session: SessionRow) {
    const storedWs = session.relay_control_host === "ws" || session.relay_public_host === "ws";
    let lookup: { live: boolean; publicHost?: string; publicPort?: number } | null = null;
    if (!storedWs) {
      try {
        lookup = await options.relay.lookup(session.id);
      } catch {
        lookup = null;
      }
    }
    const tcpHost = lookup?.publicHost || session.relay_public_host;
    const tcpPort = Number(lookup?.publicPort ?? session.relay_public_port ?? 0);
    const wsMode = storedWs || !tcpHost || tcpHost === "ws" || !Number.isFinite(tcpPort) || tcpPort <= 0;
    const connectHost = wsMode ? "127.0.0.1" : tcpHost;
    const connectPort = wsMode ? 0 : tcpPort;
    try {
      await options.db.query(
        `INSERT INTO join_grants (session_id, user_id, username, expires_at) VALUES ($1,$2,$3, NOW() + INTERVAL '10 minutes')`,
        [String(session.id), String(user.id), user.username],
      );
    } catch {
      /* grant is best-effort; the guest still needs join info */
    }
    try {
      await options.db.query(
        `INSERT INTO recent_worlds (user_id, label, session_id, address, last_joined_at)
         VALUES ($1,$2,$3,$4,NOW())
         ON CONFLICT (user_id, label) DO UPDATE SET session_id = $3, address = $4, last_joined_at = NOW()`,
        [user.id, session.world_name, session.id, `${connectHost}:${connectPort}`],
      );
      await options.db.query(
        `INSERT INTO recent_players (user_id, other_user_id, last_seen_at) VALUES ($1,$2,NOW())
         ON CONFLICT (user_id, other_user_id) DO UPDATE SET last_seen_at = NOW()`,
        [user.id, session.host_user_id],
      );
    } catch {
      /* recents are optional */
    }
    events.send(session.host_user_id, "player_joining", { username: user.username });
    return {
      sessionId: session.id,
      hostUsername: session.host_username,
      worldName: session.world_name,
      mcVersion: session.mc_version,
      protocolVersion: session.protocol_version,
      connectHost,
      connectPort,
      viaRelay: true,
      relayMode: wsMode ? "websocket" : "tcp",
      offlineUsername: user.username,
    };
  }

  function truthy(value: unknown): boolean {
    return value === true || value === "t" || value === "true" || value === 1 || value === "1";
  }

  function toPublicSession(row: Record<string, unknown>) {
    return {
      id: row.id,
      hostUsername: row.host_username,
      hostUserId: row.host_user_id,
      worldName: row.world_name,
      mcVersion: row.mc_version,
      protocolVersion: row.protocol_version,
      playerCount: row.player_count,
      maxPlayers: row.max_players,
      friendsOnly: row.friends_only,
      visibility: row.visibility,
      allowOffline: row.allow_offline,
      allowPremium: row.allow_premium,
    };
  }

  return app;
}

interface SessionRow {
  id: string;
  host_user_id: string;
  host_username: string;
  visibility: string;
  world_name: string;
  mc_version: string;
  protocol_version: number;
  max_players: number;
  player_count: number;
  friends_only: boolean;
  allow_offline: boolean;
  allow_premium: boolean;
  chat_enabled: boolean;
  pvp_enabled: boolean;
  player_damage_enabled: boolean;
  status: string;
  relay_control_host: string | null;
  relay_control_port: number | null;
  relay_public_host: string | null;
  relay_public_port: number | null;
}

interface FriendRow {
  id: string;
  status: string;
  requester_id: string;
  addressee_id: string;
  username: string;
  other_id: string;
  account_kind: string;
  incoming: boolean;
  presence_status: string;
  location: string | null;
  mc_version: string | null;
  activity: string | null;
  hosting: boolean;
  host_session_id: string | null;
}

interface InviteRow {
  id: string;
  from_user_id: string;
  to_user_id: string;
  from_username: string;
  to_username: string;
  server_address: string;
  server_port: number;
  server_name: string | null;
  session_id: string | null;
  invite_kind: string | null;
  status: string;
  expires_at: Date | string;
  created_at: Date | string;
}
