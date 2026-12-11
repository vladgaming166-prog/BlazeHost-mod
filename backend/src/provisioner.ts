import { spawn, type ChildProcessWithoutNullStreams, execFileSync } from "node:child_process";
import { createWriteStream, existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { createServer } from "node:net";
import { join } from "node:path";
import { pipeline } from "node:stream/promises";
import { Readable } from "node:stream";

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
  port: number;
  hostname: string;
  logs: string[];
  dir: string;
};

const running = new Map<string, Running>();
const dataRoot = () => process.env.BLAZEHOST_CLOUD_DATA_DIR?.trim() || join(process.cwd(), ".cloud-servers");

export function provisionerEnabled(): boolean {
  if (process.env.VITEST) {
    return false;
  }
  if (process.env.BLAZEHOST_CLOUD_NODE === "0") {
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
      : "Cloud servers need Java on the API host. Set BLAZEHOST_CLOUD_DATA_DIR and do not set BLAZEHOST_CLOUD_NODE=0.",
    plans: [
      { id: "starter", ramMb: 1024, cpuMillis: 1000, maxPlayers: 20, storageGb: 10 },
    ],
    vanillaJoin: true,
    requiresClientMod: false,
  };
}

export async function provisionServer(request: ProvisionRequest): Promise<ProvisionResult> {
  const dir = join(dataRoot(), request.id);
  mkdirSync(dir, { recursive: true });
  const jar = await downloadServerJar(dir, request.software, request.mcVersion);
  const port = await allocatePort();
  writeFileSync(join(dir, "eula.txt"), "eula=true\n");
  writeFileSync(
    join(dir, "server.properties"),
    [
      `motd=${request.motd ?? request.name}`,
      `server-port=${port}`,
      `max-players=${request.maxPlayers}`,
      "online-mode=false",
      "spawn-protection=0",
      "enable-status=true",
      "sync-chunk-writes=true",
      "white-list=false",
      "difficulty=normal",
      "view-distance=8",
      "simulation-distance=6",
    ].join("\n") + "\n",
  );
  const hostname = await startProcess(request.id, dir, jar, port, request.ramMb);
  return { hostname, port, software: jar.software, mcVersion: jar.version };
}

export async function startServer(id: string, software: string, mcVersion: string, ramMb: number): Promise<ProvisionResult> {
  const current = running.get(id);
  if (current && current.child.exitCode == null) {
    return { hostname: current.hostname, port: current.port, software, mcVersion };
  }
  const dir = join(dataRoot(), id);
  const jar = await downloadServerJar(dir, software, mcVersion);
  const props = existsSync(join(dir, "server.properties")) ? readFileSync(join(dir, "server.properties"), "utf8") : "";
  const existingPort = Number(/server-port=(\d+)/.exec(props)?.[1] ?? 0);
  const port = existingPort > 0 ? existingPort : await allocatePort();
  if (!existingPort) {
    writeFileSync(join(dir, "eula.txt"), "eula=true\n");
    writeFileSync(join(dir, "server.properties"), `server-port=${port}\nmax-players=20\nonline-mode=false\n`);
  }
  const hostname = await startProcess(id, dir, jar, port, ramMb);
  return { hostname, port, software: jar.software, mcVersion: jar.version };
}

export function stopServer(id: string): void {
  const current = running.get(id);
  if (!current) {
    return;
  }
  try {
    current.child.stdin.write("stop\n");
  } catch {
    current.child.kill("SIGTERM");
  }
  setTimeout(() => {
    if (current.child.exitCode == null) {
      current.child.kill("SIGKILL");
    }
  }, 8000);
}

export function sendCommand(id: string, command: string): boolean {
  const current = running.get(id);
  if (!current || current.child.exitCode != null) {
    return false;
  }
  const line = command.replace(/\r/g, " ").replace(/\n/g, " ").trim().replace(/^\/+/, "");
  if (!line) {
    return false;
  }
  current.logs.push("> " + line);
  current.child.stdin.write(line + "\n");
  return true;
}

