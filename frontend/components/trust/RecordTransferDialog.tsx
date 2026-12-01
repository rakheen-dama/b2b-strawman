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
import { Textarea } from "@/components/ui/textarea";
import {
  Form,
  FormControl,
  FormField,
  FormItem,
  FormLabel,
  FormMessage,
} from "@/components/ui/form";
import { Loader2 } from "lucide-react";
import { recordTransfer } from "@/app/(app)/org/[slug]/trust-accounting/transactions/actions";
import { recordTransferSchema, type RecordTransferFormData } from "@/lib/schemas/trust";
import { DialogAccountLine } from "./DialogAccountLine";
import { LockedMonthWarning } from "./locked-month-warning";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface RecordTransferDialogProps {
  /** The account it posts to, for as long as it is open. */
  account: PostingAccount;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** The account's latest locked list period end (650D); null when none. */
  lockedThrough: string | null;
}

function getDefaultValues() {
  const now = new Date();
  const local = new Date(now.getTime() - now.getTimezoneOffset() * 60_000);
  return {
    sourceCustomerId: "",
    targetCustomerId: "",
    projectId: "",
    targetProjectId: "",
    amount: 0,
    reference: "",
    description: "",
    transactionDate: local.toISOString().slice(0, 10),
  };
}

export function RecordTransferDialog({
  account,
  open,
  onOpenChange,
  lockedThrough,
}: RecordTransferDialogProps) {
  const idempotency = useIdempotencyKey(["recordTransfer", account.id]);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const form = useForm<RecordTransferFormData>({
    resolver: zodResolver(recordTransferSchema),
    defaultValues: getDefaultValues(),
  });
  // 650D: the date the locked-month warning keys on
  const transactionDate = useWatch({ control: form.control, name: "transactionDate" });

  function handleOpenChange(newOpen: boolean) {
    onOpenChange(newOpen);
    if (!newOpen) {
      form.reset(getDefaultValues());
      setError(null);
    }
  }

  async function handleSubmit(data: RecordTransferFormData) {
    setError(null);
    setIsSubmitting(true);

    try {
      const result = await idempotency.run(["recordTransfer", account.id, data], (idempotencyKey) =>
        recordTransfer(account.id, data, idempotencyKey)
      );
      if (result.success) {
        handleOpenChange(false);
      } else {
        setError(result.error ?? "Failed to record transfer");
      }
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>Record Transfer</DialogTitle>
          <DialogAccountLine word="On" account={account} />
          <DialogDescription>
            Transfer funds between client ledgers within the trust account.
          </DialogDescription>
        </DialogHeader>

        <Form {...form}>
          <form onSubmit={form.handleSubmit(handleSubmit)} className="space-y-4">
            <FormField
              control={form.control}
              name="sourceCustomerId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Source Client ID</FormLabel>
                  <FormControl>
                    <Input placeholder="Source client UUID" {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="targetCustomerId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Target Client ID</FormLabel>
                  <FormControl>
                    <Input placeholder="Target client UUID" {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="projectId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Source Matter</FormLabel>
                  <FormControl>
                    <Input placeholder="Source client's matter UUID" {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="targetProjectId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Target Matter</FormLabel>
                  <FormControl>
                    <Input placeholder="Target client's matter UUID" {...field} />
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
                    <Input placeholder="e.g. TRF/2026/001" maxLength={200} {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="description"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Description (Optional)</FormLabel>
                  <FormControl>
                    <Textarea
                      placeholder="Reason for inter-client transfer"
                      maxLength={2000}
                      {...field}
                    />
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
                  <FormLabel>Transaction Date</FormLabel>
                  <FormControl>
                    <Input type="date" {...field} />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <LockedMonthWarning date={transactionDate} lockedThrough={lockedThrough} />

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
                  "Record Transfer"
                )}
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
