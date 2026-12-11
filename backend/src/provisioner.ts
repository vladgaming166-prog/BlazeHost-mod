import { spawn, type ChildProcessWithoutNullStreams, execFileSync } from "node:child_process";
import { createWriteStream, existsSync, mkdirSync, readFileSync, statSync, unlinkSync, writeFileSync } from "node:fs";
import { createServer } from "node:net";
import { join } from "node:path";
import { pipeline } from "node:stream/promises";
import { Readable } from "node:stream";
import { randomToken } from "./crypto.js";
import { parseProperties, stringifyProperties } from "./files.js";
import { rconCommand, rconReady } from "./rcon.js";

export type ProvisionRequest = {
  id: string;
  name: string;
  software: string;
  mcVersion: string;
  maxPlayers: number;
  ramMb: number;
  motd?: string;
};

export type ProvisionResult = {
  hostname: string;
  port: number;
  software: string;
  mcVersion: string;
};

type Running = {
  child: ChildProcessWithoutNullStreams;
  tunnel?: ChildProcessWithoutNullStreams;
  port: number;
  rconPort: number;
  rconPassword: string;
  hostname: string;
  logs: string[];
  dir: string;
};

const running = new Map<string, Running>();
const dataRoot = () => process.env.BLAZEHOST_CLOUD_DATA_DIR?.trim() || join(process.cwd(), ".cloud-servers");

export function serverDir(id: string): string {
  return join(dataRoot(), id);
}

export function provisionerEnabled(): boolean {
  if (process.env.VITEST) {
    return false;
  }
  if (process.env.CURSOR_APP_ID) {
    return false;
  }
  if (process.env.BLAZEHOST_CLOUD_NODE !== "1") {
    return false;
  }
  try {
    execFileSync("java", ["-version"], { stdio: "ignore", timeout: 4000 });
    return true;
  } catch {
    return false;
  }
}

export function cloudRuntimeStatus() {
  const enabled = provisionerEnabled();
  return {
    available: enabled,
    nodeConfigured: enabled,
    dockerAvailable: false,
    processProvisioner: enabled,
    hostnameDomain: process.env.BLAZEHOST_CLOUD_DOMAIN ?? "direct",
    error: enabled
      ? null
      : "Dedicated Java hosting is off on this API. Set BLAZEHOST_CLOUD_NODE=1 only on a host you intend to run Minecraft processes.",
    plans: [
      { id: "starter", ramMb: 1024, cpuMillis: 1000, maxPlayers: 20, storageGb: 10 },
    ],
    vanillaJoin: true,
    requiresClientMod: false,
  };
}

export async function provisionServer(request: ProvisionRequest): Promise<ProvisionResult> {
  const dir = serverDir(request.id);
  mkdirSync(dir, { recursive: true });
  const jar = await downloadServerJar(dir, request.software, request.mcVersion);
  const port = await allocatePort();
  const rconPort = await allocatePort();
  const rconPassword = randomToken(12);
  writeFileSync(join(dir, "eula.txt"), "eula=true\n");
  writeRuntimeProperties(dir, request, port, rconPort, rconPassword);
  const hostname = await startProcess(request.id, dir, jar, port, rconPort, rconPassword, request.ramMb);
  return { hostname, port, software: jar.software, mcVersion: jar.version };
}

