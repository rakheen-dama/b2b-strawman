import { describe, it, expect, vi, afterEach } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

/**
 * Phase 95 follow-up 8b (founder ruling 2026-12-04): since #1934 every MCP tool call and resource
 * read needs MCP_ACCESS, and MCP writes need MCP_WRITE. Owner/admin hold both; the default Member
 * role holds neither (ADR-304). A firm must be able to grant them in the UI — as rows in the role
 * dialog and the member capability override panel, and as labelled pills in the invite form.
 */

vi.mock("server-only", () => ({}));
vi.stubEnv("NEXT_PUBLIC_AUTH_MODE", "mock");

vi.mock("motion/react", () => ({
  motion: {
    div: (props: React.PropsWithChildren<Record<string, unknown>>) => {
      // eslint-disable-next-line @typescript-eslint/no-unused-vars
      const { children, initial, animate, transition, ...rest } = props;
      return <div {...rest}>{children}</div>;
    },
  },
}));

vi.mock("next/link", () => ({
  default: ({ children, href }: { children: React.ReactNode; href: string }) => (
    <a href={href}>{children}</a>
  ),
}));

const mockCreateRoleAction = vi.fn();
const mockUpdateRoleAction = vi.fn();
vi.mock("@/app/(app)/org/[slug]/settings/firm/_tabs/roles-actions", () => ({
  createRoleAction: (...args: unknown[]) => mockCreateRoleAction(...args),
  updateRoleAction: (...args: unknown[]) => mockUpdateRoleAction(...args),
  deleteRoleAction: vi.fn(),
}));

const mockAssignMemberRole = vi.fn();
const mockFetchMemberCapabilities = vi.fn();
vi.mock("@/app/(app)/org/[slug]/team/member-actions", () => ({
  assignMemberRole: (...args: unknown[]) => mockAssignMemberRole(...args),
  fetchMemberCapabilities: (...args: unknown[]) => mockFetchMemberCapabilities(...args),
  listMembers: vi.fn().mockResolvedValue([]),
}));

vi.mock("@/app/(app)/org/[slug]/team/invitation-actions", () => ({
  inviteMember: vi.fn(),
  listInvitations: vi.fn().mockResolvedValue([]),
}));

import { CapabilityProvider } from "@/lib/capabilities";
import { RoleDialog } from "@/components/roles/role-dialog";
import { MemberDetailPanel } from "@/components/team/member-detail-panel";
import { InviteMemberForm } from "@/components/team/invite-member-form";
import type { OrgRole } from "@/lib/api/org-roles";

function role(overrides: Partial<OrgRole> = {}): OrgRole {
  return {
    id: "role-x",
    name: "Role",
    slug: "role",
    description: null,
    capabilities: [],
    isSystem: false,
    memberCount: 0,
    createdAt: "2026-01-01T00:00:00Z",
    updatedAt: "2026-01-01T00:00:00Z",
    ...overrides,
  };
}

const memberRole = role({ id: "sys-member", name: "Member", slug: "member", isSystem: true });
const mcpClerk = role({
  id: "role-mcp-clerk",
  name: "MCP Clerk",
  slug: "mcp-clerk",
  capabilities: ["MCP_ACCESS", "MCP_WRITE"],
});

function asOwner(ui: React.ReactNode) {
  return render(
    <CapabilityProvider capabilities={[]} role="owner" isAdmin={false} isOwner={true}>
      {ui}
    </CapabilityProvider>
  );
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("RoleDialog — MCP access and MCP write (8b)", () => {
  it("offers both as rows with the agreed labels and descriptions", () => {
    asOwner(<RoleDialog slug="acme" open={true} onOpenChange={vi.fn()} />);

    const access = screen.getByRole("checkbox", { name: "MCP access" });
    const write = screen.getByRole("checkbox", { name: "MCP write" });
    expect(access).toHaveAttribute("data-testid", "role-capability-MCP_ACCESS");
    expect(write).toHaveAttribute("data-testid", "role-capability-MCP_WRITE");
    expect(access).not.toBeDisabled();
    expect(write).not.toBeDisabled();
    expect(
      screen.getByText(
        "Connect the firm's Claude (MCP connector) and read Kazi data, limited by this member's other permissions"
      )
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "From Claude (MCP connector): file correspondence, attach documents and propose tasks. Needs MCP access."
      )
    ).toBeInTheDocument();
  });

  it("creating a role with both sends MCP_ACCESS and MCP_WRITE", async () => {
    const user = userEvent.setup();
    mockCreateRoleAction.mockResolvedValue({ success: true });
    asOwner(<RoleDialog slug="acme" open={true} onOpenChange={vi.fn()} />);

    await user.type(screen.getByLabelText("Name"), "Claude user");
    await user.click(screen.getByRole("checkbox", { name: "MCP access" }));
    await user.click(screen.getByRole("checkbox", { name: "MCP write" }));
    await user.click(screen.getByRole("button", { name: "Create" }));

    await waitFor(() => {
      expect(mockCreateRoleAction).toHaveBeenCalledWith("acme", {
        name: "Claude user",
        description: undefined,
        capabilities: ["MCP_ACCESS", "MCP_WRITE"],
      });
    });
  });

  it("edit mode shows a held MCP grant as checked and can remove it", async () => {
    const user = userEvent.setup();
    mockUpdateRoleAction.mockResolvedValue({ success: true });
    asOwner(<RoleDialog slug="acme" role={mcpClerk} open={true} onOpenChange={vi.fn()} />);

    expect(screen.getByRole("checkbox", { name: "MCP access" })).toHaveAttribute(
      "data-state",
      "checked"
    );
    await user.click(screen.getByRole("checkbox", { name: "MCP write" }));
    await user.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => {
      expect(mockUpdateRoleAction).toHaveBeenCalledWith("acme", "role-mcp-clerk", {
        name: "MCP Clerk",
        description: undefined,
        capabilities: ["MCP_ACCESS"],
      });
    });
  });
});

