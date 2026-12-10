import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { PGlite } from "@electric-sql/pglite";
import postgres, { type Sql } from "postgres";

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
    const local = /localhost|127\.0\.0\.1/.test(url);
    const sql = postgres(url, {
      max: 5,
      idle_timeout: 20,
      ssl: local ? false : "require",
    });
    return new PostgresDb(sql);
  }
  const client = new PGlite();
  return new PgliteDb(client);
}

export async function migrate(db: Db): Promise<void> {
  const here = dirname(fileURLToPath(import.meta.url));
  const sql = readFileSync(join(here, "../migrations/001_init.sql"), "utf8");
  const cleaned = sql.replace("CREATE EXTENSION IF NOT EXISTS pgcrypto;", "");
  const statements = cleaned
    .split(";")
    .map((part) => part.trim())
    .filter((part) => part.length > 0 && !part.startsWith("--"));
  for (const statement of statements) {
    await db.query(statement);
  }
}
