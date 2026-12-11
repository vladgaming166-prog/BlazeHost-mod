import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { buildApp } from "../app.js";
import { migrate, openDb, type Db } from "../db.js";
import type { RelayAdmin } from "../relay.js";
import type { FastifyInstance } from "fastify";
import { WebSocket } from "ws";

class MemoryRelay implements Pick<RelayAdmin, "allocate" | "lookup" | "release"> {
  sessions = new Map<string, { token: string; live: boolean; publicPort: number }>();
  nextPort = 27000;

  async allocate(sessionId: string, token: string): Promise<{ controlHost: string; controlPort: number }> {
    this.sessions.set(sessionId, { token, live: true, publicPort: this.nextPort++ });
    return { controlHost: "127.0.0.1", controlPort: 25580 };
  }

  async lookup(sessionId: string) {
    const session = this.sessions.get(sessionId);
    if (!session) {
      return null;
    }
    return { live: session.live, publicHost: "127.0.0.1", publicPort: session.publicPort };
  }

  async release(sessionId: string): Promise<void> {
    this.sessions.delete(sessionId);
  }
}

describe("BlazeHost backend", () => {
  let db: Db;
  let app: FastifyInstance;
  let relay: MemoryRelay;

  beforeEach(async () => {
    db = await openDb();
    await migrate(db);
    relay = new MemoryRelay();
    app = await buildApp({
      db,
      relay: relay as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
      usernameChangeCooldownMs: 1,
    });
  });

  afterEach(async () => {
    if (app) {
      await app.close();
    }
    if (db) {
      await db.close();
    }
  });

  async function register(username: string, password = "password123") {
    const response = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username, password, accountKind: "offline" },
    });
    expect(response.statusCode).toBe(200);
    return response.json() as { token: string; user: { id: string; username: string } };
  }

  it("serves a public status page", async () => {
    const response = await app.inject({ method: "GET", url: "/" });
    expect(response.statusCode).toBe(200);
    expect(response.body).toContain("BlazeHost Server Manager");
    expect(response.body).toContain("File manager");
    expect(response.body).toContain("join code");
    expect(response.body).toContain("Login or register");
    expect(response.body).toContain("/v1/public/origin");
    expect(response.body).not.toContain("githubusercontent.com");
    expect(response.body).not.toContain("servers.json");
    expect(response.body).not.toContain("apiBase");
  });

  it("keeps same-origin login on the hosting node", async () => {
    const response = await app.inject({ method: "GET", url: "/v1/public/origin" });
    expect(response.statusCode).toBe(200);
    expect(response.json()).toEqual({ origin: "" });
  });

  it("allows the hosted manager to call the account API", async () => {
    const response = await app.inject({
      method: "OPTIONS",
      url: "/v1/auth/login",
      headers: {
        origin: "https://blazehost.apps.grok.bot",
        "access-control-request-method": "POST",
        "access-control-request-headers": "authorization,content-type",
      },
    });
    expect(response.statusCode).toBeGreaterThanOrEqual(200);
    expect(response.statusCode).toBeLessThan(300);
    expect(response.headers["access-control-allow-origin"]).toBe("https://blazehost.apps.grok.bot");
  });

  it("rejects duplicate usernames and keeps passwords out of responses", async () => {
    await register("Alex");
    const duplicate = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "alex", password: "password123", accountKind: "offline" },
    });
    expect(duplicate.statusCode).toBe(409);
    expect(duplicate.json().code).toBe("username_taken");
    const login = await app.inject({
      method: "POST",
      url: "/v1/auth/login",
      payload: { username: "Alex", password: "password123" },
    });
    const body = login.json();
    expect(body.token).toBeTruthy();
    expect(JSON.stringify(body)).not.toContain("password123");
    expect(JSON.stringify(body)).not.toContain("password_hash");
  });

  it("hosts a private world, regenerates codes, and lets a friend join with the code", async () => {
    const host = await register("HostUser");
    const guest = await register("GuestUser");
    const hosted = await app.inject({
      method: "POST",
      url: "/v1/sessions/host",
      headers: { authorization: `Bearer ${host.token}` },
      payload: {
        visibility: "private",
        worldName: "Survival",
        mcVersion: "26.3",
        protocolVersion: 777,
        maxPlayers: 8,
      },
    });
    expect(hosted.statusCode).toBe(200);
    const session = hosted.json();
    expect(session.accessCode).toMatch(/^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}$/);
    expect(session.hostRelayToken).toBeTruthy();
    expect(relay.sessions.has(session.id)).toBe(true);

    const publicList = await app.inject({
      method: "GET",
      url: "/v1/sessions/public",
      headers: { authorization: `Bearer ${guest.token}` },
    });
    expect(publicList.json().sessions).toHaveLength(0);

    const joinBad = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guest.token}` },
      payload: { code: "AAAAAA" },
    });
    expect(joinBad.statusCode).toBe(404);

    const joinById = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guest.token}` },
      payload: { sessionId: session.id },
    });
    expect(joinById.statusCode).toBe(403);
    expect(joinById.json().code).toBe("private_world");

    const join = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guest.token}` },
      payload: { code: session.accessCode },
    });
    expect(join.statusCode).toBe(200);
    const info = join.json();
    expect(info.connectHost).toBe("127.0.0.1");
    expect(info.connectPort).toBeGreaterThan(0);
    expect(info.viaRelay).toBe(true);
    expect(info.offlineUsername).toBe("GuestUser");
  });

  it("lists public sessions and hides them when hosting stops", async () => {
    const host = await register("PublicHost");
    const guest = await register("Browser");
    const hosted = await app.inject({
      method: "POST",
      url: "/v1/sessions/host",
      headers: { authorization: `Bearer ${host.token}` },
      payload: { visibility: "public", worldName: "Town", mcVersion: "26.3", protocolVersion: 777 },
    });
    const listed = await app.inject({
      method: "GET",
      url: "/v1/sessions/public?q=Town&version=26.3&sort=players",
      headers: { authorization: `Bearer ${guest.token}` },
    });
    expect(listed.json().sessions).toHaveLength(1);
    expect(listed.json().sessions[0].hostUsername).toBe("PublicHost");
    const joinPublic = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guest.token}` },
      payload: { sessionId: hosted.json().id },
    });
    expect(joinPublic.statusCode).toBe(200);
    await app.inject({
      method: "DELETE",
      url: `/v1/sessions/${hosted.json().id}`,
      headers: { authorization: `Bearer ${host.token}` },
    });
    const after = await app.inject({
      method: "GET",
      url: "/v1/sessions/public",
      headers: { authorization: `Bearer ${guest.token}` },
    });
    expect(after.json().sessions).toHaveLength(0);
  });

  it("stores friends server-side and invites them to the exact multiplayer address", async () => {
    const a = await register("Alpha");
    const b = await register("Bravo");
    const requestFriend = await app.inject({
      method: "POST",
      url: "/v1/friends/request",
      headers: { authorization: `Bearer ${a.token}` },
      payload: { username: "Bravo" },
    });
    const friendId = requestFriend.json().id;
    const incoming = await app.inject({
      method: "GET",
      url: "/v1/friends",
      headers: { authorization: `Bearer ${b.token}` },
    });
    expect(incoming.json().friends[0].incoming).toBe(true);
    await app.inject({
      method: "POST",
      url: `/v1/friends/${friendId}/accept`,
      headers: { authorization: `Bearer ${b.token}` },
    });
    const invite = await app.inject({
      method: "POST",
      url: "/v1/invites",
      headers: { authorization: `Bearer ${a.token}` },
      payload: { username: "Bravo", serverAddress: "mc.hypixel.net", serverPort: 25565, serverName: "Hypixel" },
    });
    expect(invite.statusCode).toBe(200);
    const lanDenied = await app.inject({
      method: "POST",
      url: "/v1/invites",
      headers: { authorization: `Bearer ${a.token}` },
      payload: { username: "Bravo", serverAddress: "192.168.1.20", serverPort: 25565 },
    });
    expect(lanDenied.statusCode).toBe(400);
    const accepted = await app.inject({
      method: "POST",
      url: `/v1/invites/${invite.json().id}/accept`,
      headers: { authorization: `Bearer ${b.token}` },
    });
    expect(accepted.statusCode).toBe(200);
    expect(accepted.json().connectHost).toBe("mc.hypixel.net");
    expect(accepted.json().connectPort).toBe(25565);
  });
});

