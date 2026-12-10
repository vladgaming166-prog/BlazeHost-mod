import { randomBytes } from "node:crypto";
import type { WebSocket } from "ws";

interface HostSlot {
  token: string;
  socket: WebSocket | null;
  waiting: Map<string, WebSocket>;
}

function pipe(a: WebSocket, b: WebSocket): void {
  const forward = (from: WebSocket, to: WebSocket) => {
    from.on("message", (data, isBinary) => {
      if (to.readyState === to.OPEN) {
        to.send(data, { binary: isBinary });
      }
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

export class WsRelay {
  private readonly hosts = new Map<string, HostSlot>();

  prepare(sessionId: string, token: string): void {
    const existing = this.hosts.get(sessionId);
    if (existing) {
      existing.token = token;
      return;
    }
    this.hosts.set(sessionId, { token, socket: null, waiting: new Map() });
  }

  attachHost(sessionId: string, token: string, socket: WebSocket): boolean {
    const slot = this.hosts.get(sessionId);
    if (!slot || slot.token !== token) {
      return false;
    }
    slot.socket = socket;
    socket.on("close", () => {
      if (slot.socket === socket) {
        slot.socket = null;
      }
    });
    return true;
  }

  attachGuest(sessionId: string, socket: WebSocket): string | null {
    const slot = this.hosts.get(sessionId);
    if (!slot?.socket || slot.socket.readyState !== slot.socket.OPEN) {
      return null;
    }
    const connId = randomBytes(8).toString("hex");
    slot.waiting.set(connId, socket);
    slot.socket.send(`OPEN ${connId}`);
    const timer = setTimeout(() => {
      if (slot.waiting.delete(connId)) {
        try {
          socket.close();
        } catch {
          // ignore
        }
      }
    }, 15_000);
    socket.on("close", () => {
      clearTimeout(timer);
      slot.waiting.delete(connId);
    });
    return connId;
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
    pipe(guest, socket);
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
        guest.close();
      } catch {
        // ignore
      }
    }
  }
}
