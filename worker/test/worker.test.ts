import assert from "node:assert/strict";
import { after, before, beforeEach, test } from "node:test";
import { SignJWT, createLocalJWKSet, exportJWK, generateKeyPair } from "jose";
import { MAX_IMAGE_BYTES, handle } from "../src/app.ts";
import type { Deps } from "../src/app.ts";
import { Claude } from "../src/claude.ts";
import { RECEIPT, startFakeClaude } from "./fake-claude.ts";

const PROJECT = "splitsmart-team10";
const JPEG = new Uint8Array([0xff, 0xd8, 1, 2, 3]);
const ASSIGN = {
  statement: "We shared the pizza and I had the salad",
  items: [{ id: "i1", name: "Pizza", quantity: 1 }, { id: "i2", name: "Salad", quantity: 1 }, { id: "i3", name: "Soda", quantity: 3 }],
  members: [{ id: "p1", name: "Ann", isSpeaker: true }, { id: "p2", name: "Bob", isSpeaker: false }],
};

let keyPair: Awaited<ReturnType<typeof generateKeyPair>>;
let fake: Awaited<ReturnType<typeof startFakeClaude>>;
let deps: Deps;
let firestore: { status: number; members: string[]; calls: { url: string; auth: string }[] };
let uses: Map<string, number>;

before(async () => {
  keyPair = await generateKeyPair("RS256");
  fake = await startFakeClaude();
});
after(() => fake.close());
beforeEach(async () => {
  fake.requests.length = 0;
  Object.assign(fake.state, { status: 200, stop: "end_turn", text: undefined });
  firestore = { status: 200, members: ["ann", "bob"], calls: [] };
  uses = new Map();
  const claude = new Claude("test-key", fake.url);
  deps = {
    projectId: PROJECT,
    keys: createLocalJWKSet({ keys: [{ ...await exportJWK(keyPair.publicKey), kid: "k", alg: "RS256" }] }),
    fetch: (async (url: string, init: any) => {
      firestore.calls.push({ url, auth: init.headers.Authorization });
      return Response.json({ fields: { memberIds: { arrayValue: { values: firestore.members.map((stringValue) => ({ stringValue })) } } } },
        { status: firestore.status });
    }) as unknown as typeof fetch,
    take: async (uid, kind, limit) => {
      const used = uses.get(uid + kind) ?? 0;
      uses.set(uid + kind, used + 1);
      return used < limit;
    },
    readReceipt: (image) => claude.readReceipt(image),
    assign: (input) => claude.assign(input),
  };
});

async function token(over: { iss?: string; aud?: string; sub?: string; exp?: number; authTime?: number; key?: CryptoKey } = {}) {
  const now = Math.floor(Date.now() / 1000);
  return new SignJWT({ auth_time: over.authTime ?? now - 10 }).setProtectedHeader({ alg: "RS256", kid: "k" })
    .setIssuer(over.iss ?? `https://securetoken.google.com/${PROJECT}`).setAudience(over.aud ?? PROJECT)
    .setSubject(over.sub ?? "ann").setIssuedAt(now - 10).setExpirationTime(over.exp ?? now + 600)
    .sign(over.key ?? keyPair.privateKey);
}

async function send(path: string, body: BodyInit | object, options: { token?: string | null; group?: string; method?: string } = {}) {
  const headers: Record<string, string> = { "X-Group-Id": options.group ?? "g1" };
  const t = options.token === undefined ? await token() : options.token;
  if (t) headers.Authorization = `Bearer ${t}`;
  const method = options.method ?? "POST";
  const payload = body instanceof Uint8Array || typeof body === "string" ? body : JSON.stringify(body);
  const response = await handle(new Request("https://w.test" + path, { method, headers, body: method === "GET" ? undefined : payload as BodyInit }), deps);
  return { status: response.status, data: await response.json() as any };
}