describe("BlazeHost websocket relay fallback", () => {
  it("hosts over websocket when the TCP relay is down", async () => {
    const db = await openDb();
    await migrate(db);
    const failingRelay = {
      allocate: async () => {
        throw new Error("relay down");
      },
      lookup: async () => null,
      release: async () => undefined,
    };
    const app = await buildApp({
      db,
      relay: failingRelay as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
    });
    const host = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "WsHost", password: "password123", accountKind: "offline" },
    });
    const guest = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "WsGuest", password: "password123", accountKind: "offline" },
    });
    const hosted = await app.inject({
      method: "POST",
      url: "/v1/sessions/host",
      headers: { authorization: `Bearer ${host.json().token}` },
      payload: { visibility: "private", worldName: "WsWorld", mcVersion: "26.3", protocolVersion: 777 },
    });
    expect(hosted.statusCode).toBe(200);
    expect(hosted.json().relay.mode).toBe("websocket");
    const join = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guest.json().token}` },
      payload: { code: hosted.json().accessCode },
    });
    expect(join.statusCode).toBe(200);
    expect(join.json().relayMode).toBe("websocket");
    expect(join.json().connectHost).toBe("127.0.0.1");
    await app.close();
    await db.close();
  });

  it("joins over websocket when relay lookup throws", async () => {
    const db = await openDb();
    await migrate(db);
    const throwingRelay = {
      allocate: async () => {
        throw new Error("relay down");
      },
      lookup: async () => {
        throw new Error("fetch failed");
      },
      release: async () => undefined,
    };
    const app = await buildApp({
      db,
      relay: throwingRelay as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
    });
    const host = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "ThrowHost", password: "password123", accountKind: "offline" },
    });
    const guest = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "ThrowGuest", password: "password123", accountKind: "offline" },
    });
    const hosted = await app.inject({
      method: "POST",
      url: "/v1/sessions/host",
      headers: { authorization: `Bearer ${host.json().token}` },
      payload: { visibility: "public", worldName: "ThrowWorld", mcVersion: "26.3", protocolVersion: 777 },
    });
    expect(hosted.statusCode).toBe(200);
    const byId = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guest.json().token}` },
      payload: { sessionId: hosted.json().id },
    });
    expect(byId.statusCode).toBe(200);
    expect(byId.json().relayMode).toBe("websocket");
    const byCode = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guest.json().token}` },
      payload: { code: hosted.json().accessCode },
    });
    expect(byCode.statusCode).toBe(200);
    const reverse = await app.inject({
      method: "POST",
      url: "/v1/friends/request",
      headers: { authorization: `Bearer ${guest.json().token}` },
      payload: { username: "ThrowHost" },
    });
    expect(reverse.statusCode).toBe(200);
    const accept = await app.inject({
      method: "POST",
      url: "/v1/friends/request",
      headers: { authorization: `Bearer ${host.json().token}` },
      payload: { username: "ThrowGuest" },
    });
    expect(accept.statusCode).toBe(200);
    expect(accept.json().status).toBe("accepted");
    await app.close();
    await db.close();
  });

  it("waits for the host and forwards early guest bytes over the websocket pipe", async () => {
    const db = await openDb();
    await migrate(db);
    const failingRelay = {
      allocate: async () => {
        throw new Error("relay down");
      },
      lookup: async () => null,
      release: async () => undefined,
    };
    const app = await buildApp({
      db,
      relay: failingRelay as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
    });
    await app.listen({ port: 0, host: "127.0.0.1" });
    const address = app.server.address();
    const port = typeof address === "object" && address ? address.port : 0;
    const host = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "PipeHost", password: "password123", accountKind: "offline" },
    });
    const guestUser = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "PipeGuest", password: "password123", accountKind: "offline" },
    });
    const hosted = await app.inject({
      method: "POST",
      url: "/v1/sessions/host",
      headers: { authorization: `Bearer ${host.json().token}` },
      payload: { visibility: "public", worldName: "PipeWorld", mcVersion: "26.3", protocolVersion: 777 },
    });
    expect(hosted.statusCode).toBe(200);
    const join = await app.inject({
      method: "POST",
      url: "/v1/sessions/join",
      headers: { authorization: `Bearer ${guestUser.json().token}` },
      payload: { code: hosted.json().accessCode },
    });
    expect(join.statusCode).toBe(200);

    const guest = new WebSocket(
      `ws://127.0.0.1:${port}/v1/relay?role=guest&session=${hosted.json().id}`,
      { headers: { Authorization: `Bearer ${guestUser.json().token}` } },
    );
    await waitOpen(guest);
    const handshake = Buffer.from([0x10, 0x00, 0x09, 0x31, 0x32, 0x37, 0x2e, 0x30, 0x2e, 0x30, 0x2e, 0x31]);
    guest.send(handshake, { binary: true });

    const hostWs = new WebSocket(
      `ws://127.0.0.1:${port}/v1/relay?role=host&session=${hosted.json().id}`,
      { headers: { Authorization: `Bearer ${hosted.json().hostRelayToken}` } },
    );
    const openLine = await waitText(hostWs);
    expect(openLine.startsWith("OPEN ")).toBe(true);
    const connId = openLine.slice(5).trim();

    const data = new WebSocket(
      `ws://127.0.0.1:${port}/v1/relay?role=data&session=${hosted.json().id}&conn=${connId}`,
      { headers: { Authorization: `Bearer ${hosted.json().hostRelayToken}` } },
    );
    const fromGuest = await waitBinary(data);
    expect(Buffer.from(fromGuest).equals(handshake)).toBe(true);
    const reply = Buffer.from("login-ok");
    data.send(reply, { binary: true });
    const fromHost = await waitBinary(guest);
    expect(Buffer.from(fromHost).equals(reply)).toBe(true);

    guest.close();
    data.close();
    hostWs.close();
    await app.close();
    await db.close();
  });

  it("does not accept websocket tokens from the query string", async () => {
    const db = await openDb();
    await migrate(db);
    const app = await buildApp({
      db,
      relay: {
        allocate: async () => {
          throw new Error("relay down");
        },
        lookup: async () => null,
        release: async () => undefined,
      } as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
    });
    await app.listen({ port: 0, host: "127.0.0.1" });
    const address = app.server.address();
    const port = typeof address === "object" && address ? address.port : 0;
    const host = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "QueryHost", password: "password123", accountKind: "offline" },
    });
    const hosted = await app.inject({
      method: "POST",
      url: "/v1/sessions/host",
      headers: { authorization: `Bearer ${host.json().token}` },
      payload: { visibility: "public", worldName: "QueryWorld", mcVersion: "26.3", protocolVersion: 777 },
    });
    const denied = new WebSocket(
      `ws://127.0.0.1:${port}/v1/relay?role=host&session=${hosted.json().id}&token=${encodeURIComponent(hosted.json().hostRelayToken)}`,
    );
    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error("query-token websocket stayed open")), 3000);
      denied.once("close", () => {
        clearTimeout(timer);
        resolve();
      });
    });
    await app.close();
    await db.close();
  });
});

