"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef } from "react";
import { Input } from "@b2mash/ui/input";

type TextField = "customerId" | "projectId";

interface TransactionFiltersProps {
  slug: string;
  /** The page's query: a filter change keeps every param (account and closed too) but `page`. */
  search: Readonly<Record<string, string | undefined>>;
}

export function TransactionFilters({ slug, search }: TransactionFiltersProps) {
  const router = useRouter();
  const pendingRef = useRef<{
    field: TextField;
    value: string;
    timer: ReturnType<typeof setTimeout>;
  } | null>(null);

  // What is still waiting was typed on one account: it goes with the filters (the page mounts new
  // ones for another account)
  useEffect(
    () => () => {
      if (pendingRef.current) clearTimeout(pendingRef.current.timer);
    },
    []
  );

  const navigate = useCallback(
    (overrides: Record<string, string | undefined>) => {
      const merged = { ...search, ...overrides };
      const params = new URLSearchParams();
      for (const [key, value] of Object.entries(merged)) {
        if (value && key !== "page") params.set(key, value);
      }
      const qs = params.toString();
      router.push(`/org/${slug}/trust-accounting/transactions${qs ? `?${qs}` : ""}`);
    },
    [router, slug, search]
  );

  function handleDateChange(field: "dateFrom" | "dateTo", value: string) {
    navigate({ [field]: value || undefined });
  }

  // Also when the field is left: sent later, it would undo a switch of account that is still
  // loading (these filters, and their account, stay until it has loaded)
  function applyPending() {
    const pending = pendingRef.current;
    if (!pending) return;
    clearTimeout(pending.timer);
    pendingRef.current = null;
    navigate({ [pending.field]: pending.value || undefined });
  }

  function handleTextChange(field: TextField, value: string) {
    if (pendingRef.current) clearTimeout(pendingRef.current.timer);
    pendingRef.current = { field, value, timer: setTimeout(applyPending, 500) };
  }

  return (
    <div className="flex flex-wrap items-end gap-4" data-testid="advanced-filters">
      <div className="flex flex-col gap-1">
        <label
          htmlFor="filter-dateFrom"
          className="text-sm font-medium text-slate-600 dark:text-slate-400"
        >
          From
        </label>
        <Input
          id="filter-dateFrom"
          type="date"
          defaultValue={search.dateFrom ?? ""}
          onChange={(e) => handleDateChange("dateFrom", e.target.value)}
          className="w-40"
        />
      </div>

      <div className="flex flex-col gap-1">
        <label
          htmlFor="filter-dateTo"
          className="text-sm font-medium text-slate-600 dark:text-slate-400"
        >
          To
        </label>
        <Input
          id="filter-dateTo"
          type="date"
          defaultValue={search.dateTo ?? ""}
          onChange={(e) => handleDateChange("dateTo", e.target.value)}
          className="w-40"
        />
      </div>

      <div className="flex flex-col gap-1">
        <label
          htmlFor="filter-customerId"
          className="text-sm font-medium text-slate-600 dark:text-slate-400"
        >
          Client ID
        </label>
        <Input
          id="filter-customerId"
          type="text"
          placeholder="Client UUID"
          defaultValue={search.customerId ?? ""}
          onChange={(e) => handleTextChange("customerId", e.target.value)}
          onBlur={applyPending}
          className="w-52"
        />
      </div>

      <div className="flex flex-col gap-1">
        <label
          htmlFor="filter-projectId"
          className="text-sm font-medium text-slate-600 dark:text-slate-400"
        >
          Matter ID
        </label>
        <Input
          id="filter-projectId"
          type="text"
          placeholder="Matter UUID"
          defaultValue={search.projectId ?? ""}
          onChange={(e) => handleTextChange("projectId", e.target.value)}
          onBlur={applyPending}
          className="w-52"
        />
      </div>
    </div>
  );
}
