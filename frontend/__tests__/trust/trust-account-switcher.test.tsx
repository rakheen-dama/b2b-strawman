import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

const nav = vi.hoisted(() => ({ replace: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace }),
  usePathname: () => "/org/acme/trust-accounting",
  useSearchParams: () => nav.params,
}));

import { TrustAccountSwitcher } from "@/components/trust/TrustAccountSwitcher";
import { TrustPageHeader } from "@/components/trust/TrustPageHeader";
import { resolveTrustAccount } from "@/lib/trust/resolve-trust-account";
import { A, B, I, S, X } from "../helpers/trust-accounts";

const PATH = "/org/acme/trust-accounting";
const banking = (accounts = [A, B], search = {}) =>
  resolveTrustAccount(accounts, search, { kind: "banking" });
const select = () => screen.queryByTestId("trust-account-switcher");
const toggle = () => screen.queryByRole("switch", { name: "Show closed accounts" });

async function open(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole("combobox", { name: "Trust account" }));
}

describe("TrustAccountSwitcher (679A)", () => {
  afterEach(() => {
    cleanup();
    nav.replace.mockClear();
    nav.params = new URLSearchParams();
  });

  it("renders nothing with one eligible account and no closed one", () => {
    const { container } = render(<TrustAccountSwitcher resolved={banking([A, I])} />);
    expect(container).toBeEmptyDOMElement();
  });

  it("shows the account in view, named for assistive tech, without the badges in the trigger", () => {
    render(<TrustAccountSwitcher resolved={banking()} />);
    const trigger = screen.getByRole("combobox", { name: "Trust account" });
    expect(trigger).toHaveAttribute("data-testid", "trust-account-switcher");
    expect(trigger).toHaveTextContent(/^Main Trust · ••••7890$/);
    expect(toggle()).toBeNull();
  });

  it("lists each account with its label, type and Primary or Closed badge", async () => {
    const user = userEvent.setup();
    render(<TrustAccountSwitcher resolved={banking([A, B, S, X], { closed: "1" })} />);
    await open(user);
    expect((await screen.findAllByRole("option")).map((o) => o.textContent)).toEqual([
      "Main Trust · ••••7890GeneralPrimary",
      "Second Trust · ••••2222General",
      "Section Trust · ••••3333Section 86",
      "Old Trust · ••••5555GeneralClosed",
    ]);
  });

  it("breaks an unbroken account name so its badges stay inside the list (390 px)", async () => {
    const user = userEvent.setup();
    render(<TrustAccountSwitcher resolved={banking()} />);
    await open(user);
    for (const option of await screen.findAllByRole("option")) {
      expect(option).toHaveClass("wrap-anywhere");
    }
  });

  it("switches the account, keeps the filters and drops the page", async () => {
    nav.params = new URLSearchParams("page=3&dateFrom=2026-01-01");
    const user = userEvent.setup();
    render(<TrustAccountSwitcher resolved={banking()} />);
    await open(user);
    await user.click(await screen.findByRole("option", { name: /Second Trust · ••••2222/ }));
    expect(nav.replace).toHaveBeenCalledTimes(1);
    expect(nav.replace).toHaveBeenCalledWith(`${PATH}?dateFrom=2026-01-01&account=acc-b`, {
      scroll: false,
    });
  });

  it("drops the params the screen names", async () => {
    nav.params = new URLSearchParams("page=3&step=2");
    const user = userEvent.setup();
    render(<TrustAccountSwitcher resolved={banking()} paramsToDrop={["step"]} />);
    await open(user);
    await user.click(await screen.findByRole("option", { name: /Second Trust/ }));
    expect(nav.replace).toHaveBeenCalledWith(`${PATH}?page=3&account=acc-b`, { scroll: false });
  });

  it("does nothing when the account in view is chosen again", async () => {
    const user = userEvent.setup();
    render(<TrustAccountSwitcher resolved={banking()} />);
    await open(user);
    await user.click(await screen.findByRole("option", { name: /Main Trust/ }));
    expect(nav.replace).not.toHaveBeenCalled();
  });

  it("a refused switch navigates nowhere and keeps the account in view", async () => {
    const confirmSwitch = vi.fn(() => false);
    const user = userEvent.setup();
    render(<TrustAccountSwitcher resolved={banking()} confirmSwitch={confirmSwitch} />);
    await open(user);
    await user.click(await screen.findByRole("option", { name: /Second Trust/ }));
    expect(confirmSwitch).toHaveBeenCalledTimes(1);
    expect(nav.replace).not.toHaveBeenCalled();
    expect(select()).toHaveTextContent("Main Trust · ••••7890");

    confirmSwitch.mockReturnValue(true);
    await open(user);
    await user.click(await screen.findByRole("option", { name: /Second Trust/ }));
    expect(nav.replace).toHaveBeenCalledWith(`${PATH}?account=acc-b`, { scroll: false });
  });

  it("offers All banking accounts first, as account=all", async () => {
    const user = userEvent.setup();
    const resolved = resolveTrustAccount([A, B], {}, { kind: "investment-funding" });
    render(<TrustAccountSwitcher resolved={resolved} allOption />);
    await open(user);
    const options = await screen.findAllByRole("option");
    expect(options.map((o) => o.textContent)[0]).toBe("All banking accounts");
    expect(options).toHaveLength(3);
    await user.click(options[0]);
    expect(nav.replace).toHaveBeenCalledWith(`${PATH}?account=all`, { scroll: false });
  });

  it("in All banking accounts the select stays, even with one account", () => {
    const resolved = resolveTrustAccount([A], { account: "all" }, { kind: "investment-funding" });
    render(<TrustAccountSwitcher resolved={resolved} allOption />);
    expect(select()).toHaveTextContent("All banking accounts");
  });

  it("one open and one closed account: only the toggle, which lists the closed one", async () => {
    nav.params = new URLSearchParams("dateFrom=2026-01-01");
    const user = userEvent.setup();
    const { rerender } = render(<TrustAccountSwitcher resolved={banking([A, X])} />);
    expect(select()).toBeNull();
    expect(toggle()).not.toBeChecked();
    await user.click(toggle()!);
    expect(nav.replace).toHaveBeenLastCalledWith(`${PATH}?dateFrom=2026-01-01&closed=1`, {
      scroll: false,
    });

    nav.params = new URLSearchParams("dateFrom=2026-01-01&closed=1");
    rerender(<TrustAccountSwitcher resolved={banking([A, X], { closed: "1" })} />);
    expect(select()).not.toBeNull();
    expect(toggle()).toBeChecked();
    await user.click(toggle()!);
    expect(nav.replace).toHaveBeenLastCalledWith(`${PATH}?dateFrom=2026-01-01`, { scroll: false });
  });

  it("a closed account in view keeps the select", () => {
    render(<TrustAccountSwitcher resolved={banking([X], { account: "acc-x" })} />);
    expect(select()).toHaveTextContent("Old Trust · ••••5555");
  });

  it("no open account: the toggle, then the closed accounts to choose from", () => {
    const { rerender } = render(<TrustAccountSwitcher resolved={banking([X])} />);
    expect(select()).toBeNull();
    expect(toggle()).not.toBeNull();
    rerender(<TrustAccountSwitcher resolved={banking([X], { closed: "1" })} />);
    expect(select()).toHaveTextContent("Trust account");
  });
});

