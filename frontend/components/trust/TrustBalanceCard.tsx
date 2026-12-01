"use client";

import { useCallback, useId, useState } from "react";
import useSWR, { useSWRConfig } from "swr";
import { ModuleGate } from "@/components/module-gate";
import { useOrgProfile } from "@/lib/org-profile";
import { Card, CardHeader, CardTitle, CardContent } from "@b2mash/ui/card";
import { Button } from "@b2mash/ui/button";
import { Badge } from "@b2mash/ui/badge";
import { Label } from "@b2mash/ui/label";
import {
  Scale,
  ArrowDownLeft,
  ArrowUpRight,
  ArrowLeftRight,
  Loader2,
  AlertTriangle,
  Lock,
} from "lucide-react";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { RecordDepositDialog } from "@/components/trust/RecordDepositDialog";
import { RecordPaymentDialog } from "@/components/trust/RecordPaymentDialog";
import { RecordFeeTransferDialog } from "@/components/trust/RecordFeeTransferDialog";
import { LedgerTotalsBreakdown } from "@/components/trust/ledger-totals-breakdown";
import { TrustBalanceRows, type TrustBalanceRow } from "@/components/trust/trust-balance-rows";
import { TRUST_LOCKED_REASON } from "@/components/documents/trust-locked-download";
import { useCapabilities } from "@/lib/capabilities";
import {
  fetchMatterTrustBalance,
  fetchTrustAccounts,
} from "@/app/(app)/org/[slug]/trust-accounting/actions";
import {
  fetchClientLedger,
  fetchClientsTrustBalances,
} from "@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions";
import { formatCurrency } from "@/lib/format";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { defaultPostingAccount } from "@/lib/trust/default-posting-account";
import {
  isBankingAccount,
  toPostingAccount,
  type PostingAccount,
} from "@/lib/trust/resolve-trust-account";
import type { WidgetResult } from "@/lib/dashboard-home";
import type {
  MatterStatus,
  MatterTrustBalance,
  TrustAccount,
  ClientLedgerCard as ClientLedgerCardType,
  ClientTrustBalances,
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

interface Client {
  id: string;
  name: string;
}

interface TrustBalanceCardProps {
  /** The client the tab is about; on a matter, every client of the matter. At least one. */
  clients: Client[];
  projectId?: string;
  slug: string;
  showQuickActions?: boolean;
  /** Matter mode: the matter's status; CLOSED or ARCHIVED hides the quick actions. */
  projectStatus?: MatterStatus;
}

interface QuickActionsProps {
  account: PostingAccount;
  slug: string;
  client: Client;
  projectId?: string;
  lockedThrough: string | null;
  onSuccess: () => void;
}

/** The card's posting buttons and their dialogs, for one client on one account. */
function QuickActions({
  account,
  slug,
  client,
  projectId,
  lockedThrough,
  onSuccess,
}: QuickActionsProps) {
  const [depositOpen, setDepositOpen] = useState(false);
  const [paymentOpen, setPaymentOpen] = useState(false);
  const [feeTransferOpen, setFeeTransferOpen] = useState(false);
  const customers = [{ ...client, email: "" }];

  return (
    <div className="flex flex-wrap gap-2">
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
        defaultCustomerId={client.id}
        defaultProjectId={projectId}
      />
      <RecordPaymentDialog
        account={account}
        open={paymentOpen}
        onOpenChange={setPaymentOpen}
        lockedThrough={lockedThrough}
        onSuccess={onSuccess}
        customers={customers}
        defaultCustomerId={client.id}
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

function clientRows(held: ClientTrustBalances | undefined): TrustBalanceRow[] {
  if (!held) return [];
  return held.accounts.map((row) => ({
    ...row,
    clientId: held.clientId,
    closed: row.status === "CLOSED",
    hasLedger: isBankingAccount(row),
  }));
}

/** The client is named when the matter or its money is of more than one. */
function matterRows(matter: MatterTrustBalance | undefined, clients: Client[]): TrustBalanceRow[] {
  const held = matter?.accounts ?? [];
  const named = new Set([...clients.map((c) => c.id), ...held.map((r) => r.clientId)]).size > 1;
  return held.map((row) => ({
    ...row,
    clientName: named ? row.clientName : undefined,
    hasLedger: true,
  }));
}

interface ChooserProps {
  label: string;
  help?: string;
  value: string;
  options: { id: string; label: string }[];
  onChange: (id: string) => void;
  testId: string;
}

function Chooser({ label, help, value, options, onChange, testId }: ChooserProps) {
  const id = useId();
  return (
    <div className="min-w-0 space-y-1">
      <Label htmlFor={id}>{label}</Label>
      <Select value={value} onValueChange={onChange}>
        <SelectTrigger
          id={id}
          size="sm"
          // A long name wraps: cut off, it would lose the account's last four digits
          className="max-w-full min-w-0 py-1 text-left wrap-anywhere whitespace-normal data-[size=sm]:h-auto data-[size=sm]:min-h-8 *:data-[slot=select-value]:line-clamp-none"
          aria-describedby={help ? `${id}-help` : undefined}
          data-testid={testId}
        >
          <SelectValue />
        </SelectTrigger>
        <SelectContent
          position="popper"
          align="start"
          className="max-w-(--radix-select-content-available-width)"
        >
          {options.map((option) => (
            // An unbroken name must not push out of the list (390 px)
            <SelectItem key={option.id} value={option.id} className="wrap-anywhere">
              {option.label}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
      {help && (
        <p id={`${id}-help`} className="text-muted-foreground text-xs">
          {help}
        </p>
      )}
    </div>
  );
}

export function TrustBalanceCard({
  clients,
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
  const [picked, setPicked] = useState<{ clientId: string; accountId?: string } | null>(null);

  // Fetch only with the trust module on and VIEW_TRUST held (else the backend answers 403)
  const trustReadable = moduleEnabled && canViewTrust;
  const isMatterMode = Boolean(projectId);
  const [firstClient] = clients;

  // The accounts to post to, with their lockedThrough (650D)
  const accountsCacheKey = trustReadable ? `trust-accounts-${slug}` : null;
  const {
    data: accounts,
    isLoading: accountsLoading,
    error: accountsError,
  } = useSWR<TrustAccount[]>(accountsCacheKey, () => fetchTrustAccounts());

  // What is held for each client across accounts (681A): the figure and the rows in client mode, a
  // line per client on a matter.
  const balancesCacheKey = trustReadable
    ? `client-trust-balances-${slug}-${clients.map((c) => c.id).join(",")}`
    : null;
  const {
    data: balances,
    isLoading: balancesLoading,
    error: balancesError,
  } = useSWR<Record<string, WidgetResult<ClientTrustBalances>>>(balancesCacheKey, async () => {
    const results = await fetchClientsTrustBalances(clients.map((c) => c.id));
    // Thrown, so that SWR reads it again; a matter keeps the lines that were read
    if (!isMatterMode && results[firstClient.id].state === "error") throw new Error("Read failed");
    return results;
  });

  // Matter mode (G89-F14): on a matter's Trust tab the primary figure is the matter's own
  // sub-ledger — the same source as the closure gate and the Overview tile — not the client's.
  const lockedNote = isMatterMode && projectStatus ? LOCKED_MATTER_NOTE[projectStatus] : undefined;
  const matterCacheKey =
    trustReadable && projectId ? `matter-trust-balance-${slug}-${projectId}` : null;
  const {
    data: matterResult,
    isLoading: matterLoading,
    error: matterError,
  } = useSWR<WidgetResult<MatterTrustBalance>>(matterCacheKey, () =>
    fetchMatterTrustBalance(projectId!)
  );

  const clientResult = isMatterMode || balancesError ? undefined : balances?.[firstClient.id];
  const matter = matterResult?.state === "ok" ? matterResult.data : undefined;
  const clientHeld = clientResult?.state === "ok" ? clientResult.data : undefined;

  // The figure the card is about: the matter balance on a matter, the client's total otherwise
  const primaryBalance = isMatterMode ? matter?.balance : clientHeld?.totalHeld;
  const currency = matter?.currency ?? clientHeld?.currency;
  const rows = isMatterMode ? matterRows(matter, clients) : clientRows(clientHeld);

  // One account: its ledger card's posted totals are the client's (G89-F13)
  const ledgerAccountId =
    clientHeld?.accounts.length === 1 ? clientHeld.accounts[0].trustAccountId : null;
  const ledgerCacheKey = ledgerAccountId
    ? `trust-ledger-${slug}-${ledgerAccountId}-${firstClient.id}`
    : null;
  const { data: ledger } = useSWR<ClientLedgerCardType>(ledgerCacheKey, () =>
    fetchClientLedger(ledgerAccountId!, firstClient.id)
  );
  const lastTransactionDate = clientHeld?.accounts
    .flatMap((row) => row.lastTransactionDate ?? [])
    .sort()
    .at(-1);

  // In matter mode the clients' balances only feed the secondary lines: the card does not wait for
  // them, and their failure drops those lines instead of blanking it (PR #1746 review).
  const isLoading =
    accountsLoading || matterLoading || (!isMatterMode && balancesLoading && !balancesError);
  const primaryResult = isMatterMode ? matterResult : clientResult;
  const loadError =
    Boolean(isMatterMode ? matterError : balancesError) ||
    (primaryResult !== undefined && primaryResult.state !== "ok");
  // The data states below render only once loading ends, and never without VIEW_TRUST
  const settled = canViewTrust && !isLoading;
  const noAccount = !accountsError && !accounts?.length && rows.length === 0;

  // What a posting is for. A choice stands until its client changes or its account can no longer be
  // posted to; until then the account holding the client's money (on the matter) is offered.
  const client = clients.find((c) => c.id === picked?.clientId) ?? firstClient;
  const eligible = (accounts ?? []).filter((a) => a.status === "ACTIVE" && isBankingAccount(a));
  const heldByAccount = new Map(
    rows.filter((r) => r.clientId === client.id).map((r) => [r.trustAccountId, r.totalHeld])
  );
  const pickedAccount =
    picked?.clientId === client.id ? eligible.find((a) => a.id === picked.accountId) : undefined;
  const account = pickedAccount ?? defaultPostingAccount(eligible, heldByAccount);
  const canPost = showQuickActions && hasCapability("MANAGE_TRUST") && !lockedNote;

  // Revalidate SWR caches after a successful transaction mutation
  const handleMutationSuccess = useCallback(() => {
    for (const key of [accountsCacheKey, balancesCacheKey, matterCacheKey, ledgerCacheKey]) {
      if (key) globalMutate(key);
    }
  }, [globalMutate, accountsCacheKey, balancesCacheKey, matterCacheKey, ledgerCacheKey]);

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

          {settled && !loadError && noAccount && (
            <p className="text-muted-foreground text-sm">
              No trust account configured. Set up a trust account in settings to track client funds.
            </p>
          )}

          {settled && !loadError && !noAccount && primaryBalance !== undefined && currency && (
            <div className="space-y-4">
              <div>
                <p className="text-muted-foreground text-sm">Total held in trust</p>
                <div
                  className="text-3xl font-semibold text-slate-950 dark:text-slate-50"
                  data-testid="trust-balance-primary"
                >
                  {formatCurrency(primaryBalance, currency)}
                </div>
              </div>

              {rows.length > 0 && (
                <TrustBalanceRows
                  rows={rows}
                  slug={slug}
                  currency={currency}
                  perClient={isMatterMode}
                />
              )}

              {isMatterMode &&
                clients.map(({ id, name }) => {
                  const result = balances?.[id];
                  return (
                    result?.state === "ok" && (
                      <p
                        key={id}
                        className="text-sm text-slate-500 dark:text-slate-400"
                        data-testid="trust-balance-client-line"
                      >
                        {name} — trust balance across all matters:{" "}
                        <span className="font-medium text-slate-700 tabular-nums dark:text-slate-300">
                          {formatCurrency(result.data.totalHeld, result.data.currency)}
                        </span>
                      </p>
                    )
                  );
                })}

              {ledger && <LedgerTotalsBreakdown ledger={ledger} currency={currency} />}
              {lastTransactionDate && (
                <p className="text-xs text-slate-400 dark:text-slate-500">
                  Last transaction:{" "}
                  {new Date(lastTransactionDate).toLocaleDateString("en-ZA", { timeZone: "UTC" })}
                </p>
              )}

              {canPost && account && (
                <div className="space-y-3 border-t border-slate-200 pt-3 dark:border-slate-800">
                  {clients.length > 1 && (
                    <Chooser
                      label="Client"
                      value={client.id}
                      options={clients.map((c) => ({ id: c.id, label: c.name }))}
                      onChange={(clientId) => setPicked({ clientId })}
                      testId="trust-tab-client-chooser"
                    />
                  )}
                  {eligible.length > 1 && (
                    <Chooser
                      label="Trust account"
                      help="Choose the account the money goes into or comes out of."
                      value={account.id}
                      options={eligible.map((a) => ({ id: a.id, label: trustAccountLabel(a) }))}
                      onChange={(accountId) => setPicked({ clientId: client.id, accountId })}
                      testId="trust-tab-account-chooser"
                    />
                  )}
                  {/* Keyed: another client or account closes a dialog opened on the one before */}
                  <QuickActions
                    key={`${client.id}:${account.id}`}
                    account={toPostingAccount(account)}
                    slug={slug}
                    client={client}
                    projectId={projectId}
                    lockedThrough={account.lockedThrough ?? null}
                    onSuccess={handleMutationSuccess}
                  />
                </div>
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
