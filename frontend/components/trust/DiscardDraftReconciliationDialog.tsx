"use client";

import { useState } from "react";
import { Loader2, Trash2 } from "lucide-react";
import { Button } from "@b2mash/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { discardReconciliation } from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/actions";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { formatLocalDate } from "@/lib/format";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface DiscardDraftReconciliationDialogProps {
  reconciliationId: string;
  /** The draft's period end (YYYY-MM-DD), named in the question. */
  periodEnd: string;
  /** Called once the server has discarded the draft (the wizard starts again). */
  onDiscarded: () => void;
  triggerVariant?: "outline" | "ghost" | "destructive";
}

/**
 * FU-95-1 / D-97: discards a DRAFT reconciliation. The draft is deleted and the matches on its
 * statement are released; nothing is reversed. The server refuses while a line is recorded from
 * the statement (it is unmatched first, at the matching step); a refusal shows the server's reason
 * in the dialog. The dialog owns its trigger button (Dialog Trigger Composition).
 */
export function DiscardDraftReconciliationDialog({
  reconciliationId,
  periodEnd,
  onDiscarded,
  triggerVariant = "outline",
}: DiscardDraftReconciliationDialogProps) {
  const idempotency = useIdempotencyKey(["discardReconciliation", reconciliationId]);
  const [open, setOpen] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function handleOpenChange(next: boolean) {
    if (isSubmitting) return;
    setOpen(next);
    if (!next) setError(null);
  }

  async function handleDiscard() {
    setError(null);
    setIsSubmitting(true);
    try {
      const result = await idempotency.run(
        ["discardReconciliation", reconciliationId],
        (idempotencyKey) => discardReconciliation(reconciliationId, idempotencyKey)
      );
      if (result.success) {
        setOpen(false);
        onDiscarded();
      } else {
        setError(result.error ?? "Failed to discard the draft reconciliation");
      }
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <Button
        type="button"
        variant={triggerVariant}
        onClick={() => setOpen(true)}
        data-testid="discard-draft-btn"
      >
        <Trash2 className="mr-1.5 size-4" />
        Discard draft
      </Button>
      <DialogContent className="sm:max-w-md" data-testid="discard-draft-dialog">
        <DialogHeader>
          <DialogTitle>Discard this draft reconciliation?</DialogTitle>
          <DialogDescription>
            The draft to {formatLocalDate(periodEnd)} is deleted and its matches are released, so
            the matched statement lines are unmatched again. Nothing is reversed. A line recorded
            from the statement must be unmatched first.
          </DialogDescription>
        </DialogHeader>

        <UnsettledSubmitNotice
          show={idempotency.unsettled}
          onSubmitAsNew={idempotency.discardUnsettled}
        />
        {error && (
          <p className="text-destructive text-sm" role="alert" data-testid="discard-draft-error">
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
          <Button
            type="button"
            variant="destructive"
            onClick={handleDiscard}
            disabled={isSubmitting}
            data-testid="discard-draft-confirm"
          >
            {isSubmitting ? (
              <>
                <Loader2 className="mr-1.5 size-4 animate-spin" />
                Discarding...
              </>
            ) : (
              "Discard draft"
            )}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
