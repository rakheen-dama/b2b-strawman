"use client";

import { useState } from "react";
import { Plus } from "lucide-react";
import { Button } from "@b2mash/ui/button";
import { CreateTrustAccountDialog } from "@/components/trust/CreateTrustAccountDialog";
import type { TrustAccount } from "@/lib/types/trust";

interface AddTrustAccountButtonProps {
  variant?: "primary" | "empty-state";
  label?: string;
  /** 678A: the firm's accounts; whether one is primary decides the form's "Set as primary" tick. */
  accounts?: TrustAccount[];
}

export function AddTrustAccountButton({
  variant = "primary",
  label = "Add Account",
  accounts,
}: AddTrustAccountButtonProps) {
  const [open, setOpen] = useState(false);
  const hasPrimary = accounts?.some((a) => a.isPrimary) ?? false;

  return (
    <>
      <Button
        type="button"
        size="sm"
        variant={variant === "empty-state" ? "outline" : "accent"}
        onClick={() => setOpen(true)}
        data-testid="add-trust-account-button"
      >
        <Plus className="size-3.5" />
        {label}
      </Button>
      {/* Keyed: the form takes its default tick when it mounts, and the list changes on refresh */}
      <CreateTrustAccountDialog
        key={String(hasPrimary)}
        open={open}
        onOpenChange={setOpen}
        accounts={accounts}
      />
    </>
  );
}
