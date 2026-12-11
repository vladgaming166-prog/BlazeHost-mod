import { createConnection, type Socket } from "node:net";

const TYPE_COMMAND = 2;
const TYPE_LOGIN = 3;

function encode(id: number, type: number, body: string): Buffer {
  const payload = Buffer.from(body, "utf8");
  const buf = Buffer.alloc(12 + payload.length + 2);
  buf.writeInt32LE(buf.length - 4, 0);
  buf.writeInt32LE(id, 4);
  buf.writeInt32LE(type, 8);
  payload.copy(buf, 12);
  return buf;
}

function readExact(socket: Socket, size: number, timeoutMs: number): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    let got = 0;
    const timer = setTimeout(() => {
      cleanup();
      reject(new Error("RCON timed out."));
    }, timeoutMs);
    const onData = (chunk: Buffer) => {
      chunks.push(chunk);
      got += chunk.length;
      if (got >= size) {
        cleanup();
        const all = Buffer.concat(chunks);
        resolve(all.subarray(0, size));
        if (all.length > size) {
          socket.unshift(all.subarray(size));
        }
      }
    };
    const onErr = (error: Error) => {
      cleanup();
      reject(error);
    };
    const cleanup = () => {
      clearTimeout(timer);
      socket.off("data", onData);
      socket.off("error", onErr);
    };
    socket.on("data", onData);
    socket.on("error", onErr);
  });
}

async function readPacket(socket: Socket, timeoutMs: number): Promise<{ id: number; type: number; body: string }> {
  const header = await readExact(socket, 4, timeoutMs);
  const length = header.readInt32LE(0);
  if (length < 10 || length > 1_000_000) {
    throw new Error("Invalid RCON packet.");
  }
  const data = await readExact(socket, length, timeoutMs);
  return {
    id: data.readInt32LE(0),
    type: data.readInt32LE(4),
    body: data.subarray(8, Math.max(8, length - 2)).toString("utf8"),
  };
}

export async function rconCommand(host: string, port: number, password: string, command: string, timeoutMs = 8000): Promise<string> {
  const socket = createConnection({ host, port });
  socket.setNoDelay(true);
  await new Promise<void>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error("Could not reach the server console.")), timeoutMs);
    socket.once("connect", () => {
      clearTimeout(timer);
      resolve();
    });
    socket.once("error", (error) => {
      clearTimeout(timer);
      reject(error);
    });
  });
  try {
    socket.write(encode(1, TYPE_LOGIN, password));
    const login = await readPacket(socket, timeoutMs);
    if (login.id !== 1) {
      throw new Error("Console login failed.");
    }
    const line = command.replace(/\r/g, " ").replace(/\n/g, " ").trim();
    if (!line) {
      return "";
    }
    socket.write(encode(2, TYPE_COMMAND, line.replace(/^\/+/, "")));
    const reply = await readPacket(socket, timeoutMs);
    return reply.body.trim();
  } finally {
    socket.end();
    socket.destroy();
  }
}

export async function rconReady(host: string, port: number, password: string): Promise<boolean> {
  try {
    await rconCommand(host, port, password, "help", 2500);
    return true;
  } catch {
    return false;
  }
}
