"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { AlertTriangle, Loader2 } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@b2mash/ui/button";
import { Alert, AlertDescription } from "@/components/ui/alert";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  closeTrustAccount,
  fetchCloseCheck,
} from "@/app/(app)/org/[slug]/settings/fees/_tabs/trust-accounting-actions";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { trustAccountLabel } from "@/lib/trust/account-label";
import type { TrustAccount, TrustAccountCloseBlocker } from "@/lib/types/trust";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface CloseTrustAccountDialogProps {
  account: TrustAccount;
  /** Styling of the trigger in the account row. */
  triggerClassName?: string;
}

/** What the dialog shows: from the close check on opening, or from a refused close. */
type CloseState =
  | { kind: "loading" }
  | { kind: "failed"; error: string }
  | { kind: "blocked"; blockers: TrustAccountCloseBlocker[] }
  | { kind: "successor"; activeBankingAccounts: number }
  | { kind: "ready"; wasPrimary: boolean; warnings: string[] };

/**
 * 678A (§20.3.1.5): closes a trust account. On opening it asks the server what would stop the close
 * (client ledgers, investments, pending approvals, a draft reconciliation, unidentified deposits,
 * the cashbook); the close button exists only when nothing does. The close runs the guard again, so
 * a stale check is refused and the blockers the server returned are shown. The dialog owns its
 * trigger button (Dialog Trigger Composition).
 *
 * RG-d (attorney-pack wording): when the account can close, two reminders — record a charge
 * refund or a payment to the Fund before the final month locks (founder 2026-12-05, #1948), and,
 * for a section 86(2) trust banking account only, rule 54.16.1 and the bank's nil-balance
 * confirmation (RG-2 §1; rule 54.16.1 does not cover investment accounts, RG-e D-1).
 */