describe("TrustPageHeader (679A)", () => {
  afterEach(() => {
    cleanup();
    nav.replace.mockClear();
    nav.params = new URLSearchParams();
  });

  const toolbar = () => document.querySelector("[data-slot=page-header-toolbar]");
  const chip = () => screen.queryByTestId("trust-account-chip");

  it("names the account in view and hands the switcher its options", async () => {
    nav.params = new URLSearchParams("page=3&step=2");
    const user = userEvent.setup();
    render(
      <TrustPageHeader title="Trust" resolved={banking()} allOption paramsToDrop={["step"]} />
    );
    expect(screen.getByRole("heading", { level: 1, name: "Trust" })).toBeInTheDocument();
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
    await open(user);
    expect((await screen.findAllByRole("option"))[0]).toHaveTextContent("All banking accounts");
    await user.click(screen.getByRole("option", { name: /Second Trust/ }));
    expect(nav.replace).toHaveBeenCalledWith(`${PATH}?page=3&account=acc-b`, { scroll: false });
  });

  it("hands the switcher confirmSwitch (679B)", async () => {
    const confirmSwitch = vi.fn(() => false);
    const user = userEvent.setup();
    render(<TrustPageHeader title="Trust" resolved={banking()} confirmSwitch={confirmSwitch} />);
    await open(user);
    await user.click(await screen.findByRole("option", { name: /Second Trust/ }));
    expect(confirmSwitch).toHaveBeenCalledTimes(1);
    expect(nav.replace).not.toHaveBeenCalled();
  });

  it("no account in view but a closed one: the toggle without a chip", () => {
    render(<TrustPageHeader title="Trust" resolved={banking([X])} />);
    expect(chip()).toBeNull();
    expect(toggle()).toBeInTheDocument();
  });

  it("no banking account at all: no toolbar row", () => {
    render(<TrustPageHeader title="Trust" resolved={banking([I])} />);
    expect(toolbar()).toBeNull();
  });
});
