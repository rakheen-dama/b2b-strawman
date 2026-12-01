"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@b2mash/ui/button";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { makePrimaryTrustAccount } from "@/app/(app)/org/[slug]/settings/fees/_tabs/trust-accounting-actions";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { trustAccountLabel } from "@/lib/trust/account-label";
import type { TrustAccount } from "@/lib/types/trust";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface MakePrimaryDialogProps {
  account: TrustAccount;
  /** The primary account the list shows; null when the firm has none. */
  currentPrimary: TrustAccount | null;
}

/**
 * 678A (ADR-404): confirms moving the primary flag to this account. It sends the primary the user
 * was looking at, so a page that went stale is refused ("The primary account has changed") and the
 * list is re-read behind the dialog. The dialog owns its trigger button (Dialog Trigger
 * Composition).
 */
export function MakePrimaryDialog({ account, currentPrimary }: MakePrimaryDialogProps) {
  const router = useRouter();
  const idempotency = useIdempotencyKey(["makePrimaryTrustAccount", account.id]);
  const [open, setOpen] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<{ title?: string; message: string } | null>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);

  const label = trustAccountLabel(account);
  const expectedPrimaryId = currentPrimary?.id ?? null;

  function handleOpenChange(next: boolean) {
    // Escape / Cancel while the request is in flight: stay open so its result is shown.
    if (isSubmitting) return;
    if (next) setError(null);
    setOpen(next);
    // A refusal means the list may be out of date
    if (!next && error) router.refresh();
  }

  async function handleConfirm() {
    setError(null);
    setIsSubmitting(true);
    try {
      const result = await idempotency.run(
        ["makePrimaryTrustAccount", account.id, expectedPrimaryId],
        (idempotencyKey) => makePrimaryTrustAccount(account.id, expectedPrimaryId, idempotencyKey)
      );
      if (result.success) {
        setOpen(false);
        router.refresh();
      } else {
        setError({ title: result.title, message: result.error });
        if (result.code === "PRIMARY_CHANGED") router.refresh();
      }
    } catch {
      setError({ message: "An unexpected error occurred" });
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <AlertDialog open={open} onOpenChange={handleOpenChange}>
      <Button
        type="button"
        variant="ghost"
        size="sm"
        ref={triggerRef}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={`Make primary ${label}`}
        onClick={() => handleOpenChange(true)}
        data-testid={`make-primary-${account.id}`}
      >
        Make primary
      </Button>
      <AlertDialogContent
        className="max-h-[90vh] overflow-y-auto"
        data-testid="make-primary-dialog"
        onCloseAutoFocus={(event) => {
          event.preventDefault();
          triggerRef.current?.focus();
        }}
      >
        <AlertDialogHeader>
          <AlertDialogTitle>Make {label} the primary account?</AlertDialogTitle>
          <AlertDialogDescription>
            Trust screens open on the primary account. This doesn&apos;t change where any money is
            posted.
            {currentPrimary && ` ${trustAccountLabel(currentPrimary)} will no longer be primary.`}
          </AlertDialogDescription>
        </AlertDialogHeader>
        <UnsettledSubmitNotice
          show={idempotency.unsettled}
          onSubmitAsNew={() => {
            idempotency.discardUnsettled();
            void handleConfirm();
          }}
        />
        {error && (
          <p className="text-destructive text-sm" role="alert" data-testid="make-primary-error">
            {error.title && <span className="block font-medium">{error.title}</span>}{" "}
            {error.message}
          </p>
        )}
        <AlertDialogFooter>
          <AlertDialogCancel disabled={isSubmitting}>Cancel</AlertDialogCancel>
          <AlertDialogAction
            disabled={isSubmitting}
            onClick={(event) => {
              // Keep the dialog open until the request settles (Radix closes it on Action click).
              event.preventDefault();
              void handleConfirm();
            }}
            data-testid="make-primary-confirm"
          >
            Make primary
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
