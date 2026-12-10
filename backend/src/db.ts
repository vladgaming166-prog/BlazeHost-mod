import { PGlite } from "@electric-sql/pglite";
import postgres, { type Sql } from "postgres";

/** Inlined so serverless hosts that bundle one file do not need to read SQL from disk. */
export const SCHEMA_SQL = `
CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username TEXT NOT NULL,
    username_normalized TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    password_salt TEXT NOT NULL,
    account_kind TEXT NOT NULL CHECK (account_kind IN ('offline', 'premium_linked')),
    minecraft_uuid TEXT,
    minecraft_name TEXT,
    premium_verified BOOLEAN NOT NULL DEFAULT FALSE,
    username_changed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE TABLE IF NOT EXISTS auth_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    revoked_at TIMESTAMPTZ
);
CREATE TABLE IF NOT EXISTS host_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    host_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    visibility TEXT NOT NULL CHECK (visibility IN ('private', 'public')),
    access_code_hash TEXT,
    world_name TEXT NOT NULL,
    mc_version TEXT NOT NULL,
    protocol_version INTEGER NOT NULL DEFAULT 0,
    max_players INTEGER NOT NULL DEFAULT 8,
    player_count INTEGER NOT NULL DEFAULT 0,
    friends_only BOOLEAN NOT NULL DEFAULT FALSE,
    allow_offline BOOLEAN NOT NULL DEFAULT TRUE,
    allow_premium BOOLEAN NOT NULL DEFAULT TRUE,
    chat_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    pvp_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    player_damage_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    relay_preference TEXT NOT NULL DEFAULT 'relay_fallback',
    relay_control_host TEXT,
    relay_control_port INTEGER,
    relay_public_host TEXT,
    relay_public_port INTEGER,
    host_relay_token_hash TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'starting',
    last_heartbeat_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    stopped_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX IF NOT EXISTS host_sessions_live_code
    ON host_sessions (access_code_hash)
    WHERE status IN ('starting', 'live') AND access_code_hash IS NOT NULL;
CREATE TABLE IF NOT EXISTS join_grants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES host_sessions(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    username TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE TABLE IF NOT EXISTS friendships (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    requester_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    addressee_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status TEXT NOT NULL CHECK (status IN ('pending', 'accepted', 'declined')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    responded_at TIMESTAMPTZ,
    UNIQUE (requester_id, addressee_id),
    CHECK (requester_id <> addressee_id)
);
CREATE TABLE IF NOT EXISTS blocks (
    blocker_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    blocked_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (blocker_id, blocked_id),
    CHECK (blocker_id <> blocked_id)
);
CREATE TABLE IF NOT EXISTS invites (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    from_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    to_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    server_address TEXT NOT NULL,
    server_port INTEGER NOT NULL,
    server_name TEXT,
    status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'accepted', 'declined', 'expired')),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE TABLE IF NOT EXISTS presence (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    status TEXT NOT NULL DEFAULT 'offline',
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    location TEXT,
    host_session_id UUID
);
`;

export type QueryResult<T> = { rows: T[] };

export interface Db {
  query<T = Record<string, unknown>>(sql: string, params?: unknown[]): Promise<QueryResult<T>>;
  close(): Promise<void>;
}

class PgliteDb implements Db {
  constructor(private readonly client: PGlite) {}

  async query<T>(sql: string, params: unknown[] = []): Promise<QueryResult<T>> {
    const result = await this.client.query<T>(sql, params);
    return { rows: result.rows as T[] };
  }

  async close(): Promise<void> {
    await this.client.close();
  }
}

class PostgresDb implements Db {
  constructor(private readonly sql: Sql) {}

  async query<T>(sqlText: string, params: unknown[] = []): Promise<QueryResult<T>> {
    const rows = (await this.sql.unsafe(sqlText, params as never[])) as unknown as T[];
    return { rows };
  }

  async close(): Promise<void> {
    await this.sql.end({ timeout: 2 });
  }
}

export async function openDb(databaseUrl?: string): Promise<Db> {
  const url = (databaseUrl ?? process.env.DATABASE_URL ?? "").trim();
  if (url.startsWith("postgres")) {
    try {
      const local = /localhost|127\.0\.0\.1/.test(url);
      const sql = postgres(url, {
        max: 5,
        idle_timeout: 20,
        connect_timeout: 8,
        ssl: local ? false : "require",
      });
      return new PostgresDb(sql);
    } catch {
      // Fall through to the embedded database so the status page still loads.
    }
  }
  const dataDir = process.env.PGLITE_DATA_DIR?.trim();
  const client = dataDir ? new PGlite(dataDir) : new PGlite();
  return new PgliteDb(client);
}

export async function migrate(db: Db): Promise<void> {
  const statements = SCHEMA_SQL.split(";")
    .map((part) => part.trim())
    .filter((part) => part.length > 0 && !part.startsWith("--"));
  for (const statement of statements) {
    await db.query(statement);
  }
}
