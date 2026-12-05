import Link from "next/link";
import { AlertCircle, ArrowLeft } from "lucide-react";
import { Card, CardContent } from "@b2mash/ui/card";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { rethrowOnExpiredSession } from "@/lib/auth/expiry-server";
import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import {
  fetchBankStatement,
  fetchFinalReconciliation,
  fetchReconciliations,
} from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/actions";
import { EmptyState } from "@/components/empty-state";
import { AccountNotice } from "@/components/trust/AccountNotice";
import { NoBankingAccountEmptyState } from "@/components/trust/NoBankingAccountEmptyState";
import { TrustPageHeader } from "@/components/trust/TrustPageHeader";
import {
  requestedAccountId,
  resolveTrustAccount,
  type AccountSearchParams,
} from "@/lib/trust/resolve-trust-account";
import { trustHref } from "@/lib/trust/trust-href";
import type { BankStatementResponse, TrustAccount, TrustReconciliationResponse } from "@/lib/types";
import { ReconciliationWizard } from "./ReconciliationWizard";

/** The account's draft reconciliation (the latest by period end) and its statement, if any. */
interface DraftRead {
  draft: TrustReconciliationResponse | null;
  statement: BankStatementResponse | null;
}

/**
 * D-97: the draft the wizard offers to continue or discard. A statement that cannot be read is
 * handed over as null: the wizard then shows an error with Retry and offers no Continue (round 4 —
 * never an upload over the draft); a failed read of the reconciliations throws, so the page never
 * starts a fresh wizard over a draft it could not see.
 */
async function readDraft(accountId: string): Promise<DraftRead> {
  const page = await fetchReconciliations(accountId, { size: 1000 });
  const draft = page.content.find((r) => r.status === "DRAFT") ?? null;
  if (!draft?.bankStatementId) return { draft, statement: null };
  try {
    return { draft, statement: await fetchBankStatement(draft.bankStatementId) };
  } catch (error) {
    await rethrowOnExpiredSession(error);
    return { draft, statement: null };
  }
}

/**
 * New reconciliation on the account in view (679B). The reconciliation layout gates the trust module
 * and VIEW_TRUST. A closed account opens its final reconciliation while a month up to the one it
 * closed in is not locked yet, offering only those months (RG-a, superseding D-45 for this screen);
 * otherwise it has nothing to start: its notice and the way back. An account with a draft
 * reconciliation opens on it: continue it, or discard it (D-97, FU-95-1).
 */
export default async function NewReconciliationPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<AccountSearchParams>;
}) {
  const { slug } = await params;
  const search = await searchParams;

  let accounts: TrustAccount[] = [];
  let accountFetchError = false;
  try {
    accounts = await fetchTrustAccounts({ includeClosed: true });
  } catch (error) {
    await rethrowOnExpiredSession(error);
    accountFetchError = true;
  }
  const resolved = resolveTrustAccount(accounts, search, { kind: "any" });
  const { account } = resolved;

  // RG-a: on a closed account, the months it may still reconcile. Unreadable: nothing to start (the
  // read-only notice), as before.
  let finalMonths: string[] = [];
  if (account && resolved.readOnly) {
    try {
      finalMonths = (await fetchFinalReconciliation(account.id)).months;
    } catch (error) {
      await rethrowOnExpiredSession(error);
      finalMonths = [];
    }
  }
  const canStart = !!account && (!resolved.readOnly || finalMonths.length > 0);

  let draftRead: DraftRead | null = null;
  let draftFetchError = false;
  let canManageTrust = false;
  if (account && canStart) {
    const [read, caps] = await Promise.allSettled([readDraft(account.id), fetchMyCapabilities()]);
    if (read.status === "fulfilled") {
      draftRead = read.value;
    } else {
      await rethrowOnExpiredSession(read.reason);
      draftFetchError = true;
    }
    if (caps.status === "fulfilled") {
      const capData = caps.value;
      canManageTrust =
        capData.isAdmin || capData.isOwner || capData.capabilities.includes("MANAGE_TRUST");
    } else {
      // Without the capabilities the draft is shown but not offered to continue or discard; the
      // server still decides every write
      await rethrowOnExpiredSession(caps.reason);
    }
  }

  if (account && canStart && draftRead) {
    return (
      // Keyed: another account in view starts another wizard, nothing of the one before in it. Not
      // keyed by the draft: the wizard's own draft appearing on a refresh must not restart it.
      <ReconciliationWizard
        key={account.id}
        slug={slug}
        resolved={resolved}
        account={account}
        accountSection={accounts.find((a) => a.id === account.id)?.section}
        draft={draftRead.draft}
        draftStatement={draftRead.statement}
        canManageTrust={canManageTrust}
        finalMonths={resolved.readOnly ? finalMonths : undefined}
      />
    );
  }

  return (
    <div className="space-y-8">
      <Link
        // While the accounts cannot be read: the requested one
        href={trustHref(
          slug,
          "reconciliation",
          account?.id ?? (accountFetchError ? requestedAccountId(search) : null)
        )}
        className="text-muted-foreground hover:text-foreground inline-flex items-center gap-1 text-sm"
      >
        <ArrowLeft className="size-4" />
        Back to Reconciliation
      </Link>

      <TrustPageHeader
        resolved={resolved}
        title="New Reconciliation"
        description="Reconcile your trust account with a bank statement"
      />

      <AccountNotice notice={resolved.notice} account={account} />

      {accountFetchError && (
        <Card>
          <CardContent>
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Failed to load trust accounts. Please try again."
              description={null}
            />
          </CardContent>
        </Card>
      )}

      {draftFetchError && (
        <Card>
          <CardContent>
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Failed to load reconciliations. Please try again."
              description={null}
            />
          </CardContent>
        </Card>
      )}

      {!accountFetchError && resolved.scope === "none" && (
        <NoBankingAccountEmptyState slug={slug} />
      )}
    </div>
  );
}
