import type { FastifyInstance, FastifyRequest } from "fastify";
import { z } from "zod";
import type { Db } from "./db.js";
import { normalizeUsername } from "./crypto.js";
import type { EventHub } from "./events.js";

export interface SocialUser {
  id: string;
  username: string;
}

export interface SocialContext {
  db: Db;
  events: EventHub;
  authenticate: (request: FastifyRequest) => Promise<SocialUser>;
  acceptedFriendIds: (userId: string) => Promise<Set<string>>;
  httpError: (status: number, message: string) => Error;
}

const messageHits = new Map<string, number[]>();

function tooMany(key: string, max: number, windowMs: number): boolean {
  const now = Date.now();
  const hits = (messageHits.get(key) ?? []).filter((time) => now - time < windowMs);
  if (hits.length >= max) {
    messageHits.set(key, hits);
    return true;
  }
  hits.push(now);
  messageHits.set(key, hits);
  return false;
}

async function settingsFor(db: Db, userId: string) {
  const rows = await db.query<{
    online_visible: boolean;
    allow_invites: boolean;
    allow_friend_requests: boolean;
    notify_messages: boolean;
    notify_invites: boolean;
    notify_friend_online: boolean;
  }>(
    `INSERT INTO user_settings (user_id) VALUES ($1)
     ON CONFLICT (user_id) DO UPDATE SET user_id = EXCLUDED.user_id
     RETURNING online_visible, allow_invites, allow_friend_requests, notify_messages, notify_invites, notify_friend_online`,
    [userId],
  );
  const row = rows.rows[0];
  return {
    onlineVisible: row?.online_visible !== false,
    allowInvites: row?.allow_invites !== false,
    allowFriendRequests: row?.allow_friend_requests !== false,
    notifyMessages: row?.notify_messages !== false,
    notifyInvites: row?.notify_invites !== false,
    notifyFriendOnline: row?.notify_friend_online !== false,
  };
}

function truthy(value: unknown): boolean {
  return value === true || value === "t" || value === "true" || value === 1 || value === "1";
}

