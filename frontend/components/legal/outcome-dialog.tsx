"use client";

import { useState } from "react";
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
import { outcomeSchema, type OutcomeFormData } from "@/lib/schemas/legal";
import { editOutcome, recordOutcome } from "@/lib/actions/court-dates";

interface OutcomeDialogProps {
  slug: string;
  courtDateId: string;
  /**
   * "record" (default) records the outcome of an open court date; "edit" corrects the outcome of a
   * HEARD one (D-132), prefilled with `currentOutcome`.
   */
  mode?: "record" | "edit";
  currentOutcome?: string | null;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onSuccess?: () => void;
}

const COPY = {
  record: {
    title: "Record Outcome",
    description: "Record the outcome of this court date hearing.",
    submit: "Record Outcome",
    submitting: "Recording...",
    failed: "Failed to record outcome",
  },
  edit: {
    title: "Edit Outcome",
    description:
      "Correct the recorded outcome of this court date. The previous outcome stays in the audit log.",
    submit: "Save Outcome",
    submitting: "Saving...",
    failed: "Failed to edit the outcome",
  },
} as const;

export function OutcomeDialog({
  slug,
  courtDateId,
  mode = "record",
  currentOutcome,
  open,
  onOpenChange,
  onSuccess,
}: OutcomeDialogProps) {
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const copy = COPY[mode];
  const initialOutcome = mode === "edit" ? (currentOutcome ?? "") : "";

  const form = useForm<OutcomeFormData>({
    resolver: zodResolver(outcomeSchema),
    defaultValues: {
      outcome: initialOutcome,
    },
  });

  async function onSubmit(values: OutcomeFormData) {
    setError(null);
    setIsSubmitting(true);

    try {
      const result =
        mode === "edit"
          ? await editOutcome(slug, courtDateId, values)
          : await recordOutcome(slug, courtDateId, values);
      if (result.success) {
        form.reset();
        onOpenChange(false);
        onSuccess?.();
      } else {
        setError(result.error ?? copy.failed);
      }
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(v) => {
        if (v) {
          setError(null);
          form.reset({ outcome: initialOutcome });
        }
        onOpenChange(v);
      }}
    >
      <DialogContent data-testid="outcome-dialog">
        <DialogHeader>
          <DialogTitle>{copy.title}</DialogTitle>
          <DialogDescription>{copy.description}</DialogDescription>
        </DialogHeader>
        <Form {...form}>
          <form onSubmit={form.handleSubmit(onSubmit)} className="space-y-4">
            <FormField
              control={form.control}
              name="outcome"
              render={({ field }) => (
                <FormItem>
                  <FormLabel>Outcome</FormLabel>
                  <FormControl>
                    <Textarea
                      placeholder="Describe the outcome of the hearing..."
                      maxLength={2000}
                      rows={4}
                      {...field}
                    />
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />

            {error && <p className="text-sm text-red-600">{error}</p>}

            <DialogFooter>
              <Button
                type="button"
                variant="plain"
                onClick={() => onOpenChange(false)}
                disabled={isSubmitting}
              >
                Cancel
              </Button>
              <Button type="submit" disabled={isSubmitting}>
                {isSubmitting ? copy.submitting : copy.submit}
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
