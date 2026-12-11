import { existsSync, mkdirSync, readdirSync, readFileSync, statSync, unlinkSync, writeFileSync } from "node:fs";
import { dirname, join, relative, resolve, sep } from "node:path";

const HIDDEN = new Set([".rcon", ".pid", ".tunnel"]);
const TEXT_EXT = new Set([
  ".properties", ".txt", ".json", ".yml", ".yaml", ".toml", ".cfg", ".conf",
  ".log", ".mcmeta", ".md", ".csv", ".whitelist", ".acl",
]);
const MAX_TEXT = 512 * 1024;

export type FileEntry = {
  name: string;
  path: string;
  dir: boolean;
  size: number;
};

export function resolveInside(root: string, requested: string): string {
  const cleaned = (requested || ".").replace(/\\/g, "/").replace(/^\/+/, "");
  if (cleaned.split("/").includes("..")) {
    throw Object.assign(new Error("That path is not allowed."), { statusCode: 400 });
  }
  const abs = resolve(root, cleaned === "" || cleaned === "." ? "." : cleaned);
  const rel = relative(resolve(root), abs);
  if (rel.startsWith("..") || rel.includes(`..${sep}`)) {
    throw Object.assign(new Error("That path is not allowed."), { statusCode: 400 });
  }
  const base = rel.split(/[\\/]/).pop() ?? "";
  if (HIDDEN.has(base)) {
    throw Object.assign(new Error("That file is not available."), { statusCode: 404 });
  }
  return abs;
}

export function listEntries(root: string, requested: string): FileEntry[] {
  const dir = resolveInside(root, requested);
  if (!existsSync(dir)) {
    return [];
  }
  if (!statSync(dir).isDirectory()) {
    throw Object.assign(new Error("Folder not found."), { statusCode: 404 });
  }
  return readdirSync(dir)
    .filter((name) => !HIDDEN.has(name) && name !== "." && name !== "..")
    .map((name) => {
      const full = join(dir, name);
      const stat = statSync(full);
      const rel = relative(root, full).replace(/\\/g, "/");
      return { name, path: rel || name, dir: stat.isDirectory(), size: stat.isDirectory() ? 0 : stat.size };
    })
    .sort((a, b) => Number(b.dir) - Number(a.dir) || a.name.localeCompare(b.name));
}

export function readTextFile(root: string, requested: string): { path: string; content: string } {
  const full = resolveInside(root, requested);
  if (!existsSync(full) || statSync(full).isDirectory()) {
    throw Object.assign(new Error("File not found."), { statusCode: 404 });
  }
  const stat = statSync(full);
  if (stat.size > MAX_TEXT) {
    throw Object.assign(new Error("That file is too large to edit here."), { statusCode: 413 });
  }
  const ext = extension(full);
  if (!TEXT_EXT.has(ext) && !full.endsWith("server.properties")) {
    throw Object.assign(new Error("Only text config and log files can be edited."), { statusCode: 415 });
  }
  return { path: relative(root, full).replace(/\\/g, "/"), content: readFileSync(full, "utf8") };
}

export function writeTextFile(root: string, requested: string, content: string): { path: string } {
  if (content.length > MAX_TEXT) {
    throw Object.assign(new Error("That file is too large to save."), { statusCode: 413 });
  }
  const full = resolveInside(root, requested);
  const ext = extension(full);
  if (!TEXT_EXT.has(ext) && !full.endsWith("server.properties")) {
    throw Object.assign(new Error("Only text config and log files can be saved."), { statusCode: 415 });
  }
  mkdirSync(dirname(full), { recursive: true });
  writeFileSync(full, content);
  return { path: relative(root, full).replace(/\\/g, "/") };
}

export function removeEntry(root: string, requested: string): void {
  const full = resolveInside(root, requested);
  if (!existsSync(full)) {
    throw Object.assign(new Error("Not found."), { statusCode: 404 });
  }
  const rel = relative(root, full).replace(/\\/g, "/");
  if (rel === "server.jar" || rel === "eula.txt") {
    throw Object.assign(new Error("That file cannot be deleted."), { statusCode: 400 });
  }
  if (statSync(full).isDirectory()) {
    throw Object.assign(new Error("Delete files one at a time; folders stay."), { statusCode: 400 });
  }
  unlinkSync(full);
}

export function makeFolder(root: string, requested: string): { path: string } {
  const full = resolveInside(root, requested);
  mkdirSync(full, { recursive: true });
  return { path: relative(root, full).replace(/\\/g, "/") };
}

function extension(path: string): string {
  const base = path.split(/[\\/]/).pop() ?? "";
  const dot = base.lastIndexOf(".");
  return dot >= 0 ? base.slice(dot).toLowerCase() : "";
}

export function parseProperties(text: string): Record<string, string> {
  const out: Record<string, string> = {};
  for (const line of text.split(/\r?\n/)) {
    if (!line || line.startsWith("#") || !line.includes("=")) {
      continue;
    }
    const idx = line.indexOf("=");
    out[line.slice(0, idx)] = line.slice(idx + 1);
  }
  return out;
}

export function stringifyProperties(values: Record<string, string>): string {
  return Object.entries(values).map(([key, value]) => `${key}=${value}`).join("\n") + "\n";
}

const HIDDEN_PROPS = new Set(["rcon.password", "management-server-secret"]);
const LOCKED_PROPS = new Set([
  "rcon.password", "enable-rcon", "rcon.port", "server-ip", "server-port", "query.port",
  "enable-query", "online-mode", "management-server-secret", "management-server-enabled",
]);

export function publicProperties(values: Record<string, string>): Record<string, string> {
  const out: Record<string, string> = {};
  for (const [key, value] of Object.entries(values)) {
    if (!HIDDEN_PROPS.has(key)) {
      out[key] = value;
    }
  }
  return out;
}

export function mergeProperties(current: Record<string, string>, patch: Record<string, string>): Record<string, string> {
  const next = { ...current };
  for (const [key, value] of Object.entries(patch)) {
    if (LOCKED_PROPS.has(key)) {
      continue;
    }
    if (!/^[a-z0-9._-]+$/i.test(key)) {
      continue;
    }
    next[key] = String(value).slice(0, 500);
  }
  return next;
}