export async function startServer(id: string, software: string, mcVersion: string, ramMb: number): Promise<ProvisionResult> {
  const current = running.get(id);
  if (current && current.child.exitCode == null) {
    return { hostname: current.hostname, port: current.port, software, mcVersion };
  }
  const dir = serverDir(id);
  mkdirSync(dir, { recursive: true });
  const jar = await downloadServerJar(dir, software, mcVersion);
  const existing = existsSync(join(dir, "server.properties")) ? parseProperties(readFileSync(join(dir, "server.properties"), "utf8")) : {};
  const port = Number(existing["server-port"]) > 0 ? Number(existing["server-port"]) : await allocatePort();
  const rconPort = Number(existing["rcon.port"]) > 0 ? Number(existing["rcon.port"]) : await allocatePort();
  const rconPassword = readRconPassword(dir) || existing["rcon.password"] || randomToken(12);
  writeRuntimeProperties(dir, {
    id,
    name: existing.motd || "World",
    software,
    mcVersion,
    maxPlayers: Number(existing["max-players"] || 20),
    ramMb,
    motd: existing.motd,
  }, port, rconPort, rconPassword);
  const hostname = await startProcess(id, dir, jar, port, rconPort, rconPassword, ramMb);
  return { hostname, port, software: jar.software, mcVersion: jar.version };
}

export function stopServer(id: string): void {
  const current = running.get(id);
  const dir = serverDir(id);
  const creds = current ? { port: current.rconPort, password: current.rconPassword } : rconCreds(dir);
  if (creds) {
    void rconCommand("127.0.0.1", creds.port, creds.password, "stop").catch(() => undefined);
  }
  if (current) {
    setTimeout(() => {
      if (current.child.exitCode == null) {
        current.child.kill("SIGKILL");
      }
      current.tunnel?.kill("SIGKILL");
    }, 8000);
  } else {
    killPidFile(dir);
  }
}

export async function sendCommand(id: string, command: string): Promise<boolean> {
  const line = command.replace(/\r/g, " ").replace(/\n/g, " ").trim();
  if (!line) {
    return false;
  }
  const current = running.get(id);
  const creds = current ? { port: current.rconPort, password: current.rconPassword } : rconCreds(serverDir(id));
  if (creds) {
    try {
      const reply = await rconCommand("127.0.0.1", creds.port, creds.password, line);
      current?.logs.push("> " + line);
      if (reply) {
        for (const part of reply.split(/\r?\n/)) {
          if (part.trim()) {
            current?.logs.push(part);
          }
        }
      }
      return true;
    } catch {
      /* fall through to stdin */
    }
  }
  if (!current || current.child.exitCode != null) {
    return false;
  }
  current.logs.push("> " + line);
  current.child.stdin.write(line + "\n");
  return true;
}

export function consoleLines(id: string): string[] {
  const logFile = join(serverDir(id), "logs", "latest.log");
  const fromFile = existsSync(logFile)
    ? readFileSync(logFile, "utf8").split(/\r?\n/).filter((line) => line.trim())
    : [];
  const fromMem = running.get(id)?.logs ?? [];
  const extra = fromMem.filter((line) => line.startsWith("> ") && !fromFile.includes(line));
  return [...fromFile, ...extra].slice(-400);
}

export async function isRunning(id: string): Promise<boolean> {
  const current = running.get(id);
  if (current && current.child.exitCode == null) {
    return true;
  }
  const creds = rconCreds(serverDir(id));
  if (creds && await rconReady("127.0.0.1", creds.port, creds.password)) {
    return true;
  }
  return pidAlive(serverDir(id));
}

export async function listPlayers(id: string): Promise<string[]> {
  const current = running.get(id);
  const creds = current ? { port: current.rconPort, password: current.rconPassword } : rconCreds(serverDir(id));
  if (!creds) {
    return playersFromCache(serverDir(id));
  }
  try {
    const reply = await rconCommand("127.0.0.1", creds.port, creds.password, "list");
    const names = reply.split(":").slice(1).join(":").split(/,|\n/).map((part) => part.trim()).filter(Boolean);
    return names.length ? names : playersFromCache(serverDir(id));
  } catch {
    return playersFromCache(serverDir(id));
  }
}

