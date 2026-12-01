import { z } from "zod";

// Money is whole cents everywhere, so nothing is ever rounded twice.
export const ReceiptSchema = z.object({
  isReceipt: z.boolean(),
  merchant: z.string(),
  items: z.array(z.object({ name: z.string(), quantity: z.number().int(), cents: z.number().int() })),
  taxCents: z.number().int(),
  tipCents: z.number().int(),
  feeCents: z.number().int(),
  discountCents: z.number().int(),
  totalCents: z.number().int(),
});

export const AssignmentSchema = z.object({
  assignments: z.array(z.object({
    itemId: z.string().describe("The item's id, such as i0"),
    people: z.array(z.object({
      memberId: z.string().describe("The member's id, such as p0"),
      parts: z.number().int(),
    })),
  })),
  unclear: z.string(),
});

export type Receipt = z.infer<typeof ReceiptSchema>;
export type RawAssignments = z.infer<typeof AssignmentSchema>;
export interface Assignments {
  assignments: { item: string; people: { member: string; parts: number }[] }[];
  unclear: string;
}

const label = (max: number) => z.string().trim().min(1).max(max);

/** What the app sends to match items to people. Ids are short labels the app made up, not user ids. */
export const AssignRequest = z.object({
  statement: label(1000),
  items: z.array(z.object({
    id: label(8), name: label(120), quantity: z.number().int().min(1).max(999),
  })).min(1).max(100),
  members: z.array(z.object({ id: label(8), name: label(80), isSpeaker: z.boolean() })).min(1).max(50),
}).refine((r) => new Set(r.items.map((i) => i.id)).size === r.items.length
  && new Set(r.members.map((m) => m.id)).size === r.members.length, "Duplicate ids");

export type AssignInput = z.infer<typeof AssignRequest>;

const MAX_CENTS = 10_000_000;
const money = (n: number) => Math.min(Math.max(n, 0), MAX_CENTS);

/** Structured output fixes the shape, not the sense: clamp values the app could not use. */
export function cleanReceipt(r: Receipt): Receipt {
  return {
    isReceipt: r.isReceipt,
    merchant: r.merchant.trim().slice(0, 80),
    items: r.items.filter((i) => i.name.trim() !== "").slice(0, 100).map((i) => ({
      name: i.name.trim().slice(0, 120),
      quantity: Math.min(Math.max(i.quantity, 1), 999),
      cents: money(i.cents),
    })),
    taxCents: money(r.taxCents),
    tipCents: money(r.tipCents),
    feeCents: money(r.feeCents),
    discountCents: money(r.discountCents),
    totalCents: money(r.totalCents),
  };
}

/** Finds an entry by id, or by name when exactly one has that name. */
function resolve(value: string, entries: { id: string; name: string }[]): string | null {
  const wanted = value.trim().toLowerCase();
  const byId = entries.find((e) => e.id.toLowerCase() === wanted);
  if (byId) return byId.id;
  const byName = entries.filter((e) => e.name.toLowerCase() === wanted);
  return byName.length === 1 ? byName[0].id : null;
}

/**
 * Keeps only items and people we sent, once each. An item with anyone unrecognized is left for the
 * user, since splitting it among the rest would be wrong. Returns null if nothing usable is left
 * of a non-empty answer.
 */
export function cleanAssignments(raw: RawAssignments, input: AssignInput): Assignments | null {
  const done = new Set<string>();
  const assignments: Assignments["assignments"] = [];
  let dropped = 0;
  for (const entry of raw.assignments) {
    if (entry.people.length === 0) continue; // Claude's way of saying nobody had it.
    const item = resolve(entry.itemId, input.items);
    if (item !== null && done.has(item)) continue;
    const people = new Map<string, number>();
    let known = item !== null;
    for (const person of entry.people) {
      const member = resolve(person.memberId, input.members);
      if (member === null) known = false;
      else if (!people.has(member)) people.set(member, Math.min(Math.max(person.parts, 1), 999));
    }
    if (item === null || !known) {
      dropped++;
      continue;
    }
    done.add(item);
    assignments.push({ item, people: [...people].map(([member, parts]) => ({ member, parts })) });
  }
  if (assignments.length === 0 && dropped > 0) return null;
  let unclear = raw.unclear.trim().slice(0, 500);
  if (unclear === "" && done.size < input.items.length) unclear = "Some items could not be matched. Tap them to choose who had them.";
  return { assignments, unclear };
}
