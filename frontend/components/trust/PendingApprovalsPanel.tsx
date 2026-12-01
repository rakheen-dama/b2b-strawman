import Link from "next/link";
import { ArrowUpRight, CheckCircle2 } from "lucide-react";
import { Button } from "@b2mash/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@b2mash/ui/card";
import type { PendingApprovalPage } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { EmptyState } from "@/components/empty-state";
import { PendingApprovalsTable } from "@/components/trust/PendingApprovalsTable";
import type { WidgetResult } from "@/lib/dashboard-home";
import { trustHref } from "@/lib/trust/trust-href";

/** Rows shown; the rest are on the approvals page. */
const SHOWN = 5;

interface PendingApprovalsPanelProps {
  slug: string;
  /** The largest page the API gives, so the accounts can be counted. */
  result: WidgetResult<PendingApprovalPage>;
  currency: string;
  canApprove: boolean;
  currentMemberId: string;
  /** Without one an empty panel says nothing; an item on any account must still be reached. */
  accountInView: boolean;
}

/** X3: "{n} across {m} accounts"; m is unknown when not every row was read. */
function subtitle({ content, page }: PendingApprovalPage): string | null {
  if (page.totalElements === 0) return null;
  if (page.totalElements > content.length) return `${page.totalElements} awaiting approval`;
  const accounts = new Set(content.map((row) => row.account.id)).size;
  return `${page.totalElements} across ${accounts} account${accounts === 1 ? "" : "s"}`;
}

/** The trust dashboard's "Awaiting approval", on every account (Phase 95 680A, FD-9). */
export function PendingApprovalsPanel({
  slug,
  result,
  currency,
  canApprove,
  currentMemberId,
  accountInView,
}: PendingApprovalsPanelProps) {
  if (result.state === "absent") return null;
  const page = result.state === "ok" ? result.data : null;
  if (page && page.page.totalElements === 0 && !accountInView) return null;
  const description = page ? subtitle(page) : null;

  return (
    <Card data-testid="pending-approvals-panel">
      <CardHeader className="flex flex-row items-center justify-between space-y-0">
        <div>
          <CardTitle>Awaiting approval</CardTitle>
          {description && <CardDescription>{description}</CardDescription>}
        </div>
        <Button asChild variant="ghost" size="sm">
          {/* Named apart from the Recent Transactions card's own "View all" */}
          <Link href={trustHref(slug, "approvals", null)} aria-label="View all awaiting approval">
            View all
            <ArrowUpRight aria-hidden="true" className="ml-1 size-3" />
          </Link>
        </Button>
      </CardHeader>
      <CardContent>
        {page ? (
          <PendingApprovalsTable
            rows={page.content.slice(0, SHOWN)}
            currency={currency}
            slug={slug}
            canApprove={canApprove}
            currentMemberId={currentMemberId}
            empty={
              <EmptyState
                variant="inline"
                icon={CheckCircle2}
                title="Nothing is awaiting approval."
                description={null}
              />
            }
          />
        ) : (
          <p className="text-muted-foreground text-sm">
            Awaiting approval could not be loaded. Please try again later.
          </p>
        )}
      </CardContent>
    </Card>
  );
}
