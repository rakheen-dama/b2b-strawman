"use client";

import { useEffect, useId, useState } from "react";
import useSWR from "swr";
import { useForm, useWatch, type DefaultValues } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { Loader2 } from "lucide-react";
import { Button } from "@b2mash/ui/button";
import { Input } from "@b2mash/ui/input";
import { Label } from "@b2mash/ui/label";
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
  FormDescription,
  FormField,
  FormItem,
  FormLabel,
  FormMessage,
} from "@/components/ui/form";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { InterestShares } from "@/components/trust/InterestShares";
import { formatCurrency, formatLocalDate } from "@/lib/format";
import { nativeSelectClassName } from "@/lib/styles/native-select";
import { fundShareToleranceMessage, fundShareWithinTolerance } from "@/lib/trust-interest";
import {
  recordInvestmentInterestSchema,
  type RecordInvestmentInterestFormData,
} from "@/lib/schemas/trust";
import {
  INTEREST_PRESENTATION_LABELS,
  type BankStatementLineResponse,
  type InterestPresentation,
} from "@/lib/types/trust";
import {
  fetchUnmatchedCreditLines,
  recordInvestmentInterest,
  type InterestCreditLines,
} from "@/app/(app)/org/[slug]/trust-accounting/investments/actions";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { UnsettledSubmitNotice } from "./unsettled-submit-notice";

interface RecordInvestmentInterestDialogProps {
  investmentId: string;
  /** The investment account that holds it: its draft reconciliation's statement lines are offered. */
  investmentAccountId: string;
  /** The investment's deposit date (ISO): the earliest entry date the server accepts. */
  depositDate: string;
  currency: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onSuccess: () => void;
}

function getDefaultValues(): DefaultValues<RecordInvestmentInterestFormData> {
  return {
    entryDate: todayInSA(),
    grossAmount: undefined,
    // No statement line: a bank advice, so the bank credited the net (OQ-4)
    presentation: "NET",
    fundShareAmount: undefined,
    bankStatementLineId: "",
  };
}

/** The picked line left the unmatched credits on a refetch (matched, excluded or recorded elsewhere). */
const LINE_GONE_MESSAGE =
  "The selected statement line is no longer available — choose another line or record a bank advice.";

/** The server's sentence for an entry dated before the placement. */
const BEFORE_DEPOSIT_MESSAGE = "The entry date cannot be before the investment's deposit date.";

const PRESENTATIONS: InterestPresentation[] = ["GROSS", "NET"];

/**
 * FU-95-2c: no draft reconciliation of the investment account uses a statement, so no line is
 * offered (the server would refuse one) — the firm starts the reconciliation or records the advice.
 */
const NO_DRAFT_MESSAGE =
  "Interest is recorded from a statement line once the investment account's reconciliation has been started with that statement. Until then, record it from the bank advice.";

/** Before the first read: no lines, and no claim yet that there is no draft. */
const NOT_LOADED: InterestCreditLines = { draftInUse: true, lines: [] };

const amountOrUndefined = (value: string) => (value === "" ? undefined : parseFloat(value));

/**
 * 648B (ADR-379): one section 86(4) interest entry — the gross, the Legal Practitioners' Fidelity
 * Fund's 5% and the client's 95%, shown live. Picking one of the investment account's unmatched
 * credit lines dates the entry the line's date; a GROSS line is the gross (the Fund's 5% leaves in
 * a separate debit), a NET line is the client's 95% and the firm types the gross the bank advised.
 * Without a line (a bank advice) the presentation is NET: a gross credit always has a line (OQ-4).
 * The Fund's share may be typed as the bank shows it, within R0,01 of 5%. A section 86(3)
 * investment never opens this dialog — its interest is the Fund's.
 */