export function createBackupArchive(id: string): { path: string; fileName: string; size: number } {
  const dir = serverDir(id);
  if (!existsSync(dir)) {
    throw Object.assign(new Error("Server files not found."), { statusCode: 404 });
  }
  const backups = join(dir, "backups");
  mkdirSync(backups, { recursive: true });
  const fileName = `world-${new Date().toISOString().replace(/[:.]/g, "-")}.tgz`;
  const path = join(backups, fileName);
  const entries = ["world", "server.properties", "ops.json", "whitelist.json", "banned-players.json", "banned-ips.json"]
    .filter((name) => existsSync(join(dir, name)));
  if (!entries.length) {
    throw Object.assign(new Error("Nothing to back up yet."), { statusCode: 400 });
  }
  execFileSync("tar", ["-czf", path, ...entries], { cwd: dir, timeout: 30_000 });
  const size = statSync(path).size;
  if (size > 80 * 1024 * 1024) {
    unlinkSync(path);
    throw Object.assign(new Error("Backup is too large."), { statusCode: 413 });
  }
  return { path, fileName, size };
}

async function startProcess(
  id: string,
  dir: string,
  jar: { path: string; software: string; version: string },
  port: number,
  rconPort: number,
  rconPassword: string,
  ramMb: number,
): Promise<string> {
  if (running.size >= 2) {
    throw new Error("This host already has 2 Minecraft processes running.");
  }
  const ram = Math.max(512, Math.min(1024, ramMb || 1024));
  const child = spawn("java", [
    `-Xms${ram}M`,
    `-Xmx${ram}M`,
    "-Dterminal.jline=false",
    "-Dterminal.ansi=false",
    "-jar",
    jar.path,
    "nogui",
  ], {
    cwd: dir,
    stdio: ["pipe", "pipe", "pipe"],
  });
  writeFileSync(join(dir, ".pid"), String(child.pid ?? ""), { mode: 0o600 });
  writeFileSync(join(dir, ".rcon"), `${rconPort}\n${rconPassword}\n`, { mode: 0o600 });
  const logs: string[] = [];
  const push = (chunk: Buffer) => {
    const text = chunk.toString("utf8");
    for (const line of text.split(/\r?\n/)) {
      if (line.trim()) {
        logs.push(line);
        if (logs.length > 400) {
          logs.shift();
        }
      }
    }
  };
  child.stdout.on("data", push);
  child.stderr.on("data", push);
  child.on("exit", () => {
    const current = running.get(id);
    if (current?.child === child) {
      current.tunnel?.kill("SIGKILL");
      running.delete(id);
    }
  });
  await waitUntilReady(dir, child, logs);
  const tunnel = await openTunnel(port);
  const hostname = tunnel.address;
  writeFileSync(join(dir, ".tunnel"), hostname, { mode: 0o600 });
  running.set(id, { child, tunnel: tunnel.child, port, rconPort, rconPassword, hostname, logs, dir });
  return hostname;
}

function writeRuntimeProperties(
  dir: string,
  request: ProvisionRequest,
  port: number,
  rconPort: number,
  rconPassword: string,
): void {
  const path = join(dir, "server.properties");
  const current = existsSync(path) ? parseProperties(readFileSync(path, "utf8")) : {};
  const next = {
    ...current,
    motd: request.motd ?? request.name,
    "server-port": String(port),
    "max-players": String(request.maxPlayers),
    "online-mode": "false",
    "spawn-protection": current["spawn-protection"] ?? "0",
    "enable-status": "true",
    "enable-query": "true",
    "query.port": String(port),
    "white-list": current["white-list"] ?? "false",
    difficulty: current.difficulty ?? "normal",
    "view-distance": current["view-distance"] ?? "8",
    "simulation-distance": current["simulation-distance"] ?? "6",
    "server-ip": "127.0.0.1",
    "enable-rcon": "true",
    "rcon.port": String(rconPort),
    "rcon.password": rconPassword,
    "broadcast-rcon-to-ops": "false",
    "pause-when-empty-seconds": "0",
  };
  writeFileSync(path, stringifyProperties(next));
}

