import { trustAccountLabel } from "@/lib/trust/account-label";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";

interface DialogAccountLineProps {
  /** Into: deposit. From: payment, refund, fee transfer, placement, pay to the Fund. On: the rest. */
  word: "Into" | "From" | "On";
  account: PostingAccount;
}

/** The account a posting dialog posts to (Phase 95 679B, X3): text under the title, never an input. */
export function DialogAccountLine({ word, account }: DialogAccountLineProps) {
  return (
    <p className="text-sm font-medium wrap-anywhere" data-testid="dialog-account-line">
      {`${word}: ${trustAccountLabel(account)}`}
    </p>
  );
}