export function RecordInvestmentInterestDialog({
  investmentId,
  investmentAccountId,
  depositDate,
  currency,
  open,
  onOpenChange,
  onSuccess,
}: RecordInvestmentInterestDialogProps) {
  const idempotency = useIdempotencyKey(["recordInvestmentInterest", investmentId]);
  const router = useRouter();
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const lineDescriptionId = useId();
  const lineGoneId = useId();
  const presentationLabelId = useId();
  // The unmatched credit lines of the statement the account's draft reconciliation uses, fetched
  // while open (null key when closed)
  const {
    data: { draftInUse, lines } = NOT_LOADED,
    error: linesError,
    isLoading: loadingLines,
    mutate: reloadLines,
  } = useSWR<InterestCreditLines>(
    open ? `unmatched-credit-lines-${investmentAccountId}` : null,
    () => fetchUnmatchedCreditLines(investmentAccountId)
  );

  const form = useForm<RecordInvestmentInterestFormData>({
    resolver: zodResolver(recordInvestmentInterestSchema),
    defaultValues: getDefaultValues(),
  });
  // RHF keeps the mount-time defaults: each opening starts from today's date, not the day the page
  // loaded (a refetch while open is not an opening and keeps what the firm typed)
  useEffect(() => {
    if (open) form.reset(getDefaultValues());
  }, [open, form]);
  const [lineId, presentation, grossAmount, fundShareAmount] = useWatch({
    control: form.control,
    name: ["bankStatementLineId", "presentation", "grossAmount", "fundShareAmount"],
  });
  const line = lines.find((l) => l.id === lineId);
  // A refetch dropped the picked line: the select keeps saying so, and nothing submits until the
  // firm picks another line or bank advice — never switched to a bank advice for them
  const lineGone = Boolean(lineId) && line === undefined;
  // The line's date and a GROSS line's amount are shown, not typed — locked while the line stays
  // selected, even when a refetch has dropped it, so they are still the line's if it returns
  const dateFromLine = Boolean(lineId);
  const grossFromLine = dateFromLine && presentation === "GROSS";

  function handleOpenChange(newOpen: boolean) {
    // Escape / overlay / X while a record is in flight: stay open so its outcome is shown
    if (!newOpen && isSubmitting) return;
    setDialogOpen(newOpen);
  }

  function setDialogOpen(newOpen: boolean) {
    onOpenChange(newOpen);
    if (!newOpen) {
      form.reset(getDefaultValues());
      setError(null);
    }
  }

  /** GROSS from a line: the line is the gross; otherwise the firm types the gross. */
  function fillGross(picked: BankStatementLineResponse | undefined, value: InterestPresentation) {
    if (picked && value === "GROSS") {
      form.setValue("grossAmount", picked.amount, { shouldValidate: true });
    } else {
      form.resetField("grossAmount");
    }
  }

  function selectLine(id: string) {
    const picked = lines.find((l) => l.id === id);
    const hadLine = Boolean(form.getValues("bankStatementLineId"));
    form.setValue("bankStatementLineId", id);
    // A Fund share typed for the previous source must not pass the R0,01 check against a new gross
    form.resetField("fundShareAmount");
    if (picked) {
      // The entry is the line's: dated the line's date
      form.setValue("entryDate", picked.transactionDate, { shouldValidate: true });
      fillGross(picked, form.getValues("presentation"));
    } else {
      // A line's date must not carry over to an advice: the firm enters the advice date (the
      // schema requires it); with no line before, the default date stays. The line date's error
      // (e.g. before the deposit) goes with it; the next submit validates the advice date
      if (hadLine) {
        form.clearErrors("entryDate");
        form.setValue("entryDate", "");
      }
      // A bank advice is net of the Fund's 5% (OQ-4)
      form.setValue("presentation", "NET");
      form.resetField("grossAmount");
    }
  }

  function selectPresentation(value: InterestPresentation) {
    form.setValue("presentation", value, { shouldValidate: true });
    fillGross(line, value);
  }

  async function handleSubmit(data: RecordInvestmentInterestFormData) {
    setError(null);
    // The submit button is disabled too; this guards any other submit path (the alert shows why)
    if (lineGone) return;
    // ISO dates compare as strings; the server refuses this too, with the same sentence
    if (data.entryDate < depositDate) {
      form.setError("entryDate", { message: BEFORE_DEPOSIT_MESSAGE });
      return;
    }
    if (
      data.fundShareAmount !== undefined &&
      !fundShareWithinTolerance(data.grossAmount, data.fundShareAmount)
    ) {
      form.setError("fundShareAmount", { message: fundShareToleranceMessage(data.grossAmount) });
      return;
    }
    setIsSubmitting(true);
    try {
      const payload: RecordInvestmentInterestFormData = {
        entryDate: data.entryDate,
        grossAmount: data.grossAmount,
        presentation: data.presentation,
      };
      if (data.fundShareAmount !== undefined) payload.fundShareAmount = data.fundShareAmount;
      if (data.bankStatementLineId) payload.bankStatementLineId = data.bankStatementLineId;
      const result = await idempotency.run(
        ["recordInvestmentInterest", investmentId, payload],
        (idempotencyKey) => recordInvestmentInterest(investmentId, payload, idempotencyKey)
      );
      if (!result.success) {
        setError(result.error ?? "Failed to record interest");
        return;
      }
      // The line is consumed: drop it from the cache and refetch (while the key is still live), so
      // a reopened dialog does not briefly offer it
      void reloadLines(
        (current) =>
          current && {
            ...current,
            lines: current.lines.filter((l) => l.id !== payload.bankStatementLineId),
          }
      );
      onSuccess();
      router.refresh();
      setDialogOpen(false);
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent className="sm:max-w-lg" data-testid="record-investment-interest-dialog">
        <DialogHeader>
          <DialogTitle>Record interest</DialogTitle>
          <DialogDescription>
            Section 86(4) interest is the client&apos;s, less the Legal Practitioners&apos; Fidelity
            Fund&apos;s 5%. The entry posts at once.
          </DialogDescription>
        </DialogHeader>

        <Form {...form}>
          {/* noValidate: the schema is the authority (a native step check must not block 7.50) */}
          <form noValidate onSubmit={form.handleSubmit(handleSubmit)} className="space-y-4">
            <FormField
              control={form.control}
              name="bankStatementLineId"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Statement line</FormLabel>
                  <FormControl>
                    <select
                      className={nativeSelectClassName}
                      name={field.name}
                      ref={field.ref}
                      onBlur={field.onBlur}
                      value={field.value ?? ""}
                      onChange={(e) => selectLine(e.target.value)}
                      aria-invalid={lineGone || undefined}
                      // The field has no schema error of its own; while the line is gone it carries
                      // the recovery instruction beside its regular description
                      aria-describedby={
                        lineGone ? `${lineDescriptionId} ${lineGoneId}` : lineDescriptionId
                      }
                      aria-errormessage={lineGone ? lineGoneId : undefined}
                      data-testid="interest-line-select"
                    >
                      {lineGone && (
                        <option value={lineId} disabled>
                          Selected line no longer available
                        </option>
                      )}
                      <option value="">Bank advice — no statement line</option>
                      {lines.map((l) => (
                        <option key={l.id} value={l.id}>
                          {`Line #${l.lineNumber}, ${formatLocalDate(l.transactionDate)} — ${formatCurrency(l.amount, currency)}`}
                        </option>
                      ))}
                    </select>
                  </FormControl>
                  <FormDescription
                    id={lineDescriptionId}
                    data-testid={draftInUse ? undefined : "interest-line-no-draft"}
                  >
                    {loadingLines
                      ? "Loading the investment account's unmatched credits…"
                      : draftInUse
                        ? "An unmatched credit on the statement of the investment account's draft reconciliation."
                        : NO_DRAFT_MESSAGE}
                  </FormDescription>
                  {lineGone && (
                    <p
                      id={lineGoneId}
                      role="alert"
                      className="text-destructive text-sm"
                      data-testid="interest-line-gone"
                    >
                      {LINE_GONE_MESSAGE}
                    </p>
                  )}
                  {linesError && (
                    <div
                      role="alert"
                      className="flex items-center justify-between gap-3 text-sm"
                      data-testid="interest-lines-error"
                    >
                      <span className="text-destructive">
                        The statement lines could not be loaded; a bank advice can still be
                        recorded.
                      </span>
                      <Button
                        type="button"
                        variant="outline"
                        size="sm"
                        onClick={() => void reloadLines()}
                      >
                        Retry
                      </Button>
                    </div>
                  )}
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="presentation"
              render={({ field }) => (
                <FormItem>
                  <FormLabel id={presentationLabelId}>How did the bank credit it?</FormLabel>
                  <FormControl>
                    {/* A label's htmlFor cannot name a radiogroup div: name it by the label's id */}
                    <RadioGroup
                      aria-labelledby={presentationLabelId}
                      value={field.value ?? ""}
                      onValueChange={(v) => selectPresentation(v as InterestPresentation)}
                    >
                      {PRESENTATIONS.map((value) => (
                        <div key={value} className="flex items-center gap-2">
                          <RadioGroupItem
                            value={value}
                            id={`interest-presentation-${value}`}
                            disabled={value === "GROSS" && !line}
                          />
                          <Label htmlFor={`interest-presentation-${value}`} className="font-normal">
                            {INTEREST_PRESENTATION_LABELS[value]}
                          </Label>
                        </div>
                      ))}
                    </RadioGroup>
                  </FormControl>
                  {!line && !lineGone && (
                    <FormDescription data-testid="interest-bank-advice-note">
                      Without a statement line this is a bank advice: the Fund&apos;s 5% was paid at
                      source, so only the client&apos;s share reached the account.
                    </FormDescription>
                  )}
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="entryDate"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Date credited</FormLabel>
                  <FormControl>
                    <Input
                      type="date"
                      min={depositDate}
                      max={todayInSA()}
                      readOnly={dateFromLine}
                      aria-required={!dateFromLine || undefined}
                      {...field}
                    />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="grossAmount"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Gross interest</FormLabel>
                  <FormControl>
                    <Input
                      type="number"
                      step="0.01"
                      min="0.01"
                      readOnly={grossFromLine}
                      aria-required={!grossFromLine || undefined}
                      name={field.name}
                      ref={field.ref}
                      onBlur={field.onBlur}
                      value={field.value ?? ""}
                      onChange={(e) => field.onChange(amountOrUndefined(e.target.value))}
                    />
                  </FormControl>
                  {line && presentation === "NET" && (
                    <FormDescription>
                      The line is the client&apos;s 95%; enter the gross the bank advised.
                    </FormDescription>
                  )}
                  <FormMessage />
                </FormItem>
              )}
            />

            <FormField
              control={form.control}
              name="fundShareAmount"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Fund&apos;s 5% as the bank shows it</FormLabel>
                  <FormControl>
                    <Input
                      type="number"
                      step="0.01"
                      min="0"
                      name={field.name}
                      ref={field.ref}
                      onBlur={field.onBlur}
                      value={field.value ?? ""}
                      onChange={(e) => field.onChange(amountOrUndefined(e.target.value))}
                    />
                  </FormControl>
                  <FormDescription>
                    Optional — leave empty to use 5% of the gross. The bank&apos;s figure may differ
                    by R0,01.
                  </FormDescription>
                  <FormMessage />
                </FormItem>
              )}
            />

            <InterestShares
              gross={grossAmount}
              typedFundShare={fundShareAmount}
              currency={currency}
            />

            <UnsettledSubmitNotice
              show={idempotency.unsettled}
              onSubmitAsNew={idempotency.discardUnsettled}
            />
            {error && (
              <p role="alert" className="text-destructive text-sm">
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
              <Button type="submit" disabled={isSubmitting || lineGone}>
                {isSubmitting ? (
                  <>
                    <Loader2 className="mr-1.5 size-4 animate-spin" />
                    Recording...
                  </>
                ) : (
                  "Record interest"
                )}
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
