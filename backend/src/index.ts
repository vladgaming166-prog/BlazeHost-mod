import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { buildApp } from "./app.js";
import { randomToken } from "./crypto.js";
import { migrate, openDb } from "./db.js";
import { RelayAdmin } from "./relay.js";

const port = Number(process.env.PORT ?? 8787);
const host = process.env.HOST ?? "0.0.0.0";

function relaySecret(): string {
  const explicit = process.env.BLAZEHOST_RELAY_SECRET?.trim();
  if (explicit) {
    return explicit;
  }
  const databaseUrl = process.env.DATABASE_URL?.trim();
  if (databaseUrl) {
    return createHash("sha256").update("blazehost-relay-admin:" + databaseUrl).digest("hex");
  }
  const file = join(process.env.PGLITE_DATA_DIR?.trim() || join(process.cwd(), ".pglite-data"), "relay.secret");
  try {
    if (existsSync(file)) {
      const saved = readFileSync(file, "utf8").trim();
      if (saved) {
        return saved;
      }
    }
    mkdirSync(dirname(file), { recursive: true });
    const generated = randomToken();
    writeFileSync(file, generated, { mode: 0o600 });
    return generated;
  } catch {
    throw new Error("Set BLAZEHOST_RELAY_SECRET to a stable value before starting the API.");
  }
}

const db = await openDb(process.env.DATABASE_URL);
await migrate(db);

const relay = new RelayAdmin(
  process.env.BLAZEHOST_RELAY_ADMIN_URL ?? "http://127.0.0.1:8788",
  relaySecret(),
);

const app = await buildApp({
  db,
  relay,
  relayPublicHost: process.env.BLAZEHOST_RELAY_PUBLIC_HOST ?? "127.0.0.1",
});

await app.listen({ port, host });
console.log(`BlazeHost backend listening on ${host}:${port}`);
