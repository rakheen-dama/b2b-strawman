import { Scale, Shield, Bell } from "lucide-react";
import { PageHeader } from "@b2mash/ui/page-header";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { Badge } from "@b2mash/ui/badge";
import { SettingsSection } from "@/components/settings/settings-section";
import { Section866Advisory } from "@/components/trust/Section866Advisory";
import { AddTrustAccountButton } from "@/components/trust/AddTrustAccountButton";
import { TrustAccountsList } from "@/components/trust/TrustAccountsList";
import { trustAccountLabel } from "@/lib/trust/account-label";
import type { TrustAccount } from "@/lib/types/trust";

/**
 * Fees & Trust › Trust accounting tab (Phase 87 S9, ADR-341) — the former trust-accounting settings
 * page's loader. The trust_accounting module gate is the tab's `requiredModule` (resolved by the
 * family seam), so the former page's notFound() module guard is gone: inside a tab it would 404 the
 * whole /settings/fees page (§12.7.4 — never a 404).
 */
export async function renderTrustAccountingTab() {
  // Permission guard (defence in depth — the tab is adminOnly)
  const caps = await fetchMyCapabilities();
  if (!caps.isAdmin && !caps.isOwner) {
    return (
      <div className="space-y-8">
        <PageHeader title="Trust accounting" />
        <p className="text-muted-foreground">
          You do not have permission to manage trust accounting settings.
        </p>
      </div>
    );
  }

  const canManage = caps.isAdmin || caps.isOwner || caps.capabilities.includes("MANAGE_TRUST");

  // Fetch trust accounts, closed ones included (678A)
  let trustAccounts: TrustAccount[] = [];
  try {
    trustAccounts = await fetchTrustAccounts({ includeClosed: true });
  } catch {
    // Non-fatal: show empty state
  }
  const activeAccounts = trustAccounts.filter((a) => a.status === "ACTIVE");

  return (
    <div className="space-y-8" data-testid="trust-settings-page">
      <PageHeader
        title="Trust accounting"
        description="Manage trust accounts, approval settings, and reminder configuration."
      />

      {/* Trust Accounts Section */}
      <SettingsSection
        data-testid="trust-accounts-section"
        title={
          <span className="inline-flex items-center gap-3">
            <Scale className="text-muted-foreground size-5" />
            Trust Accounts
          </span>
        }
        description="Manage your firm's trust bank accounts"
        actions={<AddTrustAccountButton accounts={trustAccounts} />}
      >
        <TrustAccountsList accounts={trustAccounts} canManage={canManage} />
        {trustAccounts.length > 0 && (
          <Section866Advisory className="mt-4" data-testid="section-86-6-settings-advisory" />
        )}
      </SettingsSection>

      {/* Approval Settings Section */}
      <SettingsSection
        data-testid="approval-settings-section"
        title={
          <span className="inline-flex items-center gap-3">
            <Shield className="text-muted-foreground size-5" />
            Approval Settings
          </span>
        }
        description="Configure transaction approval requirements"
      >
        <div className="space-y-4">
          {activeAccounts.length === 0 ? (
            <p className="text-muted-foreground text-sm">
              Add a trust account to configure approval settings.
            </p>
          ) : (
            activeAccounts.map((account) => (
              <div
                key={account.id}
                className="border-border flex items-center justify-between rounded-lg border p-4"
              >
                <div>
                  <p className="text-foreground font-medium">{trustAccountLabel(account)}</p>
                  <p className="text-muted-foreground text-sm">
                    {account.requireDualApproval ? "Dual approval required" : "Single approval"}
                    {account.paymentApprovalThreshold != null &&
                      ` above ${new Intl.NumberFormat("en-ZA", { style: "currency", currency: "ZAR", minimumFractionDigits: 0 }).format(account.paymentApprovalThreshold)}`}
                  </p>
                </div>
                <Badge variant={account.requireDualApproval ? "warning" : "neutral"}>
                  {account.requireDualApproval ? "Dual" : "Single"}
                </Badge>
              </div>
            ))
          )}
        </div>
      </SettingsSection>

      {/* Reminder Settings Section */}
      <SettingsSection
        data-testid="reminder-settings-section"
        title={
          <span className="inline-flex items-center gap-3">
            <Bell className="text-muted-foreground size-5" />
            Reminder Settings
          </span>
        }
        description="Configure trust-related notification reminders"
      >
        <div className="space-y-3 text-sm">
          <div className="border-border flex items-center justify-between rounded-lg border p-4">
            <div>
              <p className="text-foreground font-medium">Low Balance Alert</p>
              <p className="text-muted-foreground">
                Notify when a client&apos;s trust balance drops below a threshold
              </p>
            </div>
            <Badge variant="neutral">Configured per account</Badge>
          </div>
          <div className="border-border flex items-center justify-between rounded-lg border p-4">
            <div>
              <p className="text-foreground font-medium">Reconciliation Due</p>
              <p className="text-muted-foreground">
                Remind to complete monthly bank reconciliation
              </p>
            </div>
            <Badge variant="neutral">Monthly</Badge>
          </div>
          <div className="border-border flex items-center justify-between rounded-lg border p-4">
            <div>
              <p className="text-foreground font-medium">Investment Maturity</p>
              <p className="text-muted-foreground">Alert before fixed deposits mature</p>
            </div>
            <Badge variant="neutral">7 days before</Badge>
          </div>
        </div>
      </SettingsSection>
    </div>
  );
}
