"use client";

import { useRef, useState } from "react";
import { cn } from "@/lib/utils";
import { Button } from "@b2mash/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import {
  Command,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
} from "@/components/ui/command";
import { Check, ChevronsUpDown, Loader2, X } from "lucide-react";
import {
  fetchEntityOptionsAction,
  type EntityOption,
} from "@/app/(app)/org/[slug]/reports/[reportSlug]/actions";
import { entityNounLabel } from "@/components/audit/entity-type-labels";

/**
 * Lower-case display noun for the backend report parameter `entityType` (`project` → "matter").
 * Other types split their camelCase into words (`trustAccount` → "trust account", G89-F19).
 * The wire value is passed to the server action unchanged; only the copy uses the legal noun.
 */
function entityDisplayNoun(entityType: string): string {
  const noun = entityNounLabel(entityType) ?? entityType.replace(/([a-z0-9])([A-Z])/g, "$1 $2");
  return noun.toLowerCase();
}

interface EntityPickerProps {
  entityType: string;
  value: string;
  onChange: (value: string) => void;
  disabled?: boolean;
  hasError?: boolean;
  id?: string;
  /**
   * 682A (§20.3.10): the label of the empty choice ("All banking accounts", "All trust
   * accounts") of an optional parameter — the trigger text while nothing is chosen, and the first
   * item, which submits "". Required parameters never get one.
   */
  allLabel?: string;
}

export function EntityPicker({
  entityType,
  value,
  onChange,
  disabled,
  hasError,
  id,
  allLabel,
}: EntityPickerProps) {
  const [open, setOpen] = useState(false);
  const [options, setOptions] = useState<EntityOption[]>([]);
  const [isLoading, setIsLoading] = useState(false);
  const [fetchError, setFetchError] = useState<string | null>(null);
  const hasFetched = useRef(false);

  function handleOpenChange(nextOpen: boolean) {
    setOpen(nextOpen);
    if (nextOpen && !hasFetched.current) {
      hasFetched.current = true;
      setIsLoading(true);
      setFetchError(null);

      fetchEntityOptionsAction(entityType).then((result) => {
        if (result.data) {
          setOptions(result.data);
        } else {
          setFetchError(result.error ?? "Failed to load options.");
          hasFetched.current = false;
        }
        setIsLoading(false);
      });
    }
  }

  const selectedOption = options.find((o) => o.id === value);
  const entityNoun = entityDisplayNoun(entityType);

  return (
    <div className="flex items-center gap-1.5">
      <Popover open={open} onOpenChange={handleOpenChange}>
        <PopoverTrigger asChild>
          <Button
            id={id}
            variant="outline"
            role="combobox"
            aria-expanded={open}
            disabled={disabled}
            className={cn(
              "w-full justify-between font-normal",
              !value && !allLabel && "text-muted-foreground",
              hasError && "border-red-500"
            )}
          >
            {selectedOption?.label ??
              (value === "" && allLabel ? allLabel : `Select a ${entityNoun}…`)}
            <ChevronsUpDown className="ml-auto size-4 shrink-0 opacity-50" />
          </Button>
        </PopoverTrigger>
        <PopoverContent className="w-[var(--radix-popover-trigger-width)] p-0" align="start">
          <Command>
            <CommandInput placeholder={`Search ${entityNoun}s…`} />
            <CommandList>
              {isLoading && (
                <div className="flex items-center justify-center py-6">
                  <Loader2 className="text-muted-foreground size-4 animate-spin" />
                </div>
              )}
              {fetchError && (
                <div className="px-3 py-6 text-center text-sm text-red-600">{fetchError}</div>
              )}
              {!isLoading && !fetchError && (
                <>
                  <CommandEmpty>No {entityNoun}s found.</CommandEmpty>
                  <CommandGroup>
                    {allLabel && (
                      <CommandItem
                        value={allLabel}
                        onSelect={() => {
                          onChange("");
                          setOpen(false);
                        }}
                      >
                        <Check
                          className={cn("mr-2 size-4", value === "" ? "opacity-100" : "opacity-0")}
                        />
                        <span>{allLabel}</span>
                      </CommandItem>
                    )}
                    {options.map((option) => (
                      <CommandItem
                        key={option.id}
                        value={`${option.label} ${option.secondaryLabel ?? ""}`}
                        onSelect={() => {
                          onChange(option.id);
                          setOpen(false);
                        }}
                      >
                        <Check
                          className={cn(
                            "mr-2 size-4",
                            value === option.id ? "opacity-100" : "opacity-0"
                          )}
                        />
                        <div className="flex flex-col">
                          <span>{option.label}</span>
                          {option.secondaryLabel && (
                            <span className="text-muted-foreground text-xs">
                              {option.secondaryLabel}
                            </span>
                          )}
                        </div>
                      </CommandItem>
                    ))}
                  </CommandGroup>
                </>
              )}
            </CommandList>
          </Command>
        </PopoverContent>
      </Popover>

      {value && !disabled && (
        <Button
          type="button"
          variant="ghost"
          size="icon"
          className="size-8 shrink-0"
          onClick={() => onChange("")}
          aria-label="Clear selection"
        >
          <X className="size-4" />
        </Button>
      )}
    </div>
  );
}