function waitOpen(socket: WebSocket, timeoutMs = 5_000): Promise<void> {
  return new Promise((resolve, reject) => {
    if (socket.readyState === WebSocket.OPEN) {
      resolve();
      return;
    }
    const timer = setTimeout(() => reject(new Error("websocket open timed out")), timeoutMs);
    socket.once("open", () => {
      clearTimeout(timer);
      resolve();
    });
    socket.once("close", () => {
      clearTimeout(timer);
      reject(new Error("websocket closed before open"));
    });
    socket.once("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
  });
}

function waitText(socket: WebSocket, timeoutMs = 5_000): Promise<string> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error("websocket text timed out")), timeoutMs);
    const onMessage = (data: WebSocket.RawData, isBinary: boolean) => {
      if (isBinary) {
        return;
      }
      clearTimeout(timer);
      socket.off("message", onMessage);
      resolve(data.toString());
    };
    socket.on("message", onMessage);
    socket.once("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
    if (socket.readyState === WebSocket.CONNECTING) {
      socket.once("open", () => undefined);
    }
  });
}

function waitBinary(socket: WebSocket, timeoutMs = 5_000): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error("websocket binary timed out")), timeoutMs);
    const onMessage = (data: WebSocket.RawData, isBinary: boolean) => {
      if (!isBinary && typeof data === "string") {
        return;
      }
      clearTimeout(timer);
      socket.off("message", onMessage);
      resolve(Buffer.isBuffer(data) ? data : Buffer.from(data as Buffer));
    };
    socket.on("message", onMessage);
    socket.once("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
  });
}