export function consoleLines(id: string): string[] {
  const current = running.get(id);
  if (current) {
    return current.logs.slice(-200);
  }
  const logFile = join(dataRoot(), id, "logs", "latest.log");
  if (!existsSync(logFile)) {
    return [];
  }
  return readFileSync(logFile, "utf8").split(/\r?\n/).slice(-200);
}

export function isRunning(id: string): boolean {
  const current = running.get(id);
  return Boolean(current && current.child.exitCode == null);
}

async function startProcess(
  id: string,
  dir: string,
  jar: { path: string; software: string; version: string },
  port: number,
  ramMb: number,
): Promise<string> {
  if (running.size >= 4) {
    throw new Error("This host already has 4 Minecraft processes running.");
  }
  const ram = Math.max(512, Math.min(1024, ramMb || 1024));
  const child = spawn("java", [`-Xms${ram}M`, `-Xmx${ram}M`, "-jar", jar.path, "nogui"], {
    cwd: dir,
    stdio: ["pipe", "pipe", "pipe"],
  });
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
      running.delete(id);
    }
  });
  const hostname = await publishAddress(port);
  running.set(id, { child, port, hostname, logs, dir });
  return hostname;
}

async function publishAddress(port: number): Promise<string> {
  const explicit = process.env.BLAZEHOST_CLOUD_PUBLIC_HOST?.trim();
  if (explicit) {
    return `${explicit}:${port}`;
  }
  const tunneled = await tryBore(port);
  if (tunneled) {
    return tunneled;
  }
  try {
    const ip = (await fetch("https://api.ipify.org", { signal: AbortSignal.timeout(4000) })).text();
    const host = (await ip).trim();
    if (host) {
      return `${host}:${port}`;
    }
  } catch {
    /* fall through */
  }
  return `127.0.0.1:${port}`;
}

async function tryBore(port: number): Promise<string | null> {
  const bin = await ensureBore();
  if (!bin) {
    return null;
  }
  return new Promise((resolve) => {
    const child = spawn(bin, ["local", String(port), "--to", "bore.pub"], { stdio: ["ignore", "pipe", "pipe"] });
    const timer = setTimeout(() => {
      child.kill();
      resolve(null);
    }, 12000);
    const onData = (chunk: Buffer) => {
      const text = chunk.toString("utf8");
      const match = text.match(/bore\.pub:(\d+)/) || text.match(/listening at ([^\s]+)/i);
      if (match) {
        clearTimeout(timer);
        const value = match[1].includes("bore.pub") ? match[1] : `bore.pub:${match[1]}`;
        resolve(value.replace(/^https?:\/\//, ""));
      }
    };
    child.stdout.on("data", onData);
    child.stderr.on("data", onData);
    child.on("error", () => {
      clearTimeout(timer);
      resolve(null);
    });
  });
}

async function ensureBore(): Promise<string | null> {
  const local = join(dataRoot(), "bin", "bore");
  if (existsSync(local)) {
    return local;
  }
  try {
    mkdirSync(join(dataRoot(), "bin"), { recursive: true });
    const url = "https://github.com/ekzhang/bore/releases/download/v0.5.2/bore-v0.5.2-x86_64-unknown-linux-musl.tar.gz";
    const response = await fetch(url);
    if (!response.ok) {
      return null;
    }
    const tarPath = join(dataRoot(), "bin", "bore.tgz");
    await pipeline(Readable.fromWeb(response.body as never), createWriteStream(tarPath));
    execFileSync("tar", ["-xzf", tarPath, "-C", join(dataRoot(), "bin")], { timeout: 15000 });
    if (existsSync(local)) {
      execFileSync("chmod", ["+x", local]);
      return local;
    }
  } catch {
    return null;
  }
  return existsSync(local) ? local : null;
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
    server.listen(0, "0.0.0.0", () => {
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