test("reads a receipt and sends Claude the photo", async () => {
  const { status, data } = await send("/v1/read", JPEG);
  assert.equal(status, 200);
  assert.deepEqual(data, RECEIPT);
  const { body, headers } = fake.requests[0];
  assert.equal(body.model, "claude-sonnet-5-5");
  assert.equal(body.messages[0].content[0].source.data, Buffer.from(JPEG).toString("base64"));
  assert.equal(body.output_config.format.type, "json_schema");
  assert.equal(body.fallbacks, "default");
  assert.match(String(headers["anthropic-beta"]), /server-side-fallback-2026-07-01/);
});

test("matches items, and never sends user ids or the login token", async () => {
  const { status, data } = await send("/v1/assign", ASSIGN);
  assert.equal(status, 200);
  assert.deepEqual(data.assignments, [
    { item: "i1", people: [{ member: "p1", parts: 1 }, { member: "p2", parts: 1 }] },
    { item: "i2", people: [{ member: "p1", parts: 1 }] }]);
  assert.ok(data.unclear);
  const sent = JSON.stringify(fake.requests[0]);
  assert.ok(!sent.includes('"ann"') && !sent.includes("eyJ"));
});

test("group is read with the caller's own token", async () => {
  const t = await token();
  await send("/v1/read", JPEG, { token: t });
  assert.equal(firestore.calls[0].auth, `Bearer ${t}`);
  assert.match(firestore.calls[0].url, /splitsmart-team10.*groups\/g1\?/);
});

test("rejects bad tokens before anything else runs", async () => {
  const other = await generateKeyPair("RS256");
  const now = Math.floor(Date.now() / 1000);
  const unsigned = Buffer.from('{"alg":"none"}').toString("base64url") + "." + Buffer.from('{"sub":"ann"}').toString("base64url") + ".";
  const bad = [null, "junk", unsigned, await token({ key: other.privateKey }), await token({ aud: "other" }),
    await token({ iss: "https://securetoken.google.com/other" }), await token({ exp: now - 60 }),
    await token({ sub: "" }), await token({ authTime: now + 600 })];
  for (const t of bad) assert.equal((await send("/v1/read", JPEG, { token: t })).status, 401);
  assert.equal(firestore.calls.length + fake.requests.length + uses.size, 0);
});

test("rejects people outside the group and bad group ids", async () => {
  firestore.members = ["bob"];
  assert.equal((await send("/v1/read", JPEG)).status, 403);
  for (const s of [403, 404]) { firestore.status = s; assert.equal((await send("/v1/read", JPEG)).status, 403); }
  firestore.status = 500;
  assert.equal((await send("/v1/read", JPEG)).status, 503);
  const calls = firestore.calls.length;
  for (const group of ["", "../users/x", "a/b", "g?x=1", "a".repeat(129)]) assert.equal((await send("/v1/read", JPEG, { group })).status, 400);
  assert.equal(firestore.calls.length, calls);
  assert.equal(fake.requests.length + uses.size, 0);
});

test("image limits: empty, not a JPEG, at the limit, one over", async () => {
  const sized = (n: number) => { const b = new Uint8Array(n); b.set(JPEG); return b; };
  assert.equal((await send("/v1/read", new Uint8Array(0))).status, 400);
  assert.equal((await send("/v1/read", "hello")).status, 400);
  assert.equal((await send("/v1/read", sized(MAX_IMAGE_BYTES + 1))).status, 413);
  assert.equal(uses.size, 0);
  assert.equal((await send("/v1/read", sized(MAX_IMAGE_BYTES))).status, 200);
});

test("assign rejects malformed requests without using up the limit", async () => {
  const bad: any[] = ["not json", {}, { ...ASSIGN, statement: " " }, { ...ASSIGN, statement: "a".repeat(1001) },
    { ...ASSIGN, items: [] }, { ...ASSIGN, members: [] }, { ...ASSIGN, items: [ASSIGN.items[0], ASSIGN.items[0]] },
    { ...ASSIGN, members: Array(51).fill(ASSIGN.members[0]) }];
  for (const b of bad) assert.equal((await send("/v1/assign", b)).status, 400);
  assert.equal((await send("/v1/assign", "a".repeat(70_000))).status, 413);
  assert.equal(uses.size + fake.requests.length, 0);
});