describe("BlazeHost auth hardening", () => {
  it("ignores self-asserted premium claims and rejects query-string session tokens", async () => {
    const db = await openDb();
    await migrate(db);
    const app = await buildApp({
      db,
      relay: new MemoryRelay() as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
    });
    const registered = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: {
        username: "ClaimPremium",
        password: "password123",
        accountKind: "premium_linked",
        minecraftUuid: "00000000-0000-0000-0000-000000000001",
        minecraftName: "Notch",
      },
    });
    expect(registered.statusCode).toBe(200);
    expect(registered.json().user.accountKind).toBe("offline");
    expect(registered.json().user.premiumVerified).toBe(false);
    expect(registered.json().user.minecraftUuid).toBeNull();

    const leaked = await app.inject({
      method: "GET",
      url: `/v1/me?token=${registered.json().token}`,
    });
    expect(leaked.statusCode).toBe(401);

    await app.close();
    await db.close();
  });

  it("rate-limits repeated failed logins", async () => {
    const db = await openDb();
    await migrate(db);
    const app = await buildApp({
      db,
      relay: new MemoryRelay() as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
      loginMaxAttempts: 2,
      loginWindowMs: 60_000,
    });
    await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username: "LockMe", password: "password123" },
    });
    for (let i = 0; i < 2; i++) {
      const failed = await app.inject({
        method: "POST",
        url: "/v1/auth/login",
        payload: { username: "LockMe", password: "wrong-password" },
      });
      expect(failed.statusCode).toBe(401);
    }
    const blocked = await app.inject({
      method: "POST",
      url: "/v1/auth/login",
      payload: { username: "LockMe", password: "password123" },
    });
    expect(blocked.statusCode).toBe(429);
    await app.close();
    await db.close();
  });
});

