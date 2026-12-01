"use client";

import { useCallback, useState } from "react";
import useSWR, { useSWRConfig } from "swr";
import { ModuleGate } from "@/components/module-gate";
import { useOrgProfile } from "@/lib/org-profile";
import { Card, CardHeader, CardTitle, CardContent } from "@b2mash/ui/card";
import { Button } from "@b2mash/ui/button";
import { Badge } from "@b2mash/ui/badge";
import {
  Scale,
  ArrowDownLeft,
  ArrowUpRight,
  ArrowLeftRight,
  Loader2,
  AlertTriangle,
  Lock,
} from "lucide-react";
import { RecordDepositDialog } from "@/components/trust/RecordDepositDialog";
import { RecordPaymentDialog } from "@/components/trust/RecordPaymentDialog";
import { RecordFeeTransferDialog } from "@/components/trust/RecordFeeTransferDialog";
import { LedgerTotalsBreakdown } from "@/components/trust/ledger-totals-breakdown";
import { TRUST_LOCKED_REASON } from "@/components/documents/trust-locked-download";
import { useCapabilities } from "@/lib/capabilities";
import {
  fetchMatterTrustBalance,
  fetchTrustAccounts,
} from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { fetchClientLedger } from "@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
import type { WidgetResult } from "@/lib/dashboard-home";
import type {
  MatterStatus,
  MatterTrustBalance,
  TrustAccount,
  ClientLedgerCard as ClientLedgerCardType,
} from "@/lib/types";

/**
 * Founder ruling 2026-11-29: a CLOSED or ARCHIVED matter takes no trust money until it is reopened
 * (the backend refuses every trust posting for it); its Trust tab offers no posting actions and
 * says how to unlock them.
 */
const LOCKED_MATTER_NOTE: Partial<Record<MatterStatus, string>> = {
  CLOSED: "This matter is closed. Reopen it to post trust money to it.",
  ARCHIVED: "This matter is archived. Restore it to post trust money to it.",
};

interface TrustBalanceCardProps {
  customerId: string;
  trustAccountId?: string;
  projectId?: string;
  slug: string;
  showQuickActions?: boolean;
  /** Matter mode: the matter's status; CLOSED or ARCHIVED hides the quick actions. */
  projectStatus?: MatterStatus;
}

function formatCurrency(amount: number): string {
  return new Intl.NumberFormat("en-ZA", {
    style: "currency",
    currency: "ZAR",
    minimumFractionDigits: 2,
  }).format(amount);
}

interface QuickActionsProps {
  account: PostingAccount;
  slug: string;
  customerId: string;
  clientName: string;
  projectId?: string;
  lockedThrough: string | null;
  onSuccess: () => void;
}

/** The card's posting buttons and their dialogs, on one account. */
function QuickActions({
  account,
  slug,
  customerId,
  clientName,
  projectId,
  lockedThrough,
  onSuccess,
}: QuickActionsProps) {
  const [depositOpen, setDepositOpen] = useState(false);
  const [paymentOpen, setPaymentOpen] = useState(false);
  const [feeTransferOpen, setFeeTransferOpen] = useState(false);
  const customers = [{ id: customerId, name: clientName, email: "" }];

  return (
    <div className="flex flex-wrap gap-2 border-t border-slate-200 pt-2 dark:border-slate-800">
      <Button variant="outline" size="sm" onClick={() => setDepositOpen(true)}>
        <ArrowDownLeft className="mr-1.5 size-3.5" />
        Record Deposit
      </Button>
      <Button variant="outline" size="sm" onClick={() => setPaymentOpen(true)}>
        <ArrowUpRight className="mr-1.5 size-3.5" />
        Record Payment
      </Button>
      <Button variant="outline" size="sm" onClick={() => setFeeTransferOpen(true)}>
        <ArrowLeftRight className="mr-1.5 size-3.5" />
        Fee Transfer
      </Button>

      <RecordDepositDialog
        account={account}
        slug={slug}
        open={depositOpen}
        onOpenChange={setDepositOpen}
        lockedThrough={lockedThrough}
        onSuccess={onSuccess}
        customers={customers}
        defaultCustomerId={customerId}
        defaultProjectId={projectId}
      />
      <RecordPaymentDialog
        account={account}
        open={paymentOpen}
        onOpenChange={setPaymentOpen}
        lockedThrough={lockedThrough}
        onSuccess={onSuccess}
        customers={customers}
        defaultCustomerId={customerId}
        defaultProjectId={projectId}
      />
      <RecordFeeTransferDialog
        account={account}
        open={feeTransferOpen}
        onOpenChange={setFeeTransferOpen}
        lockedThrough={lockedThrough}
        onSuccess={onSuccess}
      />
    </div>
  );
}