export async function registerSocial(app: FastifyInstance, ctx: SocialContext): Promise<void> {
  const { db, events, authenticate, acceptedFriendIds, httpError } = ctx;

  app.get("/v1/users/search", async (request) => {
    const user = await authenticate(request);
    const query = z.object({ q: z.string().min(1).max(32) }).parse(request.query);
    const needle = `%${normalizeUsername(query.q)}%`;
    const rows = await db.query<{ username: string; account_kind: string }>(
      `SELECT u.username, u.account_kind
       FROM users u
       WHERE u.username_normalized LIKE $1
         AND u.id <> $2
         AND u.id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = $2)
         AND u.id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = $2)
       ORDER BY u.username
       LIMIT 20`,
      [needle, user.id],
    );
    return {
      users: rows.rows.map((row) => ({
        username: row.username,
        accountKind: row.account_kind,
      })),
    };
  });

  app.get("/v1/users/:username", async (request, reply) => {
    const user = await authenticate(request);
    const { username } = request.params as { username: string };
    const rows = await db.query<{
      id: string;
      username: string;
      account_kind: string;
      created_at: Date | string;
      presence_status: string | null;
      location: string | null;
      mc_version: string | null;
      activity: string | null;
      hosting: boolean | null;
      host_session_id: string | null;
      online_visible: boolean | null;
    }>(
      `SELECT u.id, u.username, u.account_kind, u.created_at,
              p.status AS presence_status, p.location, p.mc_version, p.activity, p.hosting, p.host_session_id,
              s.online_visible
       FROM users u
       LEFT JOIN presence p ON p.user_id = u.id
       LEFT JOIN user_settings s ON s.user_id = u.id
       WHERE u.username_normalized = $1`,
      [normalizeUsername(username)],
    );
    const profile = rows.rows[0];
    if (!profile) {
      return reply.code(404).send({ code: "not_found", error: "No BlazeHost user has that username." });
    }
    const blocked = await db.query(
      `SELECT 1 FROM blocks WHERE (blocker_id = $1 AND blocked_id = $2) OR (blocker_id = $2 AND blocked_id = $1)`,
      [user.id, profile.id],
    );
    if (blocked.rows.length) {
      return reply.code(404).send({ code: "not_found", error: "No BlazeHost user has that username." });
    }
    const friends = await acceptedFriendIds(user.id);
    const visible = profile.online_visible !== false;
    return {
      username: profile.username,
      accountKind: profile.account_kind,
      createdAt: profile.created_at,
      isSelf: profile.id === user.id,
      isFriend: friends.has(profile.id),
      online: visible && profile.presence_status === "online",
      location: visible ? profile.location : null,
      mcVersion: visible ? profile.mc_version : null,
      activity: visible ? profile.activity : null,
      hosting: visible && truthy(profile.hosting),
      hostSessionId: visible && friends.has(profile.id) ? profile.host_session_id : null,
    };
  });

  app.get("/v1/me/settings", async (request) => {
    const user = await authenticate(request);
    return settingsFor(db, user.id);
  });

  app.patch("/v1/me/settings", async (request) => {
    const user = await authenticate(request);
    const body = z
      .object({
        onlineVisible: z.boolean().optional(),
        allowInvites: z.boolean().optional(),
        allowFriendRequests: z.boolean().optional(),
        notifyMessages: z.boolean().optional(),
        notifyInvites: z.boolean().optional(),
        notifyFriendOnline: z.boolean().optional(),
      })
      .parse(request.body);
    const current = await settingsFor(db, user.id);
    const next = {
      onlineVisible: body.onlineVisible ?? current.onlineVisible,
      allowInvites: body.allowInvites ?? current.allowInvites,
      allowFriendRequests: body.allowFriendRequests ?? current.allowFriendRequests,
      notifyMessages: body.notifyMessages ?? current.notifyMessages,
      notifyInvites: body.notifyInvites ?? current.notifyInvites,
      notifyFriendOnline: body.notifyFriendOnline ?? current.notifyFriendOnline,
    };
    await db.query(
      `INSERT INTO user_settings (user_id, online_visible, allow_invites, allow_friend_requests, notify_messages, notify_invites, notify_friend_online, updated_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,NOW())
       ON CONFLICT (user_id) DO UPDATE SET
         online_visible = $2, allow_invites = $3, allow_friend_requests = $4,
         notify_messages = $5, notify_invites = $6, notify_friend_online = $7, updated_at = NOW()`,
      [
        user.id,
        next.onlineVisible,
        next.allowInvites,
        next.allowFriendRequests,
        next.notifyMessages,
        next.notifyInvites,
        next.notifyFriendOnline,
      ],
    );
    if (next.onlineVisible === false) {
      await db.query(`UPDATE presence SET status = 'offline' WHERE user_id = $1`, [user.id]);
    }
    return next;
  });

  app.get("/v1/blocks", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query<{ username: string; created_at: Date | string }>(
      `SELECT u.username, b.created_at
       FROM blocks b JOIN users u ON u.id = b.blocked_id
       WHERE b.blocker_id = $1
       ORDER BY u.username`,
      [user.id],
    );
    return { blocked: rows.rows.map((row) => ({ username: row.username, createdAt: row.created_at })) };
  });

  app.delete("/v1/blocks/:username", async (request) => {
    const user = await authenticate(request);
    const { username } = request.params as { username: string };
    await db.query(
      `DELETE FROM blocks WHERE blocker_id = $1 AND blocked_id = (
         SELECT id FROM users WHERE username_normalized = $2
       )`,
      [user.id, normalizeUsername(username)],
    );
    return { ok: true };
  });

  app.get("/v1/messages/conversations", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query<{
      other_id: string;
      username: string;
      body: string;
      created_at: Date | string;
      unread: string;
      presence_status: string | null;
      online_visible: boolean | null;
    }>(
      `SELECT other_id, u.username, m.body, m.created_at,
              (SELECT COUNT(*)::text FROM messages x
                WHERE x.to_user_id = $1 AND x.from_user_id = other_id AND x.read_at IS NULL) AS unread,
              p.status AS presence_status, s.online_visible
       FROM (
         SELECT CASE WHEN from_user_id = $1 THEN to_user_id ELSE from_user_id END AS other_id,
                MAX(created_at) AS last_at
         FROM messages
         WHERE from_user_id = $1 OR to_user_id = $1
         GROUP BY 1
       ) conv
       JOIN users u ON u.id = conv.other_id
       JOIN messages m ON m.created_at = conv.last_at
         AND ((m.from_user_id = $1 AND m.to_user_id = conv.other_id) OR (m.to_user_id = $1 AND m.from_user_id = conv.other_id))
       LEFT JOIN presence p ON p.user_id = conv.other_id
       LEFT JOIN user_settings s ON s.user_id = conv.other_id
       ORDER BY conv.last_at DESC
       LIMIT 50`,
      [user.id],
    );
    return {
      conversations: rows.rows.map((row) => ({
        username: row.username,
        lastMessage: row.body,
        lastAt: row.created_at,
        unread: Number(row.unread ?? 0),
        online: row.online_visible !== false && row.presence_status === "online",
      })),
    };
  });

  app.get("/v1/messages", async (request, reply) => {
    const user = await authenticate(request);
    const query = z.object({ username: z.string().min(1) }).parse(request.query);
    const other = await db.query<{ id: string; username: string }>(
      `SELECT id, username FROM users WHERE username_normalized = $1`,
      [normalizeUsername(query.username)],
    );
    if (!other.rows.length) {
      return reply.code(404).send({ code: "not_found", error: "No BlazeHost user has that username." });
    }
    const friends = await acceptedFriendIds(user.id);
    if (!friends.has(other.rows[0].id) && other.rows[0].id !== user.id) {
      return reply.code(403).send({ code: "not_friends", error: "You can only message accepted friends." });
    }
    const rows = await db.query<{
      id: string;
      from_user_id: string;
      body: string;
      created_at: Date | string;
      read_at: Date | string | null;
      from_username: string;
    }>(
      `SELECT m.id, m.from_user_id, m.body, m.created_at, m.read_at, u.username AS from_username
       FROM messages m JOIN users u ON u.id = m.from_user_id
       WHERE (m.from_user_id = $1 AND m.to_user_id = $2) OR (m.from_user_id = $2 AND m.to_user_id = $1)
       ORDER BY m.created_at ASC
       LIMIT 200`,
      [user.id, other.rows[0].id],
    );
    await db.query(
      `UPDATE messages SET read_at = NOW() WHERE to_user_id = $1 AND from_user_id = $2 AND read_at IS NULL`,
      [user.id, other.rows[0].id],
    );
    return {
      username: other.rows[0].username,
      messages: rows.rows.map((row) => ({
        id: row.id,
        fromUsername: row.from_username,
        body: row.body,
        createdAt: row.created_at,
        mine: row.from_user_id === user.id,
        read: row.read_at != null || row.from_user_id === user.id,
      })),
    };
  });

  app.post("/v1/messages", async (request, reply) => {
    const user = await authenticate(request);
    if (tooMany(`msg:${user.id}`, 40, 60_000)) {
      return reply.code(429).send({ code: "rate_limited", error: "You are sending messages too quickly." });
    }
    const body = z.object({ username: z.string(), body: z.string().min(1).max(4000) }).parse(request.body);
    const other = await db.query<{ id: string; username: string }>(
      `SELECT id, username FROM users WHERE username_normalized = $1`,
      [normalizeUsername(body.username)],
    );
    if (!other.rows.length) {
      return reply.code(404).send({ code: "not_found", error: "No BlazeHost user has that username." });
    }
    if (other.rows[0].id === user.id) {
      return reply.code(400).send({ code: "invalid", error: "You cannot message yourself." });
    }
    const blocked = await db.query(
      `SELECT 1 FROM blocks WHERE (blocker_id = $1 AND blocked_id = $2) OR (blocker_id = $2 AND blocked_id = $1)`,
      [user.id, other.rows[0].id],
    );
    if (blocked.rows.length) {
      return reply.code(403).send({ code: "blocked", error: "You cannot message that player." });
    }
    const friends = await acceptedFriendIds(user.id);
    if (!friends.has(other.rows[0].id)) {
      return reply.code(403).send({ code: "not_friends", error: "You can only message accepted friends." });
    }
    const inserted = await db.query<{ id: string; created_at: Date | string }>(
      `INSERT INTO messages (from_user_id, to_user_id, body) VALUES ($1,$2,$3) RETURNING id, created_at`,
      [user.id, other.rows[0].id, body.body],
    );
    const message = inserted.rows[0];
    events.send(other.rows[0].id, "message", {
      id: message.id,
      from: user.username,
      body: body.body,
      createdAt: message.created_at,
    });
    return {
      id: message.id,
      fromUsername: user.username,
      body: body.body,
      createdAt: message.created_at,
      mine: true,
      read: false,
    };
  });

  app.get("/v1/recent/worlds", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query<{ label: string; session_id: string | null; address: string | null; last_joined_at: Date | string }>(
      `SELECT label, session_id, address, last_joined_at FROM recent_worlds WHERE user_id = $1 ORDER BY last_joined_at DESC LIMIT 20`,
      [user.id],
    );
    return {
      worlds: rows.rows.map((row) => ({
        label: row.label,
        sessionId: row.session_id,
        address: row.address,
        lastJoinedAt: row.last_joined_at,
      })),
    };
  });

  app.get("/v1/recent/players", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query<{ username: string; last_seen_at: Date | string }>(
      `SELECT u.username, r.last_seen_at
       FROM recent_players r JOIN users u ON u.id = r.other_user_id
       WHERE r.user_id = $1
       ORDER BY r.last_seen_at DESC
       LIMIT 20`,
      [user.id],
    );
    return { players: rows.rows.map((row) => ({ username: row.username, lastSeenAt: row.last_seen_at })) };
  });

  app.get("/v1/unread", async (request) => {
    const user = await authenticate(request);
    const rows = await db.query<{ count: string }>(
      `SELECT COUNT(*)::text AS count FROM messages WHERE to_user_id = $1 AND read_at IS NULL`,
      [user.id],
    );
    return { unread: Number(rows.rows[0]?.count ?? 0) };
  });

  void httpError;
}
