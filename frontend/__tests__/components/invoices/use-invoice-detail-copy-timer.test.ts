import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { act, cleanup, renderHook } from "@testing-library/react";
import { useInvoiceDetail } from "@/components/invoices/use-invoice-detail";
import type { InvoiceResponse } from "@/lib/types";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
}));

vi.mock("@/app/(app)/org/[slug]/invoices/invoice-crud-actions", () => ({
  fetchInvoice: vi.fn(),
  updateInvoice: vi.fn(),
  deleteInvoice: vi.fn(),
  addLineItem: vi.fn(),
  updateLineItem: vi.fn(),
  deleteLineItem: vi.fn(),
}));

vi.mock("@/app/(app)/org/[slug]/invoices/invoice-payment-actions", () => ({
  approveInvoice: vi.fn(),
  sendInvoice: vi.fn(),
  recordPayment: vi.fn(),
  voidInvoice: vi.fn(),
  refreshPaymentLink: vi.fn(),
}));

const SENT_WITH_LINK = {
  id: "inv-1",
  clientId: "c1",
  status: "SENT",
  currency: "ZAR",
  taxAmount: 0,
  lines: [],
  payments: [],
  taxBreakdown: [],
  hasPerLineTax: false,
  paymentUrl: "https://checkout.example.com/pay/cs_1",
} as unknown as InvoiceResponse;

function renderDetail() {
  return renderHook(() =>
    useInvoiceDetail({ initialInvoice: SENT_WITH_LINK, slug: "acme", taxRates: [] })
  );
}

// F-682A-8: the "Copied" flash timer outlived the component, so on a slow CI runner it fired
// after the test environment was torn down and failed the run with every test green.
describe("useInvoiceDetail — copy payment link flash timer", () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText: vi.fn().mockResolvedValue(undefined) },
      configurable: true,
    });
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  it("shows Copied, then clears it after 2 s", async () => {
    const { result } = renderDetail();

    await act(async () => result.current.handleCopyPaymentLink());
    expect(navigator.clipboard.writeText).toHaveBeenCalledWith(SENT_WITH_LINK.paymentUrl);
    expect(result.current.copied).toBe(true);

    act(() => vi.advanceTimersByTime(2000));
    expect(result.current.copied).toBe(false);
  });

  it("leaves no timer running once the page unmounts before the 2 s are up", async () => {
    const { result, unmount } = renderDetail();

    await act(async () => result.current.handleCopyPaymentLink());
    expect(vi.getTimerCount()).toBe(1);

    unmount();

    expect(vi.getTimerCount()).toBe(0);
  });

  it("restarts the 2 s on a second copy instead of stacking timers", async () => {
    const { result } = renderDetail();

    await act(async () => result.current.handleCopyPaymentLink());
    act(() => vi.advanceTimersByTime(1500));
    await act(async () => result.current.handleCopyPaymentLink());
    expect(vi.getTimerCount()).toBe(1);

    // the first copy's 2 s are up, but the second copy's are not
    act(() => vi.advanceTimersByTime(600));
    expect(result.current.copied).toBe(true);

    act(() => vi.advanceTimersByTime(1400));
    expect(result.current.copied).toBe(false);
  });
});
