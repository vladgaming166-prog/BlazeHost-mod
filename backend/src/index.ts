import { buildApp } from "./app.js";
import { randomToken } from "./crypto.js";
import { migrate, openDb } from "./db.js";
import { RelayAdmin } from "./relay.js";

const port = Number(process.env.PORT ?? 8787);
const host = process.env.HOST ?? "0.0.0.0";

const db = await openDb(process.env.DATABASE_URL);
await migrate(db);

const relay = new RelayAdmin(
  process.env.BLAZEHOST_RELAY_ADMIN_URL ?? "http://127.0.0.1:8788",
  process.env.BLAZEHOST_RELAY_SECRET || randomToken(),
);

const app = await buildApp({
  db,
  relay,
  relayPublicHost: process.env.BLAZEHOST_RELAY_PUBLIC_HOST ?? "127.0.0.1",
});

await app.listen({ port, host });
console.log(`BlazeHost backend listening on ${host}:${port}`);
