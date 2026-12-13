import { beforeEach, test } from "node:test";
import assert from "node:assert/strict";
import { enqueue, flushQueue, queuedWrites } from "./offline-queue";

// A minimal browser for the queue (used only inside its functions): localStorage and events.
const store = new Map<string, string>();
Object.assign(globalThis, {
  window: { dispatchEvent: () => true },
  localStorage: { getItem: (key: string) => store.get(key) ?? null, setItem: (key: string, value: string) => { store.set(key, value); } },
  Event: class { constructor(public type: string) {} },
});

const write = (id: string) => ({ id, method: "POST", path: "/timesheets", body: { id }, label: id, createdAt: "2026-12-13T08:00:00Z" });

beforeEach(() => store.clear());

test("queued writes are sent in order and removed once sent", async () => {
  enqueue(1, write("a"));
  enqueue(1, write("b"));
  const order: string[] = [];
  const sent = await flushQueue(1, async (item) => { order.push(item.id); return "sent"; });
  assert.equal(sent, 2);
  assert.deepEqual(order, ["a", "b"]);
  assert.equal(queuedWrites(1).length, 0);
});

test("sending stops at the first write without a connection and keeps the rest", async () => {
  enqueue(1, write("a"));
  enqueue(1, write("b"));
  const sent = await flushQueue(1, async (item) => (item.id === "a" ? "offline" : "sent"));
  assert.equal(sent, 0);
  assert.deepEqual(queuedWrites(1).map((item) => item.id), ["a", "b"]);
});

test("a write the server refuses is kept with its reason and the others go through", async () => {
  enqueue(1, write("a"));
  enqueue(1, write("b"));
  await flushQueue(1, async (item) => (item.id === "a" ? { failed: "Työlajia ei löydy" } : "sent"));
  assert.deepEqual(queuedWrites(1), [{ ...write("a"), error: "Työlajia ei löydy" }]);
});

test("each user has their own queue", () => {
  enqueue(1, write("a"));
  assert.equal(queuedWrites(2).length, 0);
});
