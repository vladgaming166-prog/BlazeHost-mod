import { createConnection, type Socket } from "node:net";
import { WebSocket } from "ws";

export type McBridge = {
  close: () => void;
};

export function startMcBridge(options: {
  apiPort: number;
  sessionId: string;
  token: string;
  mcPort: number;
}): McBridge {
  let closed = false;
  const sockets = new Set<WebSocket>();
  const tcps = new Set<Socket>();
  let host: WebSocket | null = null;

  const openHost = () => {
    if (closed) {
      return;
    }
    const socket = new WebSocket(
      `ws://127.0.0.1:${options.apiPort}/v1/relay?role=host&session=${encodeURIComponent(options.sessionId)}`,
      { headers: { Authorization: `Bearer ${options.token}` } },
    );
    host = socket;
    sockets.add(socket);
    socket.on("message", (data, isBinary) => {
      if (isBinary) {
        return;
      }
      const line = data.toString().trim();
      if (line.startsWith("OPEN ")) {
        openData(line.slice(5).trim());
      }
    });
    socket.on("close", () => {
      sockets.delete(socket);
      if (socket === host) {
        host = null;
      }
      if (!closed) {
        setTimeout(openHost, 1500);
      }
    });
    socket.on("error", () => {
      try {
        socket.close();
      } catch {
        /* ignore */
      }
    });
  };

  const openData = (connId: string) => {
    if (closed || !connId) {
      return;
    }
    const data = new WebSocket(
      `ws://127.0.0.1:${options.apiPort}/v1/relay?role=data&session=${encodeURIComponent(options.sessionId)}&conn=${encodeURIComponent(connId)}`,
      { headers: { Authorization: `Bearer ${options.token}` } },
    );
    sockets.add(data);
    const tcp = createConnection({ host: "127.0.0.1", port: options.mcPort });
    tcps.add(tcp);
    tcp.setNoDelay(true);
    data.on("open", () => {
      tcp.on("data", (chunk) => {
        if (data.readyState === WebSocket.OPEN) {
          data.send(chunk, { binary: true });
        }
      });
    });
    data.on("message", (chunk, isBinary) => {
      if (!isBinary) {
        return;
      }
      const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk as ArrayBuffer);
      if (!tcp.destroyed) {
        tcp.write(buf);
      }
    });
    const shutdown = () => {
      sockets.delete(data);
      tcps.delete(tcp);
      try {
        data.close();
      } catch {
        /* ignore */
      }
      try {
        tcp.destroy();
      } catch {
        /* ignore */
      }
    };
    data.on("close", shutdown);
    data.on("error", shutdown);
    tcp.on("close", shutdown);
    tcp.on("error", shutdown);
  };

  openHost();

  return {
    close: () => {
      closed = true;
      for (const socket of sockets) {
        try {
          socket.close();
        } catch {
          /* ignore */
        }
      }
      for (const tcp of tcps) {
        try {
          tcp.destroy();
        } catch {
          /* ignore */
        }
      }
      sockets.clear();
      tcps.clear();
    },
  };
}
