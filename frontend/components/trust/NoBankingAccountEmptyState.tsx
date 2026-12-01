import type { ReactNode } from "react";
import Link from "next/link";
import { Scale } from "lucide-react";
import { Card, CardContent } from "@b2mash/ui/card";
import { EmptyState } from "@/components/empty-state";

interface NoBankingAccountEmptyStateProps {
  slug: string;
  /** An action under the text (the dashboard's "Add Account"). */
  children?: ReactNode;
}

/** X3 (679A): a trust screen of a firm with no open banking account. */
export function NoBankingAccountEmptyState({ slug, children }: NoBankingAccountEmptyStateProps) {
  return (
    <Card data-testid="no-banking-account">
      <CardContent>
        <EmptyState
          variant="compact"
          icon={Scale}
          title="No open trust banking account"
          description={
            <>
              Add one in{" "}
              <Link
                href={`/org/${slug}/settings/fees?tab=trust-accounting`}
                className="text-primary underline underline-offset-4"
              >
                {"Settings → Fees & trust → Trust accounting"}
              </Link>
              .
            </>
          }
          action={children}
        />
      </CardContent>
    </Card>
  );
}
