"use client";

import { useState } from "react";
import { Button } from "@b2mash/ui/button";
import { Plus } from "lucide-react";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
import { RecordDepositDialog } from "./RecordDepositDialog";
import { RecordPaymentDialog } from "./RecordPaymentDialog";
import { RecordTransferDialog } from "./RecordTransferDialog";
import { RecordFeeTransferDialog } from "./RecordFeeTransferDialog";
import { RecordRefundDialog } from "./RecordRefundDialog";
import type { TrustPickerCustomer } from "./TrustEntityPickers";

interface TransactionActionsProps {
  /**
   * The account every dialog here posts to. The page keys the component by it: another account
   * closes an open dialog, it never re-targets one.
   */
  account: PostingAccount;
  slug: string;
  /**
   * Client roster for the embedded picker dialogs (Deposit / Payment /
   * Refund). Server-fetched by the parent page.
   */
  customers: TrustPickerCustomer[];
  /** TrustAccount.lockedThrough of the account (650D): the dialogs warn on a date on or before it. */
  lockedThrough: string | null;
}

export function TransactionActions({
  account,
  slug,
  customers,
  lockedThrough,
}: TransactionActionsProps) {
  const [depositOpen, setDepositOpen] = useState(false);
  const [paymentOpen, setPaymentOpen] = useState(false);
  const [transferOpen, setTransferOpen] = useState(false);
  const [feeTransferOpen, setFeeTransferOpen] = useState(false);
  const [refundOpen, setRefundOpen] = useState(false);

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button size="sm" data-testid="record-transaction-button">
            <Plus className="mr-1.5 size-4" />
            Record Transaction
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end">
          <DropdownMenuItem onClick={() => setDepositOpen(true)}>Record Deposit</DropdownMenuItem>
          <DropdownMenuItem onClick={() => setPaymentOpen(true)}>Record Payment</DropdownMenuItem>
          <DropdownMenuItem onClick={() => setTransferOpen(true)}>Record Transfer</DropdownMenuItem>
          <DropdownMenuItem onClick={() => setFeeTransferOpen(true)}>
            Record Fee Transfer
          </DropdownMenuItem>
          <DropdownMenuItem onClick={() => setRefundOpen(true)}>Record Refund</DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>

      <RecordDepositDialog
        account={account}
        slug={slug}
        open={depositOpen}
        onOpenChange={setDepositOpen}
        lockedThrough={lockedThrough}
        customers={customers}
      />
      <RecordPaymentDialog
        account={account}
        open={paymentOpen}
        onOpenChange={setPaymentOpen}
        lockedThrough={lockedThrough}
        customers={customers}
      />
      <RecordTransferDialog
        account={account}
        open={transferOpen}
        onOpenChange={setTransferOpen}
        lockedThrough={lockedThrough}
      />
      <RecordFeeTransferDialog
        account={account}
        open={feeTransferOpen}
        onOpenChange={setFeeTransferOpen}
        lockedThrough={lockedThrough}
      />
      <RecordRefundDialog
        account={account}
        open={refundOpen}
        onOpenChange={setRefundOpen}
        lockedThrough={lockedThrough}
        customers={customers}
      />
    </>
  );
}
