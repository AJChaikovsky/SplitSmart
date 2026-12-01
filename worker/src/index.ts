import { DurableObject } from "cloudflare:workers";
import { createRemoteJWKSet } from "jose";
import { handle } from "./app.ts";
import type { Kind } from "./app.ts";
import { Claude } from "./claude.ts";

interface Env {
  ANTHROPIC_API_KEY: string;
  ANTHROPIC_BASE_URL?: string; // Local tests only.
  FIREBASE_PROJECT_ID: string;
  USAGE: DurableObjectNamespace<UsageLimiter>;
}

// Kept between requests so Google's keys are fetched rarely.
const keys = createRemoteJWKSet(
  new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));

/** One per user, so two requests at once can't both take the last use. */
export class UsageLimiter extends DurableObject<Env> {
  async take(kind: Kind, limit: number): Promise<boolean> {
    const day = new Date().toISOString().slice(0, 10);
    const saved = await this.ctx.storage.get<{ day: string; used: Partial<Record<Kind, number>> }>("usage");
    const used = saved?.day === day ? saved.used : {};
    const count = used[kind] ?? 0;
    if (count >= limit) return false;
    await this.ctx.storage.put("usage", { day, used: { ...used, [kind]: count + 1 } });
    return true;
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (!env.ANTHROPIC_API_KEY) return Response.json({ error: "The receipt reader is not set up" }, { status: 503 });
    const claude = new Claude(env.ANTHROPIC_API_KEY, env.ANTHROPIC_BASE_URL);
    return handle(request, {
      projectId: env.FIREBASE_PROJECT_ID,
      keys,
      fetch: (input, init) => fetch(input, init),
      take: (uid, kind, limit) => env.USAGE.get(env.USAGE.idFromName(uid)).take(kind, limit),
      readReceipt: (image) => claude.readReceipt(image),
      assign: (input) => claude.assign(input),
    });
  },
};