test("daily limits are per person and per kind", async () => {
  for (let i = 0; i < 20; i++) assert.equal((await send("/v1/read", JPEG)).status, 200);
  assert.equal((await send("/v1/read", JPEG)).status, 429);
  assert.equal(fake.requests.length, 20);
  assert.equal((await send("/v1/assign", ASSIGN)).status, 200);
  assert.equal((await send("/v1/read", JPEG, { token: await token({ sub: "bob" }) })).status, 200);
});

function answer(...assignments: [string, ...[string, number][]][]) {
  fake.state.text = JSON.stringify({ unclear: "", assignments: assignments.map(([itemId, ...people]) =>
    ({ itemId, people: people.map(([memberId, parts]) => ({ memberId, parts })) })) });
}

test("accepts names instead of ids when they are unambiguous", async () => {
  answer(["Pizza", ["Ann", 1], ["bob", 1]], ["salad", ["p1", 1]], ["i3", ["p2", 3]]);
  const { status, data } = await send("/v1/assign", ASSIGN);
  assert.equal(status, 200);
  assert.deepEqual(data.assignments.map((a: any) => [a.item, ...a.people.map((p: any) => p.member)]),
    [["i1", "p1", "p2"], ["i2", "p1"], ["i3", "p2"]]);
  assert.equal(data.unclear, "");
  const twins = { ...ASSIGN, members: [{ id: "p1", name: "Sam", isSpeaker: true }, { id: "p2", name: "Sam", isSpeaker: false }] };
  answer(["i1", ["Sam", 1]], ["i2", ["p1", 1]]);
  const twin = await send("/v1/assign", twins);
  assert.deepEqual(twin.data.assignments.map((a: any) => a.item), ["i2"]);
  assert.notEqual(twin.data.unclear, "");
});

test("an answer with nothing usable is an error, never a silent success", async () => {
  answer(["Margherita", ["p1", 1]], ["i1", ["Zed", 1]]);
  assert.equal((await send("/v1/assign", ASSIGN)).status, 502);
  answer();
  const none = await send("/v1/assign", ASSIGN);
  assert.equal(none.status, 200);
  assert.notEqual(none.data.unclear, "");
});

test("the prompt asks for ids", async () => {
  await send("/v1/assign", ASSIGN);
  assert.match(JSON.stringify(fake.requests[0].body.system), /by its ..id.. from the input/);
});

test("drops invented items and people, and clamps parts and money", async () => {
  answer(["i9", ["p1", 1]], ["i1", ["p1", 1], ["p9", 1]], ["i3"],
    ["i2", ["p2", 0], ["p2", 5], ["p1", 5000]], ["i2", ["p1", 1]]);
  assert.deepEqual((await send("/v1/assign", ASSIGN)).data.assignments,
    [{ item: "i2", people: [{ member: "p2", parts: 1 }, { member: "p1", parts: 999 }] }]);
  fake.state.text = JSON.stringify({ ...RECEIPT, taxCents: -5, totalCents: 1e12, items: [{ name: " ", quantity: 1, cents: 1 }, { name: "A", quantity: 0, cents: -1 }] });
  const { data } = await send("/v1/read", JPEG);
  assert.deepEqual([data.taxCents, data.totalCents, data.items], [0, 10_000_000, [{ name: "A", quantity: 1, cents: 0 }]]);
});

test("Claude failures become safe messages", async () => {
  for (const [status, expected] of [[400, 422], [401, 503], [429, 503], [500, 503], [529, 503]]) {
    fake.state.status = status;
    const r = await send("/v1/read", JPEG);
    assert.equal(r.status, expected);
    assert.ok(!JSON.stringify(r.data).includes("secret"));
  }
  fake.state.status = 200;
  for (const stop of ["refusal", "max_tokens"]) {
    fake.state.stop = stop;
    fake.state.text = stop === "refusal" ? "" : '{"isRec';
    assert.equal((await send("/v1/read", JPEG)).status, 422, stop);
  }
  fake.state.stop = "end_turn";
  fake.state.text = "not json";
  assert.equal((await send("/v1/read", JPEG)).status, 502);
});

test("unknown paths and methods", async () => {
  assert.equal((await send("/", JPEG)).status, 404);
  assert.equal((await send("/v1/read", JPEG, { method: "GET" })).status, 405);
});
