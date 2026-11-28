"use client";

import { useState } from "react";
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
import { reopenCourtDate } from "@/lib/actions/court-dates";

interface ReopenCourtDateDialogProps {
  slug: string;
  courtDateId: string;
  /** The status the court date goes back to (`CourtDate.statusBeforeOutcome`). */
  reopensTo: "SCHEDULED" | "POSTPONED";
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onSuccess?: () => void;
}

/**
 * D-132: confirms undoing a recorded outcome. The court date goes back to the status it had before
 * the outcome was recorded; the removed outcome stays in the audit log.
 */
export function ReopenCourtDateDialog({
  slug,
  courtDateId,
  reopensTo,
  open,
  onOpenChange,
  onSuccess,
}: ReopenCourtDateDialogProps) {
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleReopen() {
    setError(null);
    setIsSubmitting(true);
    try {
      const result = await reopenCourtDate(slug, courtDateId);
      if (result.success) {
        onOpenChange(false);
        onSuccess?.();
      } else {
        setError(result.error ?? "Failed to reopen the court date");
      }
    } catch {
      setError("An unexpected error occurred");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <AlertDialog
      open={open}
      onOpenChange={(next) => {
        // Escape / Cancel while the reopen is in flight: stay open so its result is shown.
        if (isSubmitting) return;
        if (next) setError(null);
        onOpenChange(next);
      }}
    >
      <AlertDialogContent data-testid="reopen-court-date-dialog">
        <AlertDialogHeader>
          <AlertDialogTitle>Reopen Court Date</AlertDialogTitle>
          <AlertDialogDescription>
            {reopensTo === "POSTPONED"
              ? "The recorded outcome is removed and this court date goes back to Postponed, with its postponement note if it had one. Its rescheduled date is not changed."
              : "The recorded outcome is removed and this court date goes back to Scheduled, so it can be postponed, cancelled or given an outcome again. The client portal no longer shows it as completed."}{" "}
            The removed outcome stays in the audit log.
          </AlertDialogDescription>
        </AlertDialogHeader>
        {error && <p className="text-sm text-red-600">{error}</p>}
        <AlertDialogFooter>
          <AlertDialogCancel disabled={isSubmitting}>Cancel</AlertDialogCancel>
          <AlertDialogAction
            disabled={isSubmitting}
            onClick={(e) => {
              // Keep the dialog open until the reopen settles (Radix closes it on Action click).
              e.preventDefault();
              void handleReopen();
            }}
          >
            {isSubmitting ? "Reopening..." : "Reopen"}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