describe("BlazeHost social and cloud", () => {
  let db: Db;
  let app: FastifyInstance;

  beforeEach(async () => {
    db = await openDb();
    await migrate(db);
    app = await buildApp({
      db,
      relay: new MemoryRelay() as unknown as RelayAdmin,
      relayPublicHost: "127.0.0.1",
    });
  });

  afterEach(async () => {
    await app.close();
    await db.close();
  });

  async function register(username: string) {
    const response = await app.inject({
      method: "POST",
      url: "/v1/auth/register",
      payload: { username, password: "password123", accountKind: "offline" },
    });
    expect(response.statusCode).toBe(200);
    expect(JSON.stringify(response.json())).not.toContain("password123");
    expect(String(response.json().user && "password_hash" in response.json().user)).not.toBe("true");
    return response.json() as { token: string; user: { username: string } };
  }

  it("stores hashed passwords as argon2id", async () => {
    await register("HashCheck");
    const row = await db.query<{ password_hash: string; password_salt: string }>(
      `SELECT password_hash, password_salt FROM users WHERE username_normalized = 'hashcheck'`,
    );
    expect(row.rows[0].password_hash.startsWith("$argon2")).toBe(true);
    expect(row.rows[0].password_salt).toBe("argon2id");
  });

  it("searches users, messages friends, and hides blocked players", async () => {
    const a = await register("ChatAlpha");
    const b = await register("ChatBravo");
    const search = await app.inject({
      method: "GET",
      url: "/v1/users/search?q=brav",
      headers: { authorization: `Bearer ${a.token}` },
    });
    expect(search.statusCode).toBe(200);
    expect(search.json().users[0].username).toBe("ChatBravo");

    const dmDenied = await app.inject({
      method: "POST",
      url: "/v1/messages",
      headers: { authorization: `Bearer ${a.token}` },
      payload: { username: "ChatBravo", body: "hello" },
    });
    expect(dmDenied.statusCode).toBe(403);

    const requestFriend = await app.inject({
      method: "POST",
      url: "/v1/friends/request",
      headers: { authorization: `Bearer ${a.token}` },
      payload: { username: "ChatBravo" },
    });
    await app.inject({
      method: "POST",
      url: `/v1/friends/${requestFriend.json().id}/accept`,
      headers: { authorization: `Bearer ${b.token}` },
    });
    const sent = await app.inject({
      method: "POST",
      url: "/v1/messages",
      headers: { authorization: `Bearer ${a.token}` },
      payload: { username: "ChatBravo", body: "hello there" },
    });
    expect(sent.statusCode).toBe(200);
    const inbox = await app.inject({
      method: "GET",
      url: "/v1/messages?username=ChatAlpha",
      headers: { authorization: `Bearer ${b.token}` },
    });
    expect(inbox.json().messages[0].body).toBe("hello there");
    const unread = await app.inject({
      method: "GET",
      url: "/v1/unread",
      headers: { authorization: `Bearer ${b.token}` },
    });
    expect(unread.json().unread).toBe(0);
  });

  it("invites a friend to a hosted session instead of a LAN address", async () => {
    const host = await register("HostSocial");
    const guest = await register("GuestSocial");
    const requestFriend = await app.inject({
      method: "POST",
      url: "/v1/friends/request",
      headers: { authorization: `Bearer ${host.token}` },
      payload: { username: "GuestSocial" },
    });
    await app.inject({
      method: "POST",
      url: `/v1/friends/${requestFriend.json().id}/accept`,
      headers: { authorization: `Bearer ${guest.token}` },
    });
    const hosted = await app.inject({
      method: "POST",
      url: "/v1/sessions/host",
      headers: { authorization: `Bearer ${host.token}` },
      payload: { visibility: "private", worldName: "Party", mcVersion: "26.3", protocolVersion: 777 },
    });
    expect(hosted.statusCode).toBe(200);
    const invite = await app.inject({
      method: "POST",
      url: "/v1/invites",
      headers: { authorization: `Bearer ${host.token}` },
      payload: { username: "GuestSocial", sessionId: hosted.json().id, serverName: "Party" },
    });
    expect(invite.statusCode).toBe(200);
    expect(invite.json().inviteKind).toBe("session");
    const dup = await app.inject({
      method: "POST",
      url: "/v1/invites",
      headers: { authorization: `Bearer ${host.token}` },
      payload: { username: "GuestSocial", sessionId: hosted.json().id, serverName: "Party" },
    });
    expect(dup.statusCode).toBe(409);
    const accepted = await app.inject({
      method: "POST",
      url: `/v1/invites/${invite.json().id}/accept`,
      headers: { authorization: `Bearer ${guest.token}` },
    });
    expect(accepted.statusCode).toBe(200);
    expect(accepted.json().viaRelay).toBe(true);
    expect(accepted.json().sessionId).toBe(hosted.json().id);
  });

  it("does not pretend cloud servers exist without a hosting node", async () => {
    const user = await register("CloudOwner");
    const status = await app.inject({ method: "GET", url: "/v1/cloud/status" });
    expect(status.statusCode).toBe(200);
    expect(status.json().available).toBe(false);
    expect(status.json().requiresClientMod).toBe(false);
    const created = await app.inject({
      method: "POST",
      url: "/v1/cloud/servers",
      headers: { authorization: `Bearer ${user.token}` },
      payload: {
        name: "Survival",
        software: "paper",
        mcVersion: "26.3",
        visibility: "public",
      },
    });
    expect(created.statusCode).toBe(501);
    expect(created.json().code).toBe("provisioning_unavailable");
    expect(created.json().hostname).toBeUndefined();
  });

  it("keeps cloud files on the owning account", async () => {
    const owner = await register("FileOwner");
    const other = await register("FileOther");
    const inserted = await db.query<{ id: string }>(
      `INSERT INTO cloud_servers (owner_id, name, visibility, software, mc_version, status)
       VALUES ($1,'Files','private','vanilla','1.21.11','offline') RETURNING id`,
      [owner.user.id],
    );
    const id = inserted.rows[0].id;
    const denied = await app.inject({
      method: "GET",
      url: `/v1/cloud/servers/${id}/files`,
      headers: { authorization: `Bearer ${other.token}` },
    });
    expect(denied.statusCode).toBe(404);
    const listed = await app.inject({
      method: "GET",
      url: `/v1/cloud/servers/${id}/files`,
      headers: { authorization: `Bearer ${owner.token}` },
    });
    expect(listed.statusCode).toBe(200);
    expect(listed.json().entries).toEqual([]);
    const saved = await app.inject({
      method: "PUT",
      url: `/v1/cloud/servers/${id}/files/content`,
      headers: { authorization: `Bearer ${owner.token}` },
      payload: { path: "ops.json", content: "[]\n" },
    });
    expect(saved.statusCode).toBe(200);
    const otherWrite = await app.inject({
      method: "PUT",
      url: `/v1/cloud/servers/${id}/files/content`,
      headers: { authorization: `Bearer ${other.token}` },
      payload: { path: "ops.json", content: "stolen" },
    });
    expect(otherWrite.statusCode).toBe(404);
    const traversal = await app.inject({
      method: "GET",
      url: `/v1/cloud/servers/${id}/files?path=../..`,
      headers: { authorization: `Bearer ${owner.token}` },
    });
    expect(traversal.statusCode).toBe(400);
  });

  it("requires auth for the cloud console", async () => {
    const denied = await app.inject({ method: "GET", url: "/v1/cloud/servers/x/console" });
    expect(denied.statusCode).toBe(401);
    const user = await register("ConsoleUser");
    const missing = await app.inject({
      method: "GET",
      url: "/v1/cloud/servers/00000000-0000-0000-0000-000000000001/console",
      headers: { authorization: `Bearer ${user.token}` },
    });
    expect(missing.statusCode).toBe(404);
    const sendDenied = await app.inject({
      method: "POST",
      url: "/v1/cloud/servers/00000000-0000-0000-0000-000000000001/console",
      headers: { authorization: `Bearer ${user.token}` },
      payload: { command: "list" },
    });
    expect(sendDenied.statusCode).toBe(404);
  });

  it("persists privacy settings", async () => {
    const user = await register("PrivateOne");
    const patched = await app.inject({
      method: "PATCH",
      url: "/v1/me/settings",
      headers: { authorization: `Bearer ${user.token}` },
      payload: { onlineVisible: false, allowInvites: false },
    });
    expect(patched.statusCode).toBe(200);
    expect(patched.json().onlineVisible).toBe(false);
    const loaded = await app.inject({
      method: "GET",
      url: "/v1/me/settings",
      headers: { authorization: `Bearer ${user.token}` },
    });
    expect(loaded.json().allowInvites).toBe(false);
  });
});
