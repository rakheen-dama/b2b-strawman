"use client";

import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { FilePlus2, Loader2 } from "lucide-react";
import { Button } from "@b2mash/ui/button";
import { Input } from "@b2mash/ui/input";
import { Label } from "@b2mash/ui/label";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Textarea } from "@/components/ui/textarea";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import {
  Form,
  FormControl,
  FormDescription,
  FormField,
  FormItem,
  FormLabel,
  FormMessage,
} from "@/components/ui/form";
import { DialogAccountLine } from "@/components/trust/DialogAccountLine";
import { InterestShares } from "@/components/trust/InterestShares";
import { formatCurrency, formatLocalDate } from "@/lib/format";
import { nativeSelectClassName } from "@/lib/styles/native-select";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
import { distinctOptionLabels, investmentLabel } from "@/lib/trust/account-label";
import {
  INTEREST_PRESENTATION_LABELS,
  STATEMENT_LINE_CLASSIFICATIONS,
  type BankStatementLineResponse,
  type InterestPresentation,
  type TrustAccountSection,
  type TrustInvestment,
} from "@/lib/types";
import {
  recordFromStatementSchemaFor,
  type RecordFromStatementFormData,
} from "@/lib/schemas/trust";

interface RecordFromStatementDialogProps {
  /** The reconciled account: the line's own. */
  account: PostingAccount;
  /** An UNMATCHED line; its sign picks the classifications offered. */
  line: BankStatementLineResponse;
  currency: string;
  /** The reconciled account's section: with the line's sign, picks the classifications offered. */
  accountSection?: TrustAccountSection;
  /** A section 86(4) account's ACTIVE investments: the one the interest is recorded against. */
  investments?: TrustInvestment[];
  disabled?: boolean;
  /** Records the line; a refusal comes back as `error` and is shown in the dialog. */
  onRecord: (
    lineId: string,
    input: RecordFromStatementFormData
  ) => Promise<{ success: boolean; error?: string }>;
}

/**
 * Record from statement (647A, ADR-380): the firm confirms what an unmatched bank statement line
 * is, and the entry is posted dated the line's date. Owns its trigger (a plain button beside
 * Exclude — never an adjacent `asChild` trigger). Offers only the classifications that agree with
 * the line's sign; a bank charge also asks whether it is on the Fidelity Fund's recoverable list
 * (the firm's assertion — Kazi does not check it, ADR-381) and its VAT. The parser's suggestion
 * (647C) pre-selects a classification; the firm still confirms it. A credit can also be recorded
 * as an unidentified deposit (647B, ADR-376), held as an item until its owner is identified. The
 * choices follow the line's sign and the account's section (648B, §16.6.1): on a section 86(4)
 * investment account a credit is the investment's interest — the firm names the investment and
 * how the bank credited it (GROSS: the line is the gross; NET: the line is the client's 95% and
 * the firm types the gross the bank advised), and sees the Fund's 5% and the client's share. The
 * server's refusals remain the authority and are shown here.
 */
