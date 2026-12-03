"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Loader2 } from "lucide-react";
import { Button } from "@b2mash/ui/button";
import { Input } from "@b2mash/ui/input";
import { todayInSA } from "@b2mash/shared/date";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  Form,
  FormControl,
  FormField,
  FormItem,
  FormLabel,
  FormMessage,
} from "@/components/ui/form";
import { Textarea } from "@/components/ui/textarea";
import {
  fetchTrustAccountNumber,
  updateTrustAccount,
} from "@/app/(app)/org/[slug]/settings/fees/_tabs/trust-accounting-actions";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { updateTrustAccountSchema, type UpdateTrustAccountFormData } from "@/lib/schemas/trust";
import {
  DUPLICATE_TRUST_ACCOUNT_WARNING,
  isDuplicateTrustAccount,
  trustAccountLabel,
} from "@/lib/trust/account-label";
import type { TrustAccount, UpdateTrustAccountRequest } from "@/lib/types/trust";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface EditTrustAccountDialogProps {
  account: TrustAccount;
  /** The firm's accounts, for the duplicate-name warning (FD-12). */
  accounts: TrustAccount[];
}

/**
 * The form's values. `accountNumber` is the full number, which no account response carries
 * (FU-95-7): it is read from its own endpoint when the dialog opens, "" until then.
 */
function valuesOf(account: TrustAccount, accountNumber = ""): UpdateTrustAccountFormData {
  return {
    accountName: account.accountName,
    bankName: account.bankName,
    branchCode: account.branchCode,
    accountNumber,
    openedDate: account.openedDate,
    notes: account.notes ?? "",
  };
}

/** Where the full account number's read stands; the form is editable only once it is read. */
type NumberRead = "reading" | "read" | "failed";

const NUMBER_READ_FAILED = "Couldn't read the account number. Close and try again.";

/** Only what the user changed: an absent field is left as it is (it may have changed meanwhile). */
function changesFrom(
  before: UpdateTrustAccountFormData,
  after: UpdateTrustAccountFormData
): UpdateTrustAccountRequest {
  const changes: UpdateTrustAccountRequest = {};
  const fields = [
    "accountName",
    "bankName",
    "branchCode",
    "accountNumber",
    "openedDate",
    "notes",
  ] as const;
  for (const field of fields) {
    if (after[field] !== before[field]) changes[field] = after[field] ?? "";
  }
  return changes;
}

/**
 * 678A (§20.3.1.4): edits an open account's details, its opened date included (the server bounds it
 * by today, the take-on date and the first entry). The type, basis, primary flag and approval
 * settings are not edited here. The dialog owns its trigger button (Dialog Trigger Composition).
 * FU-95-7 (XC-2): the only screen that shows a full account number — read when it opens, through a
 * MANAGE_TRUST endpoint; until it is read the form cannot be edited or saved.
 */
