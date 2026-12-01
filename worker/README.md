# SplitSmart receipt server

A Cloudflare Worker that holds the Claude API key. It checks the caller's Firebase login and group
membership (read with the caller's own token, so `firestore.rules` decide), limits each person to
20 receipts and 60 matches a day, and asks Claude Sonnet 5.5 to read a receipt (`POST /v1/read`) or
match items to people (`POST /v1/assign`). Photos and descriptions are not stored or logged here.

## Test (no account, no charges)

```bash
npm ci
npm run check
npm test
```

## Try it with the app, using a fake Claude

1. `.dev.vars`: `ANTHROPIC_API_KEY=fake` and `ANTHROPIC_BASE_URL=http://127.0.0.1:8799`
2. `node test/fake-claude.ts serve 8799`, and in another terminal `npm run dev`
3. In the project's `local.properties`: `receiptApiUrl=http://10.0.2.2:8787`, then run a debug build on an emulator.

## Deploy

1. Create an Anthropic API key and set a spending limit in the Claude Console.
2. `npx wrangler login`
3. `npx wrangler secret put ANTHROPIC_API_KEY` (paste the key at the prompt; never commit it)
4. `npm run deploy`
5. Put the printed address in `gradle.properties` as `receiptApiUrl=https://...` and rebuild the app.

The free plan allows 10 ms of processing per request. After deploying, check CPU time in the
Cloudflare dashboard with a real receipt.
