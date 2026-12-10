type SocketLike = { send: (data: string) => void; readyState?: number };

export class EventHub {
  private readonly sockets = new Map<string, Set<SocketLike>>();

  subscribe(userId: string, socket: SocketLike): () => void {
    const set = this.sockets.get(userId) ?? new Set();
    set.add(socket);
    this.sockets.set(userId, set);
    return () => {
      set.delete(socket);
      if (set.size === 0) {
        this.sockets.delete(userId);
      }
    };
  }

  send(userId: string, type: string, payload: Record<string, unknown> = {}): void {
    const set = this.sockets.get(userId);
    if (!set) {
      return;
    }
    const message = JSON.stringify({ type, payload });
    for (const socket of set) {
      try {
        socket.send(message);
      } catch {
        set.delete(socket);
      }
    }
  }
}