export function TrustBalanceCard({
  customerId,
  trustAccountId,
  projectId,
  slug,
  showQuickActions = false,
  projectStatus,
}: TrustBalanceCardProps) {
  const { isModuleEnabled } = useOrgProfile();
  const moduleEnabled = isModuleEnabled("trust_accounting");
  const { mutate: globalMutate } = useSWRConfig();
  // G89-F64: every endpoint below needs VIEW_TRUST. Without it the server actions threw on the
  // backend's 403 (a 500 to the browser) and the card then claimed no trust account existed.
  const { hasCapability } = useCapabilities();
  const canViewTrust = hasCapability("VIEW_TRUST");

  // Fetch only with the trust module on and VIEW_TRUST held (else the backend answers 403)
  const trustReadable = moduleEnabled && canViewTrust;

  // The accounts list (shared SWR key): it resolves the primary when no trustAccountId is passed,
  // and always supplies the resolved account's lockedThrough (650D)
  const accountsCacheKey = trustReadable ? `trust-accounts-${slug}` : null;
  const { data: accounts, isLoading: accountsLoading } = useSWR<TrustAccount[]>(
    accountsCacheKey,
    () => fetchTrustAccounts()
  );

  const resolvedAccountId =
    trustAccountId ??
    accounts?.find((a) => a.isPrimary && a.status === "ACTIVE")?.id ??
    accounts?.[0]?.id;
  // 650D: the posting dialogs warn on a date on or before the resolved account's latest locked
  // list — a passed-in trustAccountId included.
  // 679B: the dialogs name the account they post to, so an account the list does not have (its read
  // failed) offers no posting.
  const resolvedAccount = accounts?.find((a) => a.id === resolvedAccountId);
  const lockedThrough = resolvedAccount?.lockedThrough ?? null;

  // Fetch client ledger for this customer
  const ledgerCacheKey =
    trustReadable && resolvedAccountId
      ? `trust-ledger-${slug}-${resolvedAccountId}-${customerId}`
      : null;
  const {
    data: ledger,
    isLoading: ledgerLoading,
    error: ledgerError,
  } = useSWR<ClientLedgerCardType>(ledgerCacheKey, () =>
    fetchClientLedger(resolvedAccountId!, customerId)
  );

  // Matter mode (G89-F14): on a matter's Trust tab the primary figure is the matter's own
  // sub-ledger — the same source as the closure gate and the Overview tile — not the client card.
  const isMatterMode = Boolean(projectId);
  const lockedNote = isMatterMode && projectStatus ? LOCKED_MATTER_NOTE[projectStatus] : undefined;
  const matterCacheKey =
    trustReadable && projectId ? `matter-trust-balance-${slug}-${projectId}` : null;
  const {
    data: matterResult,
    isLoading: matterLoading,
    error: matterFetchError,
  } = useSWR<WidgetResult<MatterTrustBalance>>(matterCacheKey, () =>
    fetchMatterTrustBalance(projectId!)
  );
  const matterError =
    isMatterMode && (Boolean(matterFetchError) || (matterResult && matterResult.state !== "ok"));

  // The figure the card is about: the matter balance on a matter, the client card otherwise
  const primaryBalance = isMatterMode
    ? matterResult?.state === "ok"
      ? matterResult.data.balance
      : undefined
    : ledger?.balance;

  const isLoading = accountsLoading || ledgerLoading || matterLoading;
  // The data states below render only once loading ends, and never without VIEW_TRUST
  const settled = canViewTrust && !isLoading;
  // In matter mode the client card only feeds the secondary line: its failure drops that line
  // (rendered only when `ledger` is present) instead of blanking the card (PR #1746 review).
  const loadError = isMatterMode ? matterError : Boolean(ledgerError);

  // Revalidate SWR caches after a successful transaction mutation
  const handleMutationSuccess = useCallback(() => {
    if (ledgerCacheKey) globalMutate(ledgerCacheKey);
    if (accountsCacheKey) globalMutate(accountsCacheKey);
    if (matterCacheKey) globalMutate(matterCacheKey);
  }, [globalMutate, ledgerCacheKey, accountsCacheKey, matterCacheKey]);

  return (
    <ModuleGate module="trust_accounting">
      <Card data-testid="trust-balance-card">
        <CardHeader>
          <div className="flex items-center gap-3">
            <Scale className="size-5 text-slate-400" />
            <CardTitle>Trust Balance</CardTitle>
            {primaryBalance !== undefined && primaryBalance > 0 && (
              <Badge variant="success">Funds Held</Badge>
            )}
            {primaryBalance === 0 && <Badge variant="neutral">No Funds</Badge>}
            {primaryBalance !== undefined && primaryBalance < 0 && (
              <Badge variant="destructive">Overdrawn</Badge>
            )}
          </div>
        </CardHeader>
        <CardContent>
          {!canViewTrust && (
            <p className="text-muted-foreground text-sm" data-testid="trust-balance-locked">
              {TRUST_LOCKED_REASON}
            </p>
          )}

          {isLoading && (
            <div className="flex items-center gap-2 text-sm text-slate-500">
              <Loader2 className="size-4 animate-spin" />
              Loading trust balance...
            </div>
          )}

          {settled && loadError && (
            <div className="flex items-center gap-2 text-sm text-slate-500">
              <AlertTriangle className="size-4 text-slate-400" />
              Unable to load trust balance
            </div>
          )}

          {settled && !loadError && !resolvedAccountId && (
            <p className="text-muted-foreground text-sm">
              No trust account configured. Set up a trust account in settings to track client funds.
            </p>
          )}

          {settled && !loadError && resolvedAccountId && primaryBalance === undefined && (
            <p className="text-muted-foreground text-sm">
              No trust transactions recorded for this client yet.
            </p>
          )}

          {settled && !loadError && resolvedAccountId && primaryBalance !== undefined && (
            <div className="space-y-4">
              <div
                className="text-3xl font-semibold text-slate-950 dark:text-slate-50"
                data-testid="trust-balance-primary"
              >
                {formatCurrency(primaryBalance)}
              </div>

              {isMatterMode && ledger && (
                <p
                  className="text-sm text-slate-500 dark:text-slate-400"
                  data-testid="trust-balance-client-line"
                >
                  {ledger.clientName} — trust balance across all matters:{" "}
                  <span className="font-medium text-slate-700 tabular-nums dark:text-slate-300">
                    {formatCurrency(ledger.balance)}
                  </span>
                </p>
              )}

              {/* The posted totals that make up the client balance (G89-F13); client mode only */}
              {!isMatterMode && ledger && (
                <>
                  <LedgerTotalsBreakdown ledger={ledger} />
                  {ledger.lastTransactionDate && (
                    <p className="text-xs text-slate-400 dark:text-slate-500">
                      Last transaction:{" "}
                      {new Date(ledger.lastTransactionDate).toLocaleDateString("en-ZA")}
                    </p>
                  )}
                </>
              )}

              {showQuickActions && !lockedNote && resolvedAccount && ledger && (
                // Keyed: another account after a revalidation closes a dialog opened on the one
                // before. Field by field: the dialogs take no account number.
                <QuickActions
                  key={resolvedAccount.id}
                  account={{
                    id: resolvedAccount.id,
                    accountName: resolvedAccount.accountName,
                    accountNumberLast4: resolvedAccount.accountNumberLast4,
                  }}
                  slug={slug}
                  customerId={customerId}
                  clientName={ledger.clientName}
                  projectId={projectId}
                  lockedThrough={lockedThrough}
                  onSuccess={handleMutationSuccess}
                />
              )}
            </div>
          )}

          {settled && lockedNote && (
            <div
              data-testid="trust-matter-closed-note"
              className="mt-4 flex items-center gap-2 rounded-lg border border-slate-300 bg-slate-100 px-4 py-3 dark:border-slate-700 dark:bg-slate-900"
            >
              <Lock className="size-4 shrink-0 text-slate-500 dark:text-slate-400" aria-hidden />
              <p className="text-sm font-medium text-slate-700 dark:text-slate-300">{lockedNote}</p>
            </div>
          )}
        </CardContent>
      </Card>
    </ModuleGate>
  );
}
