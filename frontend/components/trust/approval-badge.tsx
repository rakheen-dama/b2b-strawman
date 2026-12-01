"use client";

import { useId, useState } from "react";
import { useRouter } from "next/navigation";
import { toast } from "sonner";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Button } from "@b2mash/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Textarea } from "@/components/ui/textarea";
import {
  Form,
  FormControl,
  FormField,
  FormItem,
  FormLabel,
  FormMessage,
} from "@/components/ui/form";
import { CheckCircle2, XCircle, Loader2 } from "lucide-react";
import {
  approveTransaction,
  rejectTransaction,
} from "@/app/(app)/org/[slug]/trust-accounting/transactions/actions";
import { rejectionReasonSchema, type RejectionReasonFormData } from "@/lib/schemas/trust";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

/** Dual mode: why the member who gave the first approval may not give the second (LZKC-016). */
export const SECOND_APPROVER_REASON = "A different member must give the second approval";

interface ApprovalBadgeProps {
  transactionId: string;
  status: string;
  /** Member who gave the first (dual-mode) approval, if any (LZKC-016). */
  firstApprovedBy?: string | null;
  /** Current viewer's member id — used to disable Approve for the member
   *  who already gave the first approval (LZKC-016). */
  currentMemberId?: string | null;
  /**
   * Approve is refused by the approver rules: the reason, shown and described. Reject stays (680A).
   */
  approveDisabledReason?: string;
  /**
   * Where a refused Approve is said: under the buttons (default), or in a toast and the list is
   * read again (680A).
   */
  refusals?: "inline" | "toast";
}

export function ApprovalBadge({
  transactionId,
  status,
  firstApprovedBy,
  currentMemberId,
  approveDisabledReason,
  refusals = "inline",
}: ApprovalBadgeProps) {
  const idempotency = useIdempotencyKey(["approveTransaction", transactionId]);
  const router = useRouter();
  const [isApproving, setIsApproving] = useState(false);
  const [rejectDialogOpen, setRejectDialogOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const reasonId = useId();

  if (status !== "AWAITING_APPROVAL") {
    return null;
  }

  const alreadyApprovedByViewer =
    !!firstApprovedBy && !!currentMemberId && firstApprovedBy === currentMemberId;

  function refuse(message: string) {
    if (refusals === "inline") {
      setError(message);
      return;
    }
    toast.error(message);
    // The row may be gone, or answered by someone else: the list says
    router.refresh();
  }

  async function handleApprove() {
    setError(null);
    setIsApproving(true);
    try {
      const result = await idempotency.run(
        ["approveTransaction", transactionId],
        (idempotencyKey) => approveTransaction(transactionId, idempotencyKey)
      );
      if (result.success) {
        // LZKC-016: the first dual-mode approval keeps the transaction in
        // AWAITING_APPROVAL — say so explicitly instead of registering silently.
        if (result.transaction?.status === "AWAITING_APPROVAL") {
          toast.success("Approval recorded — 1 of 2 approvals. A second approver is required.");
        } else {
          toast.success("Transaction approved");
        }
        router.refresh();
      } else {
        refuse(result.error ?? "Failed to approve");
      }
    } catch {
      refuse("An unexpected error occurred");
    } finally {
      setIsApproving(false);
    }
  }

  return (
    <div className="flex items-center gap-2">
      <Button
        variant="outline"
        size="sm"
        onClick={handleApprove}
        disabled={isApproving || alreadyApprovedByViewer || !!approveDisabledReason}
        title={
          approveDisabledReason ?? (alreadyApprovedByViewer ? SECOND_APPROVER_REASON : undefined)
        }
        aria-describedby={approveDisabledReason ? reasonId : undefined}
        data-testid="approve-button"
      >
        {isApproving ? (
          <Loader2 className="mr-1 size-3 animate-spin" />
        ) : (
          <CheckCircle2 className="mr-1 size-3" />
        )}
        {alreadyApprovedByViewer ? "Approved by you" : "Approve"}
      </Button>
      <Button
        variant="destructive"
        size="sm"
        onClick={() => setRejectDialogOpen(true)}
        disabled={isApproving}
        data-testid="reject-button"
      >
        <XCircle className="mr-1 size-3" />
        Reject
      </Button>
      <UnsettledSubmitNotice
        show={idempotency.unsettled}
        inline
        onSubmitAsNew={() => {
          // no form here: forget the stuck key, then approve again with a fresh one
          idempotency.discardUnsettled();
          void handleApprove();
        }}
      />
      {approveDisabledReason && (
        // A disabled button's title is out of reach of the keyboard and of touch
        <span id={reasonId} className="text-muted-foreground w-full text-xs">
          {approveDisabledReason}
        </span>
      )}
      {error && <span className="text-destructive text-xs">{error}</span>}
      <RejectDialog
        transactionId={transactionId}
        open={rejectDialogOpen}
        onOpenChange={setRejectDialogOpen}
      />
    </div>
  );
}

// ── Reject Dialog ─────────────────────────────────────────────────

function RejectDialog({
  transactionId,
  open,
  onOpenChange,
}: {
  transactionId: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
}) {
  const idempotency = useIdempotencyKey(["rejectTransaction", transactionId]);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const form = useForm<RejectionReasonFormData>({
    resolver: zodResolver(rejectionReasonSchema),
    defaultValues: {
      reason: "",
    },
  });

  function handleOpenChange(newOpen: boolean) {
    onOpenChange(newOpen);
    if (!newOpen) {
      form.reset();
      setError(null);
    }
  }

  async function handleSubmit(data: RejectionReasonFormData) {
    setError(null);
    setIsSubmitting(true);

    try {
      const result = await idempotency.run(
        ["rejectTransaction", transactionId, data.reason],
        (idempotencyKey) => rejectTransaction(transactionId, data.reason, idempotencyKey)
      );
      if (result.success) {
        handleOpenChange(false);
      } else {
        setError(result.error ?? "Failed to reject transaction");
      }
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Reject Transaction</DialogTitle>
          <DialogDescription>
            Please provide a reason for rejecting this transaction.
          </DialogDescription>
        </DialogHeader>

        <Form {...form}>
          <form onSubmit={form.handleSubmit(handleSubmit)} className="space-y-4">
            <FormField
              control={form.control}
              name="reason"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Reason</FormLabel>
                  <FormControl>
                    <Textarea
                      placeholder="Reason for rejection"
                      maxLength={500}
                      data-testid="rejection-reason-input"
                      {...field}
                    />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <UnsettledSubmitNotice
              show={idempotency.unsettled}
              onSubmitAsNew={idempotency.discardUnsettled}
            />

            {error && <p className="text-destructive text-sm">{error}</p>}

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
                type="submit"
                variant="destructive"
                disabled={isSubmitting}
                data-testid="confirm-reject-button"
              >
                {isSubmitting ? (
                  <>
                    <Loader2 className="mr-1.5 size-4 animate-spin" />
                    Rejecting...
                  </>
                ) : (
                  "Reject Transaction"
                )}
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
