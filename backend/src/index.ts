import { buildApp } from "./app.js";
import { randomToken } from "./crypto.js";
import { migrate, openDb, type Db } from "./db.js";
import { RelayAdmin } from "./relay.js";

const port = Number(process.env.PORT ?? 8787);
const host = process.env.HOST ?? "0.0.0.0";

async function relaySecret(db: Db): Promise<string> {
  const explicit = process.env.BLAZEHOST_RELAY_SECRET?.trim();
  if (explicit) {
    return explicit;
  }
  const existing = await db.query<{ value: string }>(`SELECT value FROM app_kv WHERE key = $1`, ["relay_secret"]);
  if (existing.rows[0]?.value) {
    return existing.rows[0].value;
  }
  const generated = randomToken();
  await db.query(
    `INSERT INTO app_kv (key, value) VALUES ($1,$2) ON CONFLICT (key) DO NOTHING`,
    ["relay_secret", generated],
  );
  const saved = await db.query<{ value: string }>(`SELECT value FROM app_kv WHERE key = $1`, ["relay_secret"]);
  return saved.rows[0]?.value ?? generated;
}

const db = await openDb(process.env.DATABASE_URL);
await migrate(db);

const relay = new RelayAdmin(
  process.env.BLAZEHOST_RELAY_ADMIN_URL ?? "http://127.0.0.1:8788",
  await relaySecret(db),
);

const app = await buildApp({
  db,
  relay,
  relayPublicHost: process.env.BLAZEHOST_RELAY_PUBLIC_HOST ?? "127.0.0.1",
});

await app.listen({ port, host });
console.log(`BlazeHost backend listening on ${host}:${port}`);