function waitUntilReady(dir: string, child: ChildProcessWithoutNullStreams, logs: string[]): Promise<void> {
  const started = Date.now();
  return new Promise((resolve, reject) => {
    let settled = false;
    const finish = (error?: Error) => {
      if (settled) {
        return;
      }
      settled = true;
      clearInterval(timer);
      if (error) {
        reject(error);
      } else {
        resolve();
      }
    };
    const timer = setInterval(() => {
      if (child.exitCode != null) {
        finish(new Error(logs.slice(-8).join(" ") || "Minecraft exited before it was ready."));
        return;
      }
      const logFile = join(dir, "logs", "latest.log");
      const text = `${logs.join("\n")}\n${existsSync(logFile) ? readFileSync(logFile, "utf8") : ""}`;
      if (/Done \(/i.test(text) || /For help, type "help"/i.test(text)) {
        finish();
        return;
      }
      if (Date.now() - started > 180_000) {
        finish(new Error("Timed out waiting for Minecraft to finish starting."));
      }
    }, 500);
  });
}

async function openTunnel(port: number): Promise<{ address: string; child?: ChildProcessWithoutNullStreams }> {
  const bin = ensureBore();
  if (!bin) {
    return { address: `127.0.0.1:${port}` };
  }
  const child = spawn(bin, ["local", String(port), "--to", "bore.pub"], { stdio: ["ignore", "pipe", "pipe"] }) as ChildProcessWithoutNullStreams;
  const address = await new Promise<string | null>((resolve) => {
    const timer = setTimeout(() => resolve(null), 14000);
    const onData = (chunk: Buffer) => {
      const text = chunk.toString("utf8");
      const match = text.match(/listening at ([^\s]+)/i);
      if (match) {
        clearTimeout(timer);
        resolve(match[1].replace(/^https?:\/\//, ""));
      }
    };
    child.stdout.on("data", onData);
    child.stderr.on("data", onData);
    child.on("error", () => {
      clearTimeout(timer);
      resolve(null);
    });
    child.on("exit", () => {
      clearTimeout(timer);
      resolve(null);
    });
  });
  if (!address) {
    child.kill();
    return { address: `127.0.0.1:${port}` };
  }
  return { address, child };
}

function ensureBore(): string | null {
  const local = join(dataRoot(), "bin", "bore");
  if (existsSync(local)) {
    return local;
  }
  try {
    mkdirSync(join(dataRoot(), "bin"), { recursive: true });
    const url = "https://github.com/ekzhang/bore/releases/download/v0.5.2/bore-v0.5.2-x86_64-unknown-linux-musl.tar.gz";
    const tarPath = join(dataRoot(), "bin", "bore.tgz");
    if (!existsSync(tarPath)) {
      const response = execFileSync("curl", ["-fsSL", url, "-o", tarPath], { timeout: 20000 });
      void response;
    }
    if (!existsSync(local) && existsSync(tarPath)) {
      execFileSync("tar", ["-xzf", tarPath, "-C", join(dataRoot(), "bin")], { timeout: 15000 });
      if (existsSync(local)) {
        execFileSync("chmod", ["+x", local]);
      }
    }
  } catch {
    return existsSync(local) ? local : null;
  }
  return existsSync(local) ? local : null;
}

function rconCreds(dir: string): { port: number; password: string } | null {
  const file = join(dir, ".rcon");
  if (!existsSync(file)) {
    const props = existsSync(join(dir, "server.properties")) ? parseProperties(readFileSync(join(dir, "server.properties"), "utf8")) : {};
    if (props["rcon.port"] && props["rcon.password"]) {
      return { port: Number(props["rcon.port"]), password: props["rcon.password"] };
    }
    return null;
  }
  const [port, password] = readFileSync(file, "utf8").trim().split("\n");
  if (!port || !password) {
    return null;
  }
  return { port: Number(port), password };
}

function readRconPassword(dir: string): string {
  return rconCreds(dir)?.password ?? "";
}

function pidAlive(dir: string): boolean {
  const file = join(dir, ".pid");
  if (!existsSync(file)) {
    return false;
  }
  const pid = Number(readFileSync(file, "utf8").trim());
  if (!pid) {
    return false;
  }
  try {
    process.kill(pid, 0);
    return true;
  } catch {
    return false;
  }
}

function killPidFile(dir: string): void {
  const file = join(dir, ".pid");
  if (!existsSync(file)) {
    return;
  }
  const pid = Number(readFileSync(file, "utf8").trim());
  if (pid) {
    try {
      process.kill(pid, "SIGTERM");
    } catch {
      /* already gone */
    }
  }
}

function playersFromCache(dir: string): string[] {
  const file = join(dir, "usercache.json");
  if (!existsSync(file)) {
    return [];
  }
  try {
    const rows = JSON.parse(readFileSync(file, "utf8")) as { name?: string }[];
    return rows.map((row) => row.name).filter((name): name is string => Boolean(name)).slice(-40);
  } catch {
    return [];
  }
}

async function downloadServerJar(
  dir: string,
  software: string,
  version: string,
): Promise<{ path: string; software: string; version: string }> {
  mkdirSync(dir, { recursive: true });
  const wanted = software === "paper" ? "paper" : "vanilla";
  if (wanted === "paper") {
    const paper = await paperJar(version);
    if (paper) {
      const path = join(dir, "server.jar");
      await saveUrl(paper.url, path);
      return { path, software: "paper", version: paper.version };
    }
  }
  const vanilla = await vanillaJar(version);
  const path = join(dir, "server.jar");
  await saveUrl(vanilla.url, path);
  return { path, software: "vanilla", version: vanilla.version };
}

async function paperJar(version: string): Promise<{ url: string; version: string } | null> {
  try {
    const versions = await (await fetch("https://api.papermc.io/v2/projects/paper")).json() as { versions?: string[] };
    const list = versions.versions ?? [];
    if (!list.includes(version)) {
      return null;
    }
    const resolved = version;
    const builds = await (await fetch(`https://api.papermc.io/v2/projects/paper/versions/${resolved}/builds`)).json() as {
      builds?: { build: number; downloads: { application: { name: string } } }[];
    };
    const latest = builds.builds?.[builds.builds.length - 1];
    if (!latest) {
      return null;
    }
    return {
      version: resolved,
      url: `https://api.papermc.io/v2/projects/paper/versions/${resolved}/builds/${latest.build}/downloads/${latest.downloads.application.name}`,
    };
  } catch {
    return null;
  }
}

async function vanillaJar(version: string): Promise<{ url: string; version: string }> {
  const manifest = await (await fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")).json() as {
    versions: { id: string; url: string }[];
  };
  const entry = manifest.versions.find((row) => row.id === version) ?? manifest.versions.find((row) => row.id.startsWith(version)) ?? manifest.versions[0];
  const meta = await (await fetch(entry.url)).json() as { downloads?: { server?: { url: string } } };
  const url = meta.downloads?.server?.url;
  if (!url) {
    throw new Error(`No vanilla server jar for Minecraft ${version}.`);
  }
  return { url, version: entry.id };
}

async function saveUrl(url: string, path: string): Promise<void> {
  if (existsSync(path)) {
    return;
  }
  const response = await fetch(url);
  if (!response.ok || !response.body) {
    throw new Error(`Could not download server jar (${response.status}).`);
  }
  await pipeline(Readable.fromWeb(response.body as never), createWriteStream(path));
}

function allocatePort(): Promise<number> {
  return new Promise((resolve, reject) => {
    const server = createServer();
    server.listen(0, "127.0.0.1", () => {
      const address = server.address();
      const port = typeof address === "object" && address ? address.port : 0;
      server.close((error) => {
        if (error) {
          reject(error);
        } else {
          resolve(port);
        }
      });
    });
    server.on("error", reject);
  });
}
