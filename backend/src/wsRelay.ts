import { randomBytes } from "node:crypto";
import type { RawData, WebSocket } from "ws";

const HOST_WAIT_MS = 20_000;
const DATA_WAIT_MS = 30_000;

interface BufferedMessage {
  data: Buffer;
  isBinary: boolean;
}

interface WaitingGuest {
  socket: WebSocket;
  buffered: BufferedMessage[];
  onMessage: (data: RawData, isBinary: boolean) => void;
}

interface HostSlot {
  token: string;
  socket: WebSocket | null;
  waiting: Map<string, WaitingGuest>;
  pending: WaitingGuest[];
}

function toBuffer(data: RawData): Buffer {
  if (Buffer.isBuffer(data)) {
    return data;
  }
  if (Array.isArray(data)) {
    return Buffer.concat(data);
  }
  return Buffer.from(data);
}

function sendPayload(socket: WebSocket, data: Buffer, isBinary: boolean): void {
  if (socket.readyState === socket.OPEN) {
    socket.send(data, { binary: isBinary });
  }
}

function pipe(a: WebSocket, b: WebSocket): void {
  const forward = (from: WebSocket, to: WebSocket) => {
    from.on("message", (data, isBinary) => {
      sendPayload(to, toBuffer(data), isBinary);
    });
    from.on("close", () => {
      try {
        to.close();
      } catch {
        // already closed
      }
    });
    from.on("error", () => {
      try {
        to.close();
      } catch {
        // already closed
      }
    });
  };
  forward(a, b);
  forward(b, a);
}

function bufferGuest(socket: WebSocket): WaitingGuest {
  const buffered: BufferedMessage[] = [];
  const onMessage = (data: RawData, isBinary: boolean) => {
    buffered.push({ data: toBuffer(data), isBinary });
  };
  socket.on("message", onMessage);
  return { socket, buffered, onMessage };
}

export class WsRelay {
  private readonly hosts = new Map<string, HostSlot>();

  prepare(sessionId: string, token: string): void {
    const existing = this.hosts.get(sessionId);
    if (existing) {
      existing.token = token;
      return;
    }
    this.hosts.set(sessionId, { token, socket: null, waiting: new Map(), pending: [] });
  }

  attachHost(sessionId: string, token: string, socket: WebSocket): boolean {
    const slot = this.hosts.get(sessionId);
    if (!slot || slot.token !== token) {
      return false;
    }
    if (slot.socket && slot.socket !== socket) {
      try {
        slot.socket.close();
      } catch {
        // replace stale host socket
      }
    }
    slot.socket = socket;
    socket.on("close", () => {
      if (slot.socket === socket) {
        slot.socket = null;
      }
    });
    const alreadyWaiting = [...slot.waiting.keys()];
    this.flushPending(slot);
    for (const connId of alreadyWaiting) {
      if (slot.waiting.has(connId) && slot.socket && slot.socket.readyState === slot.socket.OPEN) {
        try {
          slot.socket.send(`OPEN ${connId}`);
        } catch {
          // host dropped mid-send
        }
      }
    }
    return true;
  }

  attachGuest(sessionId: string, socket: WebSocket): boolean {
    const slot = this.hosts.get(sessionId);
    if (!slot) {
      return false;
    }
    const guest = bufferGuest(socket);
    if (slot.socket && slot.socket.readyState === slot.socket.OPEN) {
      this.openGuest(slot, guest);
      return true;
    }
    slot.pending.push(guest);
    const timer = setTimeout(() => {
      const index = slot.pending.indexOf(guest);
      if (index >= 0) {
        slot.pending.splice(index, 1);
        socket.off("message", guest.onMessage);
        try {
          socket.close();
        } catch {
          // ignore
        }
      }
    }, HOST_WAIT_MS);
    socket.on("close", () => {
      clearTimeout(timer);
      const index = slot.pending.indexOf(guest);
      if (index >= 0) {
        slot.pending.splice(index, 1);
      }
    });
    return true;
  }

  attachData(sessionId: string, token: string, connId: string, socket: WebSocket): boolean {
    const slot = this.hosts.get(sessionId);
    if (!slot || slot.token !== token) {
      return false;
    }
    const guest = slot.waiting.get(connId);
    if (!guest) {
      return false;
    }
    slot.waiting.delete(connId);
    guest.socket.off("message", guest.onMessage);
    pipe(guest.socket, socket);
    for (const message of guest.buffered) {
      sendPayload(socket, message.data, message.isBinary);
    }
    return true;
  }

  isLive(sessionId: string): boolean {
    const slot = this.hosts.get(sessionId);
    return Boolean(slot?.socket && slot.socket.readyState === slot.socket.OPEN);
  }

  release(sessionId: string): void {
    const slot = this.hosts.get(sessionId);
    this.hosts.delete(sessionId);
    if (!slot) {
      return;
    }
    try {
      slot.socket?.close();
    } catch {
      // ignore
    }
    for (const guest of slot.waiting.values()) {
      try {
        guest.socket.close();
      } catch {
        // ignore
      }
    }
    for (const pending of slot.pending) {
      try {
        pending.socket.close();
      } catch {
        // ignore
      }
    }
  }

  private flushPending(slot: HostSlot): void {
    if (!slot.socket || slot.socket.readyState !== slot.socket.OPEN) {
      return;
    }
    const pending = slot.pending.splice(0);
    for (const guest of pending) {
      if (guest.socket.readyState === guest.socket.OPEN) {
        this.openGuest(slot, guest);
      }
    }
  }

  private openGuest(slot: HostSlot, guest: WaitingGuest): string {
    const connId = randomBytes(8).toString("hex");
    slot.waiting.set(connId, guest);
    try {
      slot.socket?.send(`OPEN ${connId}`);
    } catch {
      slot.waiting.delete(connId);
      guest.socket.off("message", guest.onMessage);
      try {
        guest.socket.close();
      } catch {
        // ignore
      }
      return connId;
    }
    const timer = setTimeout(() => {
      if (slot.waiting.delete(connId)) {
        guest.socket.off("message", guest.onMessage);
        try {
          guest.socket.close();
        } catch {
          // ignore
        }
      }
    }, DATA_WAIT_MS);
    guest.socket.on("close", () => {
      clearTimeout(timer);
      slot.waiting.delete(connId);
    });
    return connId;
  }
}
