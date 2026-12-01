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
import { recordDeposit } from "@/app/(app)/org/[slug]/trust-accounting/transactions/actions";
import { recordDepositSchema, type RecordDepositFormData } from "@/lib/schemas/trust";
import {
  TrustCustomerPicker,
  TrustMatterPicker,
  type TrustPickerCustomer,
} from "./TrustEntityPickers";
import { DialogAccountLine } from "./DialogAccountLine";
import { LockedMonthWarning } from "./locked-month-warning";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface RecordDepositDialogProps {
  /** The account it posts to, for as long as it is open. */
  account: PostingAccount;
  slug: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onSuccess?: () => void;
  /** Pre-fetched customer roster for the picker (server-fetched by the parent). */
  customers: TrustPickerCustomer[];
  /** When set, locks the customer picker to this id (matter/client detail surface). */
  defaultCustomerId?: string;
  /** When set, locks the matter picker to this id (matter detail surface). */
  defaultProjectId?: string;
  /** The account's latest locked list period end (650D); null when none. */
  lockedThrough: string | null;
}

function getDefaultValues(defaultCustomerId?: string, defaultProjectId?: string) {
  const now = new Date();
  const local = new Date(now.getTime() - now.getTimezoneOffset() * 60_000);
  return {
    customerId: defaultCustomerId ?? "",
    projectId: defaultProjectId ?? "",
    amount: 0,
    reference: "",
    description: "",
    transactionDate: local.toISOString().slice(0, 10),
  };
}

export function RecordDepositDialog({
  account,
  slug,
  open,
  onOpenChange,
  onSuccess,
  customers,
  defaultCustomerId,
  defaultProjectId,
  lockedThrough,
}: RecordDepositDialogProps) {
  const idempotency = useIdempotencyKey(["recordDeposit", account.id]);
  void slug;
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const form = useForm<RecordDepositFormData>({
    resolver: zodResolver(recordDepositSchema),
    defaultValues: getDefaultValues(defaultCustomerId, defaultProjectId),
  });
  // 650D: the date the locked-month warning keys on
  const transactionDate = useWatch({ control: form.control, name: "transactionDate" });

  const customerId = form.watch("customerId");

  function handleOpenChange(newOpen: boolean) {
    onOpenChange(newOpen);
    if (!newOpen) {
      form.reset(getDefaultValues(defaultCustomerId, defaultProjectId));
      setError(null);
    }
  }

  async function handleSubmit(data: RecordDepositFormData) {
    setError(null);
    setIsSubmitting(true);

    try {
      const result = await idempotency.run(["recordDeposit", account.id, data], (idempotencyKey) =>
        recordDeposit(account.id, data, idempotencyKey)
      );
      if (result.success) {
        onSuccess?.();
        handleOpenChange(false);
      } else {
        setError(result.error ?? "Failed to record deposit");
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
          <DialogTitle>Record Deposit</DialogTitle>
          <DialogAccountLine word="Into" account={account} />
          <DialogDescription>
            Record a trust deposit from a client into the trust account.
          </DialogDescription>
        </DialogHeader>

        <Form {...form}>
          <form onSubmit={form.handleSubmit(handleSubmit)} className="space-y-4">
            <FormField
              control={form.control}
              name="customerId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Client</FormLabel>
                  <TrustCustomerPicker
                    field={field}
                    customers={customers}
                    defaultCustomerId={defaultCustomerId}
                    triggerTestId="trust-deposit-customer-trigger"
                  />
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="projectId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Matter</FormLabel>
                  <TrustMatterPicker
                    field={field}
                    customerId={customerId}
                    defaultProjectId={defaultProjectId}
                    triggerTestId="trust-deposit-matter-trigger"
                  />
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
                    <Input placeholder="e.g. DEP/2026/001" maxLength={200} {...field} />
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
                      placeholder="Additional details about this deposit"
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
                  "Record Deposit"
                )}
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
