import Link from "next/link";
import { AlertCircle, ArrowLeft } from "lucide-react";
import { Card, CardContent } from "@b2mash/ui/card";
import { rethrowOnExpiredSession } from "@/lib/auth/expiry-server";
import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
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
import type { TrustAccount } from "@/lib/types";
import { ReconciliationWizard } from "./ReconciliationWizard";

/**
 * New reconciliation on the account in view (679B). The reconciliation layout gates the trust module
 * and VIEW_TRUST. A closed account has nothing to start (D-45): its notice and the way back.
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

  if (account && !resolved.readOnly) {
    return (
      // Keyed: another account in view starts another wizard, nothing of the one before in it
      <ReconciliationWizard
        key={account.id}
        slug={slug}
        resolved={resolved}
        account={account}
        accountSection={accounts.find((a) => a.id === account.id)?.section}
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

      {!accountFetchError && resolved.scope === "none" && (
        <NoBankingAccountEmptyState slug={slug} />
      )}
    </div>
  );
}
