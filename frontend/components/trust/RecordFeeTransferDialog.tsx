"use client";

import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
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
import { Input } from "@b2mash/ui/input";
import {
  Form,
  FormControl,
  FormDescription,
  FormField,
  FormItem,
  FormLabel,
  FormMessage,
} from "@/components/ui/form";
import { Loader2 } from "lucide-react";
import { recordFeeTransfer } from "@/app/(app)/org/[slug]/trust-accounting/transactions/actions";
import { recordFeeTransferSchema, type RecordFeeTransferFormData } from "@/lib/schemas/trust";
import { todayInSA } from "@b2mash/shared/date";
import { DialogAccountLine } from "./DialogAccountLine";
import { LockedMonthWarning } from "./locked-month-warning";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface RecordFeeTransferDialogProps {
  /** The account it posts to, for as long as it is open. */
  account: PostingAccount;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onSuccess?: () => void;
  /** The account's latest locked list period end (650D); null when none. */
  lockedThrough: string | null;
}

export function RecordFeeTransferDialog({
  account,
  open,
  onOpenChange,
  onSuccess,
  lockedThrough,
}: RecordFeeTransferDialogProps) {
  const idempotency = useIdempotencyKey(["recordFeeTransfer", account.id]);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const form = useForm<RecordFeeTransferFormData>({
    resolver: zodResolver(recordFeeTransferSchema),
    defaultValues: {
      customerId: "",
      invoiceId: "",
      amount: 0,
      reference: "",
      transactionDate: "",
    },
  });
  // 650D: the date the locked-month warning keys on
  const transactionDate = useWatch({ control: form.control, name: "transactionDate" });

  function handleOpenChange(newOpen: boolean) {
    onOpenChange(newOpen);
    if (!newOpen) {
      form.reset();
      setError(null);
    }
  }

  async function handleSubmit(data: RecordFeeTransferFormData) {
    setError(null);
    setIsSubmitting(true);

    try {
      const result = await idempotency.run(
        ["recordFeeTransfer", account.id, data],
        (idempotencyKey) => recordFeeTransfer(account.id, data, idempotencyKey)
      );
      if (result.success) {
        onSuccess?.();
        handleOpenChange(false);
      } else {
        setError(result.error ?? "Failed to record fee transfer");
      }
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>Record Fee Transfer</DialogTitle>
          <DialogAccountLine word="From" account={account} />
          <DialogDescription>
            Transfer fees from trust to the office account against an unpaid fee note.
          </DialogDescription>
        </DialogHeader>

        <Form {...form}>
          <form onSubmit={form.handleSubmit(handleSubmit)} className="space-y-4">
            <FormField
              control={form.control}
              name="customerId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Client ID</FormLabel>
                  <FormControl>
                    <Input placeholder="Client UUID" {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="invoiceId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Fee note ID</FormLabel>
                  <FormControl>
                    <Input placeholder="Fee note UUID" {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="amount"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Amount</FormLabel>
                  <FormControl>
                    <Input
                      type="number"
                      step="0.01"
                      min="0.01"
                      placeholder="0.00"
                      {...field}
                      onChange={(e) => field.onChange(parseFloat(e.target.value) || 0)}
                    />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="reference"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Reference</FormLabel>
                  <FormControl>
                    <Input placeholder="e.g. FEE/2026/001" maxLength={200} {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="transactionDate"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Fee transfer date (optional)</FormLabel>
                  <FormControl>
                    <Input
                      type="date"
                      max={todayInSA()}
                      data-testid="fee-transfer-date-input"
                      {...field}
                      value={field.value ?? ""}
                    />
                  </FormControl>
                  <FormDescription>
                    Leave blank for today. Use the date the bank shows the transfer.
                  </FormDescription>
                  <FormMessage />
                </FormItem>
              )}
            />

            <LockedMonthWarning
              date={transactionDate || todayInSA()}
              lockedThrough={lockedThrough}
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
              <Button type="submit" disabled={isSubmitting}>
                {isSubmitting ? (
                  <>
                    <Loader2 className="mr-1.5 size-4 animate-spin" />
                    Recording...
                  </>
                ) : (
                  "Record Fee Transfer"
                )}
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