export function EditTrustAccountDialog({ account, accounts }: EditTrustAccountDialogProps) {
  const router = useRouter();
  const idempotency = useIdempotencyKey(["updateTrustAccount", account.id]);
  const [open, setOpen] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // The values the form opened with: what counts as a change
  const [initial, setInitial] = useState(() => valuesOf(account));
  const [numberRead, setNumberRead] = useState<NumberRead>("reading");
  // The open the number's read belongs to: a read that answers after a close or reopen is dropped
  const openSeq = useRef(0);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const editable = numberRead === "read" && !isSubmitting;

  const form = useForm<UpdateTrustAccountFormData>({
    resolver: zodResolver(updateTrustAccountSchema),
    defaultValues: initial,
  });
  const [accountName, accountNumber] = useWatch({
    control: form.control,
    name: ["accountName", "accountNumber"],
  });
  const duplicate = isDuplicateTrustAccount(accounts, { accountName, accountNumber }, account.id);

  function handleOpenChange(next: boolean) {
    // Escape / overlay / X while the save is in flight: stay open so its outcome is shown.
    if (isSubmitting) return;
    setOpen(next);
    const seq = ++openSeq.current;
    if (next) {
      // Fresh values on every open; the full number is read now, then the form is filled
      const values = valuesOf(account);
      setInitial(values);
      form.reset(values);
      setError(null);
      setNumberRead("reading");
      void fetchTrustAccountNumber(account.id)
        .catch(() => ({ success: false as const }))
        .then((result) => {
          if (seq !== openSeq.current) return;
          if (result.success) {
            const read = valuesOf(account, result.accountNumber);
            setInitial(read);
            form.reset(read);
            setNumberRead("read");
          } else {
            setError(NUMBER_READ_FAILED);
            setNumberRead("failed");
          }
        });
    } else if (error) {
      // A refusal means the list may be out of date
      router.refresh();
    }
  }

  async function handleSubmit(values: UpdateTrustAccountFormData) {
    const input = changesFrom(initial, values);
    if (Object.keys(input).length === 0) {
      setOpen(false);
      return;
    }
    setError(null);
    setIsSubmitting(true);
    try {
      const result = await idempotency.run(
        ["updateTrustAccount", account.id, input],
        (idempotencyKey) => updateTrustAccount(account.id, input, idempotencyKey)
      );
      if (result.success) {
        setOpen(false);
        router.refresh();
      } else {
        setError(result.error);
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
        variant="ghost"
        size="sm"
        ref={triggerRef}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={`Edit ${trustAccountLabel(account)}`}
        onClick={() => handleOpenChange(true)}
        data-testid={`edit-trust-account-${account.id}`}
      >
        Edit
      </Button>
      <DialogContent
        className="max-h-[90vh] overflow-y-auto sm:max-w-lg"
        data-testid="edit-trust-account-dialog"
        onCloseAutoFocus={(event) => {
          event.preventDefault();
          triggerRef.current?.focus();
        }}
      >
        <DialogHeader>
          <DialogTitle>Edit trust account</DialogTitle>
          <DialogDescription>{trustAccountLabel(account)}</DialogDescription>
        </DialogHeader>

        <Form {...form}>
          <form noValidate onSubmit={form.handleSubmit(handleSubmit)} className="space-y-4">
            <fieldset disabled={!editable} className="space-y-4">
              <FormField
                control={form.control}
                name="accountName"
                render={({ field }) => (
                  <FormItem>
                    <FormLabel>Account Name</FormLabel>
                    <FormControl>
                      <Input maxLength={200} {...field} />
                    </FormControl>
                    <FormMessage />
                  </FormItem>
                )}
              />

              <div className="grid gap-4 sm:grid-cols-2">
                <FormField
                  control={form.control}
                  name="bankName"
                  render={({ field }) => (
                    <FormItem>
                      <FormLabel>Bank Name</FormLabel>
                      <FormControl>
                        <Input maxLength={200} {...field} />
                      </FormControl>
                      <FormMessage />
                    </FormItem>
                  )}
                />
                <FormField
                  control={form.control}
                  name="branchCode"
                  render={({ field }) => (
                    <FormItem>
                      <FormLabel>Branch Code</FormLabel>
                      <FormControl>
                        <Input maxLength={20} {...field} />
                      </FormControl>
                      <FormMessage />
                    </FormItem>
                  )}
                />
                <FormField
                  control={form.control}
                  name="accountNumber"
                  render={({ field }) => (
                    <FormItem>
                      <FormLabel>Account Number</FormLabel>
                      <FormControl>
                        <Input
                          maxLength={30}
                          placeholder={numberRead === "reading" ? "Loading…" : undefined}
                          {...field}
                        />
                      </FormControl>
                      <FormMessage />
                    </FormItem>
                  )}
                />
                <FormField
                  control={form.control}
                  name="openedDate"
                  render={({ field }) => (
                    <FormItem>
                      <FormLabel>Opened Date</FormLabel>
                      <FormControl>
                        <Input type="date" max={todayInSA()} {...field} />
                      </FormControl>
                      <FormMessage />
                    </FormItem>
                  )}
                />
              </div>

              {duplicate && (
                <p
                  className="text-sm text-amber-700 dark:text-amber-300"
                  role="status"
                  data-testid="duplicate-trust-account-warning"
                >
                  {DUPLICATE_TRUST_ACCOUNT_WARNING}
                </p>
              )}

              <FormField
                control={form.control}
                name="notes"
                render={({ field }) => (
                  <FormItem>
                    <FormLabel>Notes (Optional)</FormLabel>
                    <FormControl>
                      <Textarea maxLength={2000} {...field} />
                    </FormControl>
                    <FormMessage />
                  </FormItem>
                )}
              />
            </fieldset>

            <UnsettledSubmitNotice
              show={idempotency.unsettled}
              onSubmitAsNew={idempotency.discardUnsettled}
            />

            {error && (
              <p className="text-destructive text-sm" role="alert" data-testid="edit-account-error">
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
              <Button type="submit" disabled={!editable} data-testid="edit-trust-account-save">
                {isSubmitting && <Loader2 className="mr-1.5 size-4 animate-spin" />}
                Save changes
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
