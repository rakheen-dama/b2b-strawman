"use client";

import { useRouter } from "next/navigation";
import { useEffect, useRef } from "react";
import { Input } from "@b2mash/ui/input";
import { onAccountSwitch } from "@/lib/trust/account-switch-event";

type Query = Readonly<Record<string, string | undefined>>;

interface TransactionFiltersProps {
  slug: string;
  /** The page's query: a filter change keeps every param (account and closed too) but `page`. */
  search: Query;
}

export function TransactionFilters({ slug, search }: TransactionFiltersProps) {
  const router = useRouter();
  const searchRef = useRef(search);
  /** The ids typed and not sent yet, by field. */
  const pendingRef = useRef<Query>({});
  const timerRef = useRef<ReturnType<typeof setTimeout>>(undefined);

  // The timer reads the query of the page on screen when it fires, not when the id was typed
  useEffect(() => {
    searchRef.current = search;
  }, [search]);

  // What is still waiting was typed on one account and goes with it: when a switch starts (these
  // filters stay until the other account has loaded, and would undo it) and on unmount
  useEffect(() => {
    const dropPending = () => {
      clearTimeout(timerRef.current);
      pendingRef.current = {};
    };
    const stopListening = onAccountSwitch(dropPending);
    return () => {
      stopListening();
      dropPending();
    };
  }, []);

  function navigate(overrides: Query) {
    const merged = { ...searchRef.current, ...pendingRef.current, ...overrides };
    clearTimeout(timerRef.current);
    pendingRef.current = {};
    const params = new URLSearchParams();
    for (const [key, value] of Object.entries(merged)) {
      if (value && key !== "page") params.set(key, value);
    }
    const qs = params.toString();
    router.push(`/org/${slug}/trust-accounting/transactions${qs ? `?${qs}` : ""}`);
  }

  function handleDateChange(field: "dateFrom" | "dateTo", value: string) {
    navigate({ [field]: value || undefined });
  }

  function handleTextChange(field: "customerId" | "projectId", value: string) {
    clearTimeout(timerRef.current);
    pendingRef.current = { ...pendingRef.current, [field]: value || undefined };
    timerRef.current = setTimeout(() => navigate({}), 500);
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
          className="w-52"
        />
      </div>
    </div>
  );
}
