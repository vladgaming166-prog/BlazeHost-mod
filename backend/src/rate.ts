import type { Db } from "./db.js";

export async function hitLimit(db: Db, bucket: string, max: number, windowMs: number, record = true): Promise<boolean> {
  try {
    const since = new Date(Date.now() - windowMs).toISOString();
    await db.query(`DELETE FROM rate_hits WHERE created_at < $1`, [new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString()]);
    const counted = await db.query<{ n: number }>(
      `SELECT COUNT(*)::int AS n FROM rate_hits WHERE bucket = $1 AND created_at > $2`,
      [bucket, since],
    );
    if (Number(counted.rows[0]?.n ?? 0) >= max) {
      return true;
    }
    if (record) {
      await db.query(`INSERT INTO rate_hits (bucket) VALUES ($1)`, [bucket]);
    }
    return false;
  } catch {
    return false;
  }
}

export async function clearHits(db: Db, bucket: string): Promise<void> {
  try {
    await db.query(`DELETE FROM rate_hits WHERE bucket = $1`, [bucket]);
  } catch {
    /* login should still succeed if the limiter table is missing */
  }
}