export function CloseTrustAccountDialog({
  account,
  triggerClassName,
}: CloseTrustAccountDialogProps) {
  const router = useRouter();
  const idempotency = useIdempotencyKey(["closeTrustAccount", account.id]);
  const [open, setOpen] = useState(false);
  const [state, setState] = useState<CloseState>({ kind: "loading" });
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  // Only the latest opening's check is shown
  const opening = useRef(0);

  const label = trustAccountLabel(account);

  async function loadCheck() {
    const current = ++opening.current;
    setState({ kind: "loading" });
    const next = await fetchCloseCheck(account.id).then(
      (result): CloseState => {
        if (!result.success) return { kind: "failed", error: result.error };
        const { blockers, successor, wasPrimary, warnings } = result.check;
        if (blockers.length > 0) return { kind: "blocked", blockers };
        if (successor.required) {
          return { kind: "successor", activeBankingAccounts: successor.activeBankingAccounts };
        }
        return { kind: "ready", wasPrimary, warnings };
      },
      (): CloseState => ({
        kind: "failed",
        error: "Couldn't check whether this account can be closed. Try again.",
      })
    );
    if (current === opening.current) setState(next);
  }

  function handleOpenChange(next: boolean) {
    // Escape / overlay / X while the close is in flight: stay open so its outcome is shown.
    if (isSubmitting) return;
    setOpen(next);
    if (next) {
      setError(null);
      void loadCheck();
    } else {
      opening.current++;
      // A failed check or a refusal means the list may be out of date
      if (error || state.kind === "failed") router.refresh();
    }
  }

  async function handleClose() {
    if (state.kind !== "ready") return;
    const { wasPrimary } = state;
    setError(null);
    setIsSubmitting(true);
    try {
      const result = await idempotency.run(["closeTrustAccount", account.id], (idempotencyKey) =>
        closeTrustAccount(account.id, wasPrimary, idempotencyKey)
      );
      if (result.success) {
        setOpen(false);
        if (result.promotedLabel) {
          toast.success(`${result.promotedLabel} is now the primary account.`);
        }
        router.refresh();
      } else if (result.blockers && result.blockers.length > 0) {
        setState({ kind: "blocked", blockers: result.blockers });
      } else if (result.activeBankingAccounts !== undefined) {
        setState({ kind: "successor", activeBankingAccounts: result.activeBankingAccounts });
      } else {
        setError(result.error);
      }
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  const title =
    state.kind === "blocked"
      ? "This account can't be closed yet"
      : state.kind === "successor"
        ? "Choose a new primary account first"
        : `Close ${label}?`;

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <Button
        type="button"
        variant="ghost"
        size="sm"
        className={triggerClassName}
        ref={triggerRef}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={`Close ${label}`}
        onClick={() => handleOpenChange(true)}
        data-testid={`close-trust-account-${account.id}`}
      >
        Close
      </Button>
      <DialogContent
        className="max-h-[90vh] overflow-y-auto sm:max-w-lg"
        data-testid="close-trust-account-dialog"
        onCloseAutoFocus={(event) => {
          event.preventDefault();
          triggerRef.current?.focus();
        }}
      >
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>
            {state.kind === "blocked" || state.kind === "successor"
              ? label
              : "A closed account can't take new entries. Its history stays available, read-only."}
          </DialogDescription>
        </DialogHeader>

        {/* The check's outcome is announced: it replaces the loading line while the dialog is open */}
        <div aria-live="polite" className="space-y-3 empty:hidden">
          {state.kind === "loading" && (
            <p
              className="text-muted-foreground flex items-center text-sm"
              role="status"
              data-testid="close-check-loading"
            >
              <Loader2 className="mr-1.5 size-4 animate-spin" aria-hidden="true" />
              Checking whether this account can be closed...
            </p>
          )}
          {state.kind === "failed" && (
            <p className="text-destructive text-sm" role="alert" data-testid="close-check-error">
              {state.error}
            </p>
          )}
          {state.kind === "blocked" && (
            <ul className="list-disc space-y-2 pl-5 text-sm" data-testid="close-blockers">
              {state.blockers.map((blocker) => (
                <li key={blocker.kind} data-testid={`close-blocker-${blocker.kind}`}>
                  {blocker.message}
                </li>
              ))}
            </ul>
          )}
          {state.kind === "successor" && (
            <p className="text-sm" data-testid="close-successor">
              This is the primary account and {state.activeBankingAccounts} other banking accounts
              are open. Make one of them primary, then close this one.
            </p>
          )}
          {state.kind === "ready" &&
            state.warnings.map((warning) => (
              <Alert key={warning} variant="warning" role="status" data-testid="close-warning">
                <AlertTriangle />
                <AlertDescription>{warning}</AlertDescription>
              </Alert>
            ))}
        </div>

        {state.kind === "ready" && (
          <div className="text-muted-foreground space-y-2 text-sm">
            <p data-testid="close-reminder-final-month">
              After the close, record the refund of any bank charge, and any payment to the Fund,
              before you lock the final month. Once that month is locked they cannot be recorded on
              this account; explain any balance left on it to your auditor.
            </p>
            {account.section === "S86_2" && (
              <p data-testid="close-reminder-bank">
                Tell the Legal Practice Council if this changes the banks where you keep trust
                accounts (rule 54.16.1), and keep the bank&apos;s nil-balance confirmation.
              </p>
            )}
          </div>
        )}

        {state.kind === "ready" && (
          <UnsettledSubmitNotice
            show={idempotency.unsettled}
            onSubmitAsNew={() => {
              idempotency.discardUnsettled();
              void handleClose();
            }}
          />
        )}
        {error && (
          <p className="text-destructive text-sm" role="alert" data-testid="close-error">
            {error}
          </p>
        )}

        <DialogFooter>
          <Button
            type="button"
            variant="plain"
            onClick={() => handleOpenChange(false)}
            disabled={isSubmitting}
          >
            Cancel
          </Button>
          {state.kind === "ready" && (
            <Button
              type="button"
              variant="destructive"
              onClick={() => void handleClose()}
              disabled={isSubmitting}
              data-testid="close-trust-account-confirm"
            >
              {isSubmitting && <Loader2 className="mr-1.5 size-4 animate-spin" />}
              Close account
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
