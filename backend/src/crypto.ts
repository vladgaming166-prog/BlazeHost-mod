import { randomBytes, scrypt as scryptCb, timingSafeEqual, createHash } from "node:crypto";
import { promisify } from "node:util";

const scrypt = promisify(scryptCb);

export async function hashPassword(password: string): Promise<{ hash: string; salt: string }> {
  try {
    const { argon2id } = await import("hash-wasm");
    const salt = randomBytes(16);
    const encoded = await argon2id({
      password,
      salt,
      parallelism: 1,
      iterations: 3,
      memorySize: 19456,
      hashLength: 32,
      outputType: "encoded",
    });
    return { hash: encoded, salt: "argon2id" };
  } catch {
    const salt = randomBytes(16).toString("hex");
    const derived = (await scrypt(password, salt, 64)) as Buffer;
    return { hash: `scrypt$${derived.toString("hex")}`, salt };
  }
}

export async function verifyPassword(password: string, hash: string, salt: string): Promise<boolean> {
  if (hash.startsWith("$argon2")) {
    const { argon2Verify } = await import("hash-wasm");
    try {
      return await argon2Verify({ password, hash });
    } catch {
      return false;
    }
  }
  const raw = hash.startsWith("scrypt$") ? hash.slice("scrypt$".length) : hash;
  const derived = (await scrypt(password, salt, 64)) as Buffer;
  const expected = Buffer.from(raw, "hex");
  if (derived.length !== expected.length) {
    return false;
  }
  return timingSafeEqual(derived, expected);
}

export function randomToken(bytes = 32): string {
  return randomBytes(bytes).toString("hex");
}

export function sha256(value: string): string {
  return createHash("sha256").update(value, "utf8").digest("hex");
}

export function generateAccessCode(): string {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const bytes = randomBytes(6);
  let out = "";
  for (let i = 0; i < 6; i++) {
    out += alphabet[bytes[i] % alphabet.length];
  }
  return out;
}

export function normalizeUsername(username: string): string {
  return username.trim().toLowerCase();
}

export function validateUsername(username: string): string | null {
  const trimmed = username.trim();
  if (!/^[A-Za-z][A-Za-z0-9_]{2,15}$/.test(trimmed)) {
    return "Username must start with a letter and use only letters, numbers and underscores (3-16).";
  }
  const reserved = new Set([
    "admin", "administrator", "blazehost", "minecraft", "mojang", "notch",
    "server", "owner", "system", "root", "null", "undefined", "console",
    "rcon", "host", "official", "support", "moderator", "staff",
  ]);
  if (reserved.has(trimmed.toLowerCase())) {
    return "That username is reserved.";
  }
  return null;
}
