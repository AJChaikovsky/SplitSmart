import { jwtVerify } from "jose";
import type { JWTVerifyGetKey } from "jose";
import { ClaudeError } from "./claude.ts";
import { AssignRequest } from "./schema.ts";
import type { AssignInput, Assignments, Receipt } from "./schema.ts";

export const MAX_IMAGE_BYTES = 600 * 1024;
const MAX_JSON_BYTES = 64 * 1024;
const DAILY_LIMITS = { read: 20, assign: 60 } as const;
export type Kind = keyof typeof DAILY_LIMITS;

export interface Deps {
  projectId: string;
  keys: JWTVerifyGetKey;
  fetch: typeof fetch;
  /** Counts one use and says whether it was within the limit. */
  take(uid: string, kind: Kind, limit: number): Promise<boolean>;
  readReceipt(jpegBase64: string): Promise<Receipt>;
  assign(input: AssignInput): Promise<Assignments>;
}

class HttpError extends Error {
  readonly status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export async function handle(request: Request, deps: Deps): Promise<Response> {
  try {
    const { pathname } = new URL(request.url);
    const kind: Kind | null = pathname === "/v1/read" ? "read" : pathname === "/v1/assign" ? "assign" : null;
    if (!kind) throw new HttpError(404, "Not found");
    if (request.method !== "POST") throw new HttpError(405, "Use POST");

    const token = /^Bearer (\S+)$/.exec(request.headers.get("Authorization") ?? "")?.[1];
    if (!token) throw new HttpError(401, "Sign in again");
    const uid = await verify(token, deps);
    await requireMember(uid, token, request.headers.get("X-Group-Id") ?? "", deps);

    if (kind === "read") {
      const bytes = await body(request, MAX_IMAGE_BYTES);
      if (bytes[0] !== 0xff || bytes[1] !== 0xd8) throw new HttpError(400, "Receipt must be a JPEG");
      await requireUse(uid, kind, deps);
      return json(200, await deps.readReceipt(Buffer.from(bytes).toString("base64")));
    }
    const input = parseAssign(await body(request, MAX_JSON_BYTES));
    await requireUse(uid, kind, deps);
    return json(200, await deps.assign(input));
  } catch (e) {
    if (e instanceof HttpError || e instanceof ClaudeError) return json(e.status, { error: e.message });
    return json(500, { error: "Something went wrong" });
  }
}

/** Checks a Firebase ID token the way Firebase documents it and returns the user's id. */
async function verify(token: string, deps: Deps): Promise<string> {
  try {
    const { payload } = await jwtVerify(token, deps.keys, {
      algorithms: ["RS256"],
      audience: deps.projectId,
      issuer: `https://securetoken.google.com/${deps.projectId}`,
      requiredClaims: ["exp", "iat", "sub", "auth_time"],
    });
    const now = Date.now() / 1000;
    if (!payload.sub || (payload.iat ?? Infinity) > now + 5 || Number(payload.auth_time) > now + 5) throw new Error();
    return payload.sub;
  } catch {
    throw new HttpError(401, "Sign in again");
  }
}

/** Reads the group as the user, so firestore.rules decide whether they may see it. */
async function requireMember(uid: string, token: string, groupId: string, deps: Deps): Promise<void> {
  if (!/^[A-Za-z0-9_-]{1,128}$/.test(groupId)) throw new HttpError(400, "Missing group");
  const url = `https://firestore.googleapis.com/v1/projects/${deps.projectId}`
    + `/databases/(default)/documents/groups/${groupId}?mask.fieldPaths=memberIds`;
  const response = await deps.fetch(url, { headers: { Authorization: `Bearer ${token}` } });
  if (response.status === 403 || response.status === 404) throw new HttpError(403, "You are not in this group");
  if (!response.ok) throw new HttpError(503, "Could not check the group");
  const group = await response.json() as { fields?: { memberIds?: { arrayValue?: { values?: { stringValue?: string }[] } } } };
  const ids = group.fields?.memberIds?.arrayValue?.values ?? [];
  if (!ids.some((v) => v.stringValue === uid)) throw new HttpError(403, "You are not in this group");
}

async function requireUse(uid: string, kind: Kind, deps: Deps): Promise<void> {
  if (!await deps.take(uid, kind, DAILY_LIMITS[kind])) {
    throw new HttpError(429, "You have reached today's limit for receipt splitting");
  }
}

/** Reads at most `max` bytes, whatever Content-Length claims. */
async function body(request: Request, max: number): Promise<Uint8Array> {
  const tooLarge = () => new HttpError(413, "That is too large");
  if (Number(request.headers.get("Content-Length") ?? 0) > max) throw tooLarge();
  const chunks: Uint8Array[] = [];
  let size = 0;
  const reader = request.body?.getReader();
  while (reader) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > max) {
      await reader.cancel();
      throw tooLarge();
    }
    chunks.push(value);
  }
  if (size === 0) throw new HttpError(400, "Empty request");
  const result = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) {
    result.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return result;
}

function parseAssign(bytes: Uint8Array): AssignInput {
  try {
    return AssignRequest.parse(JSON.parse(new TextDecoder().decode(bytes)));
  } catch {
    throw new HttpError(400, "Check the items and description");
  }
}

function json(status: number, value: unknown): Response {
  return Response.json(value, { status, headers: { "Cache-Control": "no-store" } });
}
