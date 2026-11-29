import { Lock } from "lucide-react";

/**
 * Shown on a CLOSED matter (founder ruling 2026-11-29): new work and billing are locked until the
 * matter is reopened through the closure reopen. Comments, documents, correspondence and payments
 * on existing fee notes stay open. Modelled on `ArchivedProjectBanner`; the Reopen action lives in
 * the matter hero.
 */
export function ClosedMatterBanner() {
  return (
    <div
      data-testid="closed-matter-banner"
      role="status"
      className="flex items-center gap-2 rounded-lg border border-slate-300 bg-slate-100 px-4 py-3 dark:border-slate-700 dark:bg-slate-900"
    >
      <Lock className="size-4 shrink-0 text-slate-500 dark:text-slate-400" aria-hidden />
      <p className="text-sm font-medium text-slate-700 dark:text-slate-300">
        This matter is closed. Reopen it to add work or bill it.
      </p>
    </div>
  );
}
