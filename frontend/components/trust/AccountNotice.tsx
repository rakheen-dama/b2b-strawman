import { Info } from "lucide-react";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { trustAccountLabel } from "@/lib/trust/account-label";
import type {
  AccountNotice as AccountNoticeData,
  TrustAccountOption,
} from "@/lib/trust/resolve-trust-account";

interface AccountNoticeProps {
  notice: AccountNoticeData | null;
  /** The account in view. */
  account: Pick<TrustAccountOption, "accountName" | "accountNumberLast4"> | null;
}

/** Why the account in view is not the one asked for, or that it is read-only (679A, X3). */
export function AccountNotice({ notice, account }: AccountNoticeProps) {
  if (!notice || !account) return null;
  const label = trustAccountLabel(account);
  return (
    <Alert
      role="status"
      variant={notice.kind === "unavailable" ? "warning" : "default"}
      data-testid="trust-account-notice"
    >
      <Info aria-hidden="true" />
      <AlertDescription>
        {notice.kind === "unavailable"
          ? `That trust account isn't available here. Showing ${label}.`
          : `${label} is closed. Its history is read-only.`}
      </AlertDescription>
    </Alert>
  );
}
