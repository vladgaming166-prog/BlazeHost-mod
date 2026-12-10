export interface RelayAllocation {
  controlHost: string;
  controlPort: number;
}

export class RelayAdmin {
  constructor(
    private readonly baseUrl: string,
    private readonly secret: string,
  ) {}

  async allocate(sessionId: string, token: string, maxPlayers: number): Promise<RelayAllocation> {
    const response = await this.request(`${this.baseUrl}/internal/sessions`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${this.secret}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ sessionId, token, maxPlayers }),
    });
    if (!response) {
      throw new Error("Relay allocate failed: unreachable");
    }
    if (!response.ok) {
      throw new Error(`Relay allocate failed: ${response.status}`);
    }
    const json = (await response.json()) as RelayAllocation & { ok?: boolean };
    return { controlHost: json.controlHost, controlPort: json.controlPort };
  }

  async lookup(sessionId: string): Promise<{ live: boolean; publicHost?: string; publicPort?: number } | null> {
    const response = await this.request(`${this.baseUrl}/internal/sessions?id=${encodeURIComponent(sessionId)}`, {
      headers: { Authorization: `Bearer ${this.secret}` },
    });
    if (!response || !response.ok) {
      return null;
    }
    const json = (await response.json()) as { found: boolean; live: boolean; publicHost?: string; publicPort?: number };
    return json.found ? json : null;
  }

  async release(sessionId: string): Promise<void> {
    await this.request(`${this.baseUrl}/internal/sessions?id=${encodeURIComponent(sessionId)}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${this.secret}` },
    });
  }

  private async request(url: string, init: RequestInit): Promise<Response | null> {
    try {
      return await fetch(url, { ...init, signal: AbortSignal.timeout(2500) });
    } catch {
      return null;
    }
  }
}
