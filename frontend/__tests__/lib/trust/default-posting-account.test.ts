import { describe, expect, it } from "vitest";
import { defaultPostingAccount } from "@/lib/trust/default-posting-account";

// Phase 95 681A (§20.5.2): the account a Trust tab posts to until another is chosen.

const account = (id: string, isDefault = false) => ({ id, isDefault });
const A = account("a", true);
const B = account("b");
const C = account("c");

describe("defaultPostingAccount", () => {
  it.each([
    ["holds most", { a: 1, b: 5, c: 4 }, "b"],
    ["the default holds most", { a: 9, b: 5 }, "a"],
    ["only one holds", { c: 0.01 }, "c"],
    ["nothing held", {}, "a"],
    ["zeros", { a: 0, b: 0 }, "a"],
    ["a tie with the default", { a: 5, b: 5 }, "a"],
    ["a tie without the default", { b: 5, c: 5 }, "a"],
    ["a tie below the largest", { a: 1, b: 1, c: 2 }, "c"],
    ["overdrawn is not held", { b: -5 }, "a"],
    ["nil is not the largest of overdrawn ones", { a: -5, c: -5 }, "a"],
    ["money on an account not offered", { x: 99 }, "a"],
  ])("%s", (_, held, expected) => {
    expect(defaultPostingAccount([A, B, C], new Map(Object.entries(held)))?.id).toBe(expected);
  });

  it("the order offered does not decide", () => {
    const held = new Map([
      ["b", 5],
      ["c", 5],
    ]);
    expect(defaultPostingAccount([C, B, A], held)?.id).toBe("a");
  });

  it("no default and no largest, or none offered: none", () => {
    expect(defaultPostingAccount([B, C], new Map())).toBeNull();
    expect(defaultPostingAccount([], new Map([["a", 5]]))).toBeNull();
  });
});
