import { createServer } from "node:http";

export const RECEIPT = {
  isReceipt: true, merchant: "Trojan Pizza",
  items: [{ name: "Large pizza", quantity: 1, cents: 2000 }, { name: "Salad", quantity: 1, cents: 1000 },
    { name: "Soda", quantity: 3, cents: 600 }],
  taxCents: 360, tipCents: 540, feeCents: 0, discountCents: 0, totalCents: 4500,
};

/** Answers like the Messages API: a receipt for a photo; otherwise everyone shares the first item and speaker gets the second. */
export function startFakeClaude(port = 0) {
  const requests: any[] = [];
  const state: { status: number; stop: string; text?: string } = { status: 200, stop: "end_turn" };
  const server = createServer((req, res) => {
    let raw = "";
    req.on("data", (c) => raw += c);
    req.on("end", () => {
      const body = JSON.parse(raw);
      requests.push({ body, headers: req.headers });
      res.setHeader("Content-Type", "application/json");
      if (state.status !== 200) {
        res.writeHead(state.status);
        res.end(JSON.stringify({ type: "error", error: { type: "api_error", message: "secret upstream detail" } }));
        return;
      }
      let answer: unknown = RECEIPT;
      if (typeof body.messages[0].content === "string") {
        const input = JSON.parse(body.messages[0].content);
        answer = {
          assignments: input.items.slice(0, 2).map((item: any, i: number) => ({
            itemId: item.id,
            people: input.members.filter((m: any) => i === 0 || m.isSpeaker).map((m: any) => ({ memberId: m.id, parts: 1 })),
          })),
          unclear: "I couldn't tell who had the soda.",
        };
      }
      res.end(JSON.stringify({
        id: "msg_1", type: "message", role: "assistant", model: "claude-sonnet-5-5",
        content: [{ type: "text", text: state.text ?? JSON.stringify(answer) }],
        stop_reason: state.stop, stop_sequence: null, usage: { input_tokens: 1, output_tokens: 1 },
      }));
    });
  });
  return new Promise<{ url: string; requests: any[]; state: typeof state; close(): void }>((resolve) => {
    server.listen(port, "127.0.0.1", () => {
      const address = server.address() as { port: number };
      resolve({ url: `http://127.0.0.1:${address.port}`, requests, state, close: () => { server.closeAllConnections(); server.close(); } });
    });
  });
}

if (process.argv[2] === "serve") console.log((await startFakeClaude(Number(process.argv[3]))).url);
