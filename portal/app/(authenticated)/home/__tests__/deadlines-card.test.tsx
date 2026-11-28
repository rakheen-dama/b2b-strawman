import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { cleanup, render, screen, waitFor } from "@testing-library/react";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
  usePathname: () => "/home",
}));

vi.mock("next/link", () => ({
  default: ({
    children,
    href,
    ...props
  }: {
    children: React.ReactNode;
    href: string;
    [key: string]: unknown;
  }) => (
    <a href={href} {...props}>
      {children}
    </a>
  ),
}));

const mockPortalGet = vi.fn();
vi.mock("@/lib/api-client", () => ({
  portalGet: (path: string) => mockPortalGet(path),
}));

// Only the deadlines module, so only the Upcoming deadlines card renders.
vi.mock("@/hooks/use-portal-context", () => ({
  useModules: () => ["deadlines"],
}));

import HomePage from "@/app/(authenticated)/home/page";

function deadline(id: string, status: string, dueDate: string) {
  return {
    id,
    sourceEntity: "COURT_DATE",
    deadlineType: "COURT_DATE",
    label: `Hearing ${id}`,
    dueDate,
    status,
    descriptionSanitised: "",
    matterId: null,
  };
}

async function renderAndReadCount(): Promise<string> {
  render(<HomePage />);
  const tile = await waitFor(() => {
    const el = screen
      .getByText("Upcoming deadlines")
      .closest("a")
      ?.querySelector("p.font-mono");
    if (!el) throw new Error("count element not found");
    if (el.textContent === "--") throw new Error("still loading");
    return el;
  });
  return tile.textContent ?? "";
}

describe("DeadlinesCard — upcoming count (D-130, 14-day window)", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    cleanup();
  });

  it("does not count a cancelled hearing as upcoming", async () => {
    mockPortalGet.mockImplementation((path: string) =>
      Promise.resolve(
        path.startsWith("/portal/deadlines")
          ? [
              deadline("a", "UPCOMING", "2026-12-01"),
              deadline("b", "DUE_SOON", "2026-11-30"),
              deadline("c", "CANCELLED", "2026-12-02"),
            ]
          : [],
      ),
    );
    expect(await renderAndReadCount()).toBe("2");
  });

  it("does not count a heard (completed) hearing as upcoming, even with a future date", async () => {
    mockPortalGet.mockImplementation((path: string) =>
      Promise.resolve(
        path.startsWith("/portal/deadlines")
          ? [
              deadline("a", "UPCOMING", "2026-12-01"),
              deadline("h", "COMPLETED", "2026-12-03"),
            ]
          : [],
      ),
    );
    expect(await renderAndReadCount()).toBe("1");
  });

  it("asks the backend for the next 14 days only", async () => {
    mockPortalGet.mockImplementation(() => Promise.resolve([]));
    await renderAndReadCount();
    expect(mockPortalGet).toHaveBeenCalledWith("/portal/deadlines?within=14d");
  });

  it("reads 0 when every listed hearing is cancelled", async () => {
    mockPortalGet.mockImplementation((path: string) =>
      Promise.resolve(
        path.startsWith("/portal/deadlines")
          ? [deadline("c", "CANCELLED", "2026-12-02")]
          : [],
      ),
    );
    expect(await renderAndReadCount()).toBe("0");
  });
});
