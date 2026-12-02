import { describe, it, expect, vi, afterEach } from "vitest";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { EntityPicker } from "@/components/reports/entity-picker";
import { fetchEntityOptionsAction } from "@/app/(app)/org/[slug]/reports/[reportSlug]/actions";

vi.mock("server-only", () => ({}));
vi.mock("@/app/(app)/org/[slug]/reports/[reportSlug]/actions", () => ({
  fetchEntityOptionsAction: vi.fn().mockResolvedValue({ data: [] }),
}));

// G89-F19: the Section 35 / trust report pickers said "Select a trustaccount..." — the raw
// camelCase entity type lower-cased, with three dots instead of an ellipsis.
describe("EntityPicker placeholder", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("splits a camelCase entity type into words", () => {
    render(<EntityPicker entityType="trustAccount" value="" onChange={vi.fn()} />);

    expect(screen.getByRole("combobox")).toHaveTextContent("Select a trust account…");
    expect(screen.queryByText(/trustaccount/i)).not.toBeInTheDocument();
  });

  it("keeps the legal noun for core entity types", () => {
    render(<EntityPicker entityType="project" value="" onChange={vi.fn()} />);

    expect(screen.getByRole("combobox")).toHaveTextContent("Select a matter…");
  });
});

// Phase 95 682A (§20.3.10, X3): an optional trust account parameter with an allOption offers the
// firm-wide choice as the picker's empty choice.
describe("EntityPicker all option", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  const options = [
    { id: "acc-a", label: "Main Trust · ••••7890", secondaryLabel: "Standard Bank" },
    { id: "acc-x", label: "Old Trust · ••••5555 (Closed)", secondaryLabel: "Standard Bank" },
  ];

  it("shows the all-option label while nothing is chosen, and offers it first", async () => {
    vi.mocked(fetchEntityOptionsAction).mockResolvedValueOnce({ data: options });
    const onChange = vi.fn();
    render(
      <EntityPicker
        entityType="trustAccount"
        value=""
        onChange={onChange}
        allLabel="All banking accounts"
      />
    );

    const trigger = screen.getByRole("combobox");
    expect(trigger).toHaveTextContent("All banking accounts");
    expect(trigger).not.toHaveTextContent("Select a trust account…");

    await userEvent.setup().click(trigger);
    await waitFor(() =>
      expect(screen.getByText("Old Trust · ••••5555 (Closed)")).toBeInTheDocument()
    );
    const items = screen.getAllByRole("option");
    expect(items[0]).toHaveTextContent("All banking accounts");
    expect(items[1]).toHaveTextContent("Main Trust · ••••7890");

    await userEvent.setup().click(items[0]);
    expect(onChange).toHaveBeenCalledWith("");
  });

  it("names the chosen account, not the all option, once one is chosen", async () => {
    vi.mocked(fetchEntityOptionsAction).mockResolvedValueOnce({ data: options });
    render(
      <EntityPicker
        entityType="trustAccount"
        value="acc-a"
        onChange={vi.fn()}
        allLabel="All trust accounts"
      />
    );

    const trigger = screen.getByRole("combobox");
    await userEvent.setup().click(trigger);
    await waitFor(() => expect(trigger).toHaveTextContent("Main Trust · ••••7890"));
    expect(trigger).not.toHaveTextContent("All trust accounts");
  });

  it("offers no all item without an all-option label (a required parameter)", async () => {
    vi.mocked(fetchEntityOptionsAction).mockResolvedValueOnce({ data: options });
    render(<EntityPicker entityType="trustAccount" value="" onChange={vi.fn()} />);

    const trigger = screen.getByRole("combobox");
    expect(trigger).toHaveTextContent("Select a trust account…");
    await userEvent.setup().click(trigger);
    await waitFor(() => expect(screen.getAllByRole("option")).toHaveLength(2));
    expect(screen.queryByText("All banking accounts")).not.toBeInTheDocument();
    expect(screen.queryByText("All trust accounts")).not.toBeInTheDocument();
  });
});
