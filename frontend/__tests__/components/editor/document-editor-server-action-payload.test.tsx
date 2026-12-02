/**
 * F-681B-19: saving a template dropped every node's `attrs`.
 *
 * ProseMirror builds node attrs with `Object.create(null)` and Tiptap's `getJSON()` hands those
 * objects out as they are. React's server-function reply encoder (the one Next uses to send
 * server-action arguments, with a temporary-reference set) only serialises objects whose prototype
 * is `Object.prototype`; a null-prototype object becomes the opaque marker "$T", which the server
 * decodes to a function-like proxy that `JSON.stringify` drops. So `attrs` vanished on Save with no
 * error.
 *
 * This test drives the real DocumentEditor (no Tiptap mocks) with the seeded Statement of Account
 * template, makes an edit, and encodes the JSON that `onUpdate` hands out exactly as Next encodes
 * server-action arguments (`encodeReply(args, { temporaryReferences })`, see Next's
 * server-action-reducer). The turbopack build of the Flight client is used because the webpack
 * build needs `__webpack_require__` at load time; the reply encoder (`processReply`) is the same.
 */
import { describe, it, expect, vi, afterEach } from "vitest";
import { act, cleanup, render, waitFor } from "@testing-library/react";
import { readFileSync } from "node:fs";
import path from "node:path";
import type { Editor } from "@tiptap/core";
import {
  createTemporaryReferenceSet,
  encodeReply,
  // @ts-expect-error -- Next's vendored React Flight client ships without type declarations
} from "next/dist/compiled/react-server-dom-turbopack/client.browser";

vi.mock("server-only", () => ({}));
vi.mock("@/lib/actions/clause-actions", () => ({
  getClause: vi.fn(() => Promise.resolve(null)),
  getClauses: vi.fn(() => Promise.resolve([])),
}));
vi.mock("@/components/editor/actions", () => ({
  fetchVariableMetadata: vi.fn(() => Promise.resolve({ groups: [], loopSources: [] })),
}));

import { DocumentEditor } from "@/components/editor/DocumentEditor";

const SOA_TEMPLATE = JSON.parse(
  readFileSync(
    path.resolve(
      __dirname,
      "../../../../backend/src/main/resources/template-packs/legal-za/statement-of-account.json"
    ),
    "utf8"
  )
) as Record<string, unknown>;

type JsonNode = { type?: string; attrs?: Record<string, unknown>; content?: JsonNode[] };

function collectAttrs(node: JsonNode, out: Array<{ type?: string; attrs: object }> = []) {
  if (node.attrs) out.push({ type: node.type, attrs: node.attrs });
  for (const child of node.content ?? []) collectAttrs(child, out);
  return out;
}

async function encodeLikeAServerAction(args: unknown[]): Promise<string> {
  const body = await encodeReply(args, { temporaryReferences: createTemporaryReferenceSet() });
  expect(typeof body).toBe("string"); // no binary parts for plain JSON
  return body as string;
}

async function renderEditorAndEdit(
  content: Record<string, unknown> = SOA_TEMPLATE,
  scope: "template" | "clause" = "template"
): Promise<Record<string, unknown>> {
  const onUpdate = vi.fn();
  const { container } = render(
    <DocumentEditor content={content} onUpdate={onUpdate} scope={scope} />
  );
  const pm = await waitFor(() => {
    const el = container.querySelector(".ProseMirror") as
      | (HTMLElement & { editor?: Editor })
      | null;
    expect(el?.editor).toBeDefined();
    return el!;
  });
  act(() => {
    pm.editor!.chain().focus("end").insertContent("x").run();
  });
  expect(onUpdate).toHaveBeenCalled();
  return onUpdate.mock.calls.at(-1)![0] as Record<string, unknown>;
}

describe("DocumentEditor onUpdate payload survives the server-action boundary (F-681B-19)", () => {
  afterEach(() => cleanup());

  it("hands out attrs as plain objects", async () => {
    const json = await renderEditorAndEdit();
    const attrs = collectAttrs(json as JsonNode);
    expect(attrs.length).toBeGreaterThanOrEqual(collectAttrs(SOA_TEMPLATE as JsonNode).length);
    const nonPlain = attrs.filter(({ attrs: a }) => Object.getPrototypeOf(a) !== Object.prototype);
    expect(nonPlain.map((n) => n.type)).toEqual([]);
  });

  it("encodes every attrs object as data, not a temporary reference", async () => {
    const json = await renderEditorAndEdit();
    const body = await encodeLikeAServerAction([
      "e2e-test-org",
      "template-id",
      { name: "Statement of Account (Custom)", content: json },
    ]);

    expect(body.match(/"\$T"/g) ?? []).toEqual([]);

    const decoded = JSON.parse(body) as [string, string, { content: JsonNode }];
    const sent = decoded[2].content;
    expect(sent).toEqual(JSON.parse(JSON.stringify(json)));

    const sentAttrs = collectAttrs(sent);
    expect(sentAttrs.length).toBe(collectAttrs(json as JsonNode).length);
    // Spot-check the four kinds the bug report names.
    expect(sentAttrs).toContainEqual({ type: "heading", attrs: { level: 1 } });
    expect(sentAttrs).toContainEqual({ type: "variable", attrs: { key: "org.name" } });
    expect(sentAttrs.find((n) => n.type === "conditionalBlock")?.attrs).toMatchObject({
      fieldKey: "org.logoUrl",
      operator: "isNotEmpty",
    });
    const loop = sentAttrs.find((n) => n.type === "loopTable")?.attrs as
      | { dataSource?: string; columns?: unknown[] }
      | undefined;
    expect(loop?.dataSource).toBeTruthy();
    expect(loop?.columns?.length).toBeGreaterThan(0);
  });

  it("clause scope: variable, heading and link-mark attrs are sent as data too", async () => {
    const clause = {
      type: "doc",
      content: [
        { type: "heading", attrs: { level: 2 }, content: [{ type: "text", text: "Fees" }] },
        {
          type: "paragraph",
          content: [
            { type: "variable", attrs: { key: "customer.name" } },
            {
              type: "text",
              text: " see terms",
              marks: [{ type: "link", attrs: { href: "https://example.com/terms" } }],
            },
          ],
        },
      ],
    };
    const json = await renderEditorAndEdit(clause, "clause");
    const body = await encodeLikeAServerAction(["e2e-test-org", "clause-id", { body: json }]);

    expect(body.match(/"\$T"/g) ?? []).toEqual([]);
    const sent = (JSON.parse(body) as [string, string, { body: JsonNode }])[2].body;
    expect(sent).toEqual(JSON.parse(JSON.stringify(json)));
    expect(collectAttrs(sent)).toEqual(
      expect.arrayContaining([
        { type: "heading", attrs: { level: 2 } },
        { type: "variable", attrs: { key: "customer.name" } },
      ])
    );
    expect(JSON.stringify(sent)).toContain('"href":"https://example.com/terms"');
  });
});
