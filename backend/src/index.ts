import type { IncomingMessage, ServerResponse } from "node:http";
import { pathToFileURL } from "node:url";
import Fastify, { type FastifyInstance } from "fastify";
import { buildApp } from "./app.js";
import { randomToken } from "./crypto.js";
import { migrate, openDb } from "./db.js";
import { LANDING_HTML } from "./landing.js";
import { RelayAdmin } from "./relay.js";

const port = Number(process.env.PORT ?? 8787);
const host = process.env.HOST ?? "0.0.0.0";

function isFunctionRuntime(): boolean {
  return Boolean(
    process.env.VERCEL ||
      process.env.NOW_REGION ||
      process.env.AWS_LAMBDA_FUNCTION_NAME ||
      process.env.FUNCTION_TARGET ||
      process.env.K_SERVICE,
  );
}

function isDirectRun(): boolean {
  const entry = process.argv[1];
  if (!entry) {
    return false;
  }
  const normalized = entry.replaceAll("\\", "/");
  if (
    normalized.endsWith("src/index.ts") ||
    normalized.endsWith("src/index.js") ||
    normalized.endsWith("dist/index.js")
  ) {
    return true;
  }
  try {
    return import.meta.url === pathToFileURL(entry).href;
  } catch {
    return false;
  }
}

async function buildFullApp(): Promise<FastifyInstance> {
  let db = await openDb(process.env.DATABASE_URL);
  try {
    await migrate(db);
  } catch {
    db = await openDb("");
    await migrate(db);
  }
  const relay = new RelayAdmin(
    process.env.BLAZEHOST_RELAY_ADMIN_URL ?? "http://127.0.0.1:8788",
    process.env.BLAZEHOST_RELAY_SECRET || randomToken(),
  );
  return buildApp({
    db,
    relay,
    relayPublicHost: process.env.BLAZEHOST_RELAY_PUBLIC_HOST ?? "127.0.0.1",
    enableWebsocket: !isFunctionRuntime(),
  });
}

async function buildStatusApp(): Promise<FastifyInstance> {
  const app = Fastify({ logger: false, trustProxy: true });
  app.get("/", async (_request, reply) => {
    reply.type("text/html; charset=utf-8").send(LANDING_HTML);
  });
  app.get("/health", async () => ({ ok: true, service: "blazehost-backend" }));
  return app;
}

let appPromise: Promise<FastifyInstance> | undefined;

export async function getApp(): Promise<FastifyInstance> {
  if (!appPromise) {
    appPromise = buildFullApp().catch(() => buildStatusApp());
  }
  return appPromise;
}

export default async function handler(req: IncomingMessage, res: ServerResponse): Promise<void> {
  try {
    const app = await getApp();
    await app.ready();
    app.server.emit("request", req, res);
  } catch {
    if (!res.headersSent) {
      res.statusCode = 200;
      res.setHeader("content-type", "text/html; charset=utf-8");
      res.end(LANDING_HTML);
    }
  }
}

const shouldListen =
  !isFunctionRuntime() &&
  (isDirectRun() || process.env.npm_lifecycle_event === "start" || process.env.npm_lifecycle_event === "dev");

void (async () => {
  if (!shouldListen) {
    return;
  }
  try {
    const app = await getApp();
    await app.listen({ port, host });
    console.log(`BlazeHost backend listening on ${host}:${port}`);
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    console.error(`Could not bind HTTP port (${message}); using the request handler export instead.`);
  }
})();