export function RecordFromStatementDialog({
  account,
  line,
  currency,
  accountSection = "S86_2",
  investments = [],
  disabled = false,
  onRecord,
}: RecordFromStatementDialogProps) {
  const [open, setOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const sign = line.amount >= 0 ? 1 : -1;
  const choices = STATEMENT_LINE_CLASSIFICATIONS.filter(
    (c) => c.lineSign === sign && c.sections.includes(accountSection)
  );
  // 647C (§16.3.5): the parser's suggestion pre-selects the classification — only when it is one
  // the line's sign allows (a mismatched or not-yet-offered code pre-selects nothing). Never
  // submitted on its own: the firm still presses Record.
  const suggested = choices.find((c) => c.value === line.suggestedClassification)?.value;

  const form = useForm<RecordFromStatementFormData>({
    resolver: zodResolver(recordFromStatementSchemaFor(Math.abs(line.amount))),
    defaultValues: {
      classification: suggested,
      chargeRecoverable: undefined,
      chargeVatAmount: undefined,
      investmentId: "",
      presentation: undefined,
      grossAmount: undefined,
      notes: "",
    },
  });
  const [classification, presentation, grossAmount] = useWatch({
    control: form.control,
    name: ["classification", "presentation", "grossAmount"],
  });
  // FU-95-7 review: an investment is named by its masked label, so each option also carries the
  // placement date and amount, and options still alike are numbered (never two the same text)
  const investmentOptions = distinctOptionLabels(
    investments,
    (inv) =>
      `${inv.clientName ?? "—"} — ${investmentLabel(inv)} · placed ${formatLocalDate(inv.depositDate)} · ${formatCurrency(inv.principal, currency)}`
  );
  // GROSS: the line is the gross (shown, never typed); NET: the gross the bank advised
  const shownGross = presentation === "GROSS" ? Math.abs(line.amount) : grossAmount;

  function handleOpenChange(next: boolean) {
    // Escape / overlay / X while a record is in flight: stay open so its outcome (and any refusal)
    // is shown. The successful-submit path closes through setDialogOpen.
    if (!next && isSubmitting) return;
    setDialogOpen(next);
  }

  function setDialogOpen(next: boolean) {
    setOpen(next);
    if (!next) {
      setError(null);
      form.reset();
    }
  }

  async function handleSubmit(values: RecordFromStatementFormData) {
    setError(null);
    setIsSubmitting(true);
    try {
      const result = await onRecord(line.id, values);
      if (!result.success) {
        setError(result.error ?? "Failed to record the line");
        return;
      }
      setDialogOpen(false);
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <>
      <Button
        type="button"
        variant="ghost"
        size="sm"
        disabled={disabled}
        onClick={() => setOpen(true)}
        data-testid={`record-btn-${line.id}`}
      >
        <FilePlus2 className="mr-1 size-3" />
        Record from statement
      </Button>

      <Dialog open={open} onOpenChange={handleOpenChange}>
        <DialogContent className="sm:max-w-lg" data-testid="record-from-statement-dialog">
          <DialogHeader>
            <DialogTitle>Record from statement</DialogTitle>
            <DialogAccountLine word="On" account={account} />
            <DialogDescription>
              Line #{line.lineNumber}, {formatLocalDate(line.transactionDate)} — {line.description}{" "}
              — {formatCurrency(Math.abs(line.amount), currency)}
              {line.amount < 0 ? " DR" : " CR"}. The entry is dated the line&apos;s date and posts
              at once; unmatching the line reverses it.
            </DialogDescription>
          </DialogHeader>

          <Form {...form}>
            {/* noValidate: the schema is the authority (a native step check must not silently
                block a valid VAT such as 7.50). */}
            <form noValidate onSubmit={form.handleSubmit(handleSubmit)} className="space-y-4">
              <FormField
                control={form.control}
                name="classification"
                render={({ field }) => (
                  <FormItem>
                    <FormLabel>What is this line?</FormLabel>
                    <FormControl>
                      <RadioGroup
                        value={field.value ?? ""}
                        onValueChange={field.onChange}
                        data-testid="classification-radio"
                      >
                        {choices.map((choice) => (
                          <div key={choice.value} className="flex items-center gap-2">
                            <RadioGroupItem
                              value={choice.value}
                              id={`classification-${choice.value}`}
                            />
                            <Label
                              htmlFor={`classification-${choice.value}`}
                              className="font-normal"
                            >
                              {choice.label}
                            </Label>
                          </div>
                        ))}
                      </RadioGroup>
                    </FormControl>
                    {suggested && field.value === suggested && (
                      <FormDescription data-testid="classification-suggested-note">
                        Suggested from the line&apos;s description — check it before recording.
                      </FormDescription>
                    )}
                    {field.value === "UNIDENTIFIED_DEPOSIT" && (
                      <FormDescription data-testid="classification-unidentified-note">
                        Held on the unidentified deposits ledger until you identify the owner.
                      </FormDescription>
                    )}
                    <FormMessage />
                  </FormItem>
                )}
              />

              {classification === "INVESTMENT_INTEREST" && (
                <>
                  <FormField
                    control={form.control}
                    name="investmentId"
                    render={({ field }) => (
                      <FormItem>
                        <FormLabel>Investment</FormLabel>
                        <FormControl>
                          <select
                            className={nativeSelectClassName}
                            data-testid="interest-investment-select"
                            {...field}
                            value={field.value ?? ""}
                          >
                            <option value="">Select an investment</option>
                            {investments.map((inv) => (
                              <option key={inv.id} value={inv.id}>
                                {investmentOptions.get(inv.id)}
                              </option>
                            ))}
                          </select>
                        </FormControl>
                        <FormMessage />
                      </FormItem>
                    )}
                  />
                  <FormField
                    control={form.control}
                    name="presentation"
                    render={({ field }) => (
                      <FormItem>
                        <FormLabel>How did the bank credit it?</FormLabel>
                        <FormControl>
                          <RadioGroup
                            value={field.value ?? ""}
                            onValueChange={(v) => {
                              field.onChange(v as InterestPresentation);
                              form.resetField("grossAmount");
                            }}
                            data-testid="interest-presentation-radio"
                          >
                            {(["GROSS", "NET"] as const).map((value) => (
                              <div key={value} className="flex items-center gap-2">
                                <RadioGroupItem value={value} id={`presentation-${value}`} />
                                <Label htmlFor={`presentation-${value}`} className="font-normal">
                                  {INTEREST_PRESENTATION_LABELS[value]}
                                </Label>
                              </div>
                            ))}
                          </RadioGroup>
                        </FormControl>
                        <FormMessage />
                      </FormItem>
                    )}
                  />
                  {presentation && (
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
                              readOnly={presentation === "GROSS"}
                              data-testid="interest-gross-input"
                              name={field.name}
                              ref={field.ref}
                              onBlur={field.onBlur}
                              value={shownGross ?? ""}
                              onChange={(e) =>
                                field.onChange(
                                  e.target.value === "" ? undefined : parseFloat(e.target.value)
                                )
                              }
                            />
                          </FormControl>
                          <FormDescription>
                            {presentation === "GROSS"
                              ? "The line is the gross; the Fund's 5% leaves in a separate debit."
                              : "The line is the client's 95%; enter the gross the bank advised."}
                          </FormDescription>
                          <FormMessage />
                        </FormItem>
                      )}
                    />
                  )}
                  <InterestShares gross={shownGross} currency={currency} />
                </>
              )}

              {classification === "BANK_CHARGE" && (
                <>
                  <FormField
                    control={form.control}
                    name="chargeRecoverable"
                    render={({ field }) => (
                      <FormItem>
                        <FormLabel>Recoverable from the Fidelity Fund?</FormLabel>
                        <FormControl>
                          <RadioGroup
                            value={field.value === undefined ? "" : field.value ? "yes" : "no"}
                            onValueChange={(v) => field.onChange(v === "yes")}
                            data-testid="charge-recoverable-radio"
                          >
                            <div className="flex items-center gap-2">
                              <RadioGroupItem value="yes" id="charge-recoverable-yes" />
                              <Label htmlFor="charge-recoverable-yes" className="font-normal">
                                Recoverable
                              </Label>
                            </div>
                            <div className="flex items-center gap-2">
                              <RadioGroupItem value="no" id="charge-recoverable-no" />
                              <Label htmlFor="charge-recoverable-no" className="font-normal">
                                Not recoverable
                              </Label>
                            </div>
                          </RadioGroup>
                        </FormControl>
                        <FormDescription>
                          Is this charge on the Legal Practitioners&apos; Fidelity Fund&apos;s list
                          of recoverable bank charges?
                        </FormDescription>
                        <FormMessage />
                      </FormItem>
                    )}
                  />
                  <FormField
                    control={form.control}
                    name="chargeVatAmount"
                    render={({ field }) => (
                      <FormItem>
                        <FormLabel>VAT included in the charge</FormLabel>
                        <FormControl>
                          <Input
                            type="number"
                            step="0.01"
                            min="0"
                            data-testid="charge-vat-input"
                            name={field.name}
                            ref={field.ref}
                            onBlur={field.onBlur}
                            value={field.value ?? ""}
                            onChange={(e) =>
                              field.onChange(
                                e.target.value === "" ? undefined : parseFloat(e.target.value)
                              )
                            }
                          />
                        </FormControl>
                        <FormDescription>Enter 0 if the charge carries no VAT.</FormDescription>
                        <FormMessage />
                      </FormItem>
                    )}
                  />
                </>
              )}

              <FormField
                control={form.control}
                name="notes"
                render={({ field }) => (
                  <FormItem>
                    <FormLabel>Notes (optional)</FormLabel>
                    <FormControl>
                      <Textarea maxLength={2000} data-testid="record-notes-input" {...field} />
                    </FormControl>
                    <FormMessage />
                  </FormItem>
                )}
              />

              {error && (
                <p role="alert" className="text-sm text-red-600 dark:text-red-400">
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
                <Button type="submit" disabled={isSubmitting} data-testid="record-submit">
                  {isSubmitting ? (
                    <>
                      <Loader2 className="mr-1.5 size-4 animate-spin" />
                      Recording...
                    </>
                  ) : (
                    "Record"
                  )}
                </Button>
              </DialogFooter>
            </form>
          </Form>
        </DialogContent>
      </Dialog>
    </>
  );
}