describe("MemberDetailPanel — MCP access override (8b)", () => {
  const carol = { id: "m-carol", name: "Carol", email: "carol@test.com", role: "org:member" };

  it("grants MCP access to a Member as a +MCP_ACCESS override", async () => {
    const user = userEvent.setup();
    mockFetchMemberCapabilities.mockResolvedValue({
      memberId: "m-carol",
      roleName: "Member",
      roleCapabilities: [],
      overrides: [],
      effectiveCapabilities: [],
    });
    mockAssignMemberRole.mockResolvedValue({ success: true });

    asOwner(
      <MemberDetailPanel
        open={true}
        onOpenChange={vi.fn()}
        member={carol}
        roles={[memberRole, mcpClerk]}
        slug="acme"
      />
    );

    const access = await screen.findByRole("checkbox", { name: "MCP access" });
    const write = screen.getByRole("checkbox", { name: "MCP write" });
    expect(access).toHaveAttribute("data-testid", "member-capability-MCP_ACCESS");
    expect(access).toHaveAttribute("data-state", "unchecked");
    expect(write).toHaveAttribute("data-state", "unchecked");

    await user.click(access);
    expect(access).toHaveAttribute("data-state", "checked");
    await user.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => {
      expect(mockAssignMemberRole).toHaveBeenCalledWith("acme", "m-carol", "sys-member", [
        "+MCP_ACCESS",
      ]);
    });
  });

  it("revokes a held MCP write override back to the role default", async () => {
    const user = userEvent.setup();
    mockFetchMemberCapabilities.mockResolvedValue({
      memberId: "m-carol",
      roleName: "Member",
      roleCapabilities: [],
      overrides: ["+MCP_ACCESS", "+MCP_WRITE"],
      effectiveCapabilities: ["MCP_ACCESS", "MCP_WRITE"],
    });
    mockAssignMemberRole.mockResolvedValue({ success: true });

    asOwner(
      <MemberDetailPanel
        open={true}
        onOpenChange={vi.fn()}
        member={carol}
        roles={[memberRole, mcpClerk]}
        slug="acme"
      />
    );

    const write = await screen.findByRole("checkbox", { name: "MCP write" });
    expect(write).toHaveAttribute("data-state", "checked");
    await user.click(write);
    await user.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => {
      expect(mockAssignMemberRole).toHaveBeenCalledWith("acme", "m-carol", "sys-member", [
        "+MCP_ACCESS",
      ]);
    });
  });
});

describe("InviteMemberForm — MCP capability pills (8b)", () => {
  it("labels MCP_ACCESS and MCP_WRITE on a custom role's capability summary", async () => {
    const user = userEvent.setup();
    asOwner(
      <InviteMemberForm maxMembers={10} currentMembers={2} orgSlug="acme" roles={[mcpClerk]} />
    );

    await user.click(screen.getByRole("combobox"));
    await user.click(screen.getByTestId("role-option-role-mcp-clerk"));

    const pills = screen
      .getAllByText(/^MCP (access|write)$/)
      .map((el) => el.closest('[data-slot="badge"]'));
    expect(pills).toHaveLength(2);
    for (const pill of pills) {
      expect(pill).not.toBeNull();
    }
    expect(within(pills[0] as HTMLElement).getByText("MCP access")).toBeInTheDocument();
    expect(within(pills[1] as HTMLElement).getByText("MCP write")).toBeInTheDocument();
  });
});
