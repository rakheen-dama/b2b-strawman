package io.b2mash.b2b.b2bstrawman.billingrun.dto;

import io.b2mash.b2b.b2bstrawman.billingrun.BillingRun;
import io.b2mash.b2b.b2bstrawman.billingrun.BillingRunItemStatus;
import io.b2mash.b2b.b2bstrawman.billingrun.BillingRunStatus;
import io.b2mash.b2b.b2bstrawman.billingrun.EntryType;
import io.b2mash.b2b.b2bstrawman.expense.Expense;
import io.b2mash.b2b.b2bstrawman.expense.ExpenseCategory;
import io.b2mash.b2b.b2bstrawman.timeentry.TimeEntry;
import io.b2mash.b2b.b2bstrawman.verticals.legal.disbursement.LegalDisbursement;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class BillingRunDtos {

  private BillingRunDtos() {}

  public record CreateBillingRunRequest(
      @Size(max = 300, message = "name must be at most 300 characters") String name,
      @NotNull(message = "periodFrom is required") LocalDate periodFrom,
      @NotNull(message = "periodTo is required") LocalDate periodTo,
      @NotNull(message = "currency is required")
          @Size(min = 3, max = 3, message = "currency must be exactly 3 characters")
          String currency,
      boolean includeExpenses) {}

  public record BillingRunResponse(
      UUID id,
      String name,
      BillingRunStatus status,
      LocalDate periodFrom,
      LocalDate periodTo,
      String currency,
      boolean includeExpenses,
      Integer totalClients,
      Integer totalInvoices,
      BigDecimal totalAmount,
      Integer totalSent,
      Integer totalFailed,
      UUID createdBy,
      Instant createdAt,
      Instant updatedAt,
      Instant completedAt) {

    public static BillingRunResponse from(BillingRun run) {
      return new BillingRunResponse(
          run.getId(),
          run.getName(),
          run.getStatus(),
          run.getPeriodFrom(),
          run.getPeriodTo(),
          run.getCurrency(),
          run.isIncludeExpenses(),
          run.getTotalCustomers(),
          run.getTotalInvoices(),
          run.getTotalAmount(),
          run.getTotalSent(),
          run.getTotalFailed(),
          run.getCreatedBy(),
          run.getCreatedAt(),
          run.getUpdatedAt(),
          run.getCompletedAt());
    }
  }

  public record LoadPreviewRequest(List<UUID> clientIds) {}

  public record BillingRunPreviewResponse(
      UUID billingRunId,
      int totalClients,
      BigDecimal totalUnbilledAmount,
      List<BillingRunItemResponse> items) {}

  public record BillingRunItemResponse(
      UUID id,
      UUID clientId,
      String clientName,
      BillingRunItemStatus status,
      BigDecimal unbilledTimeAmount,
      BigDecimal unbilledExpenseAmount,
      int unbilledTimeCount,
      int unbilledExpenseCount,
      BigDecimal totalUnbilledAmount,
      boolean hasPrerequisiteIssues,
      String prerequisiteIssueReason,
      UUID invoiceId,
      String failureReason,
      // EXCLUDED because every entry this run could bill is on a CLOSED or ARCHIVED matter
      // (founder ruling 2026-11-29): it cannot be included again until the matter is reopened.
      boolean lockedMattersOnly) {}

  public record TimeEntryResponse(
      UUID id,
      UUID taskId,
      UUID memberId,
      LocalDate date,
      int durationMinutes,
      String description,
      boolean billable,
      BigDecimal billingRateSnapshot,
      String billingRateCurrency,
      BigDecimal billableValue) {

    public static TimeEntryResponse from(TimeEntry te) {
      return new TimeEntryResponse(
          te.getId(),
          te.getTaskId(),
          te.getMemberId(),
          te.getDate(),
          te.getDurationMinutes(),
          te.getDescription(),
          te.isBillable(),
          te.getBillingRateSnapshot(),
          te.getBillingRateCurrency(),
          te.getBillableValue());
    }
  }

  public record ClientUnbilledSummary(
      UUID clientId,
      String clientName,
      String clientEmail,
      int unbilledTimeEntryCount,
      BigDecimal unbilledTimeAmount,
      int unbilledExpenseCount,
      BigDecimal unbilledExpenseAmount,
      BigDecimal totalUnbilledAmount,
      boolean hasPrerequisiteIssues,
      String prerequisiteIssueReason) {}

  public record ExpenseResponse(
      UUID id,
      UUID matterId,
      UUID memberId,
      LocalDate date,
      String description,
      BigDecimal amount,
      String currency,
      ExpenseCategory category,
      boolean billable,
      BigDecimal markupPercent,
      BigDecimal billableAmount) {

    public static ExpenseResponse from(Expense e) {
      return new ExpenseResponse(
          e.getId(),
          e.getProjectId(),
          e.getMemberId(),
          e.getDate(),
          e.getDescription(),
          e.getAmount(),
          e.getCurrency(),
          e.getCategory(),
          e.isBillable(),
          e.getMarkupPercent(),
          e.getBillableAmount());
    }
  }

  public record DisbursementResponse(
      UUID id,
      UUID matterId,
      UUID clientId,
      LocalDate incurredDate,
      String description,
      String category,
      BigDecimal amount,
      BigDecimal vatAmount,
      String vatTreatment,
      String supplierName,
      BigDecimal billableAmount) {

    public static DisbursementResponse from(LegalDisbursement d) {
      BigDecimal billable =
          d.getAmount().add(d.getVatAmount() != null ? d.getVatAmount() : BigDecimal.ZERO);
      return new DisbursementResponse(
          d.getId(),
          d.getProjectId(),
          d.getCustomerId(),
          d.getIncurredDate(),
          d.getDescription(),
          d.getCategory(),
          d.getAmount(),
          d.getVatAmount(),
          d.getVatTreatment(),
          d.getSupplierName(),
          billable);
    }
  }

  public record UpdateEntrySelectionsRequest(
      @NotNull(message = "selections is required") List<EntrySelectionDto> selections) {}

  public record EntrySelectionDto(
      @NotNull(message = "entryType is required") EntryType entryType,
      @NotNull(message = "entryId is required") UUID entryId,
      boolean included) {}

  public record BatchOperationResult(
      int successCount, int failureCount, List<BatchFailure> failures) {}

  public record BatchFailure(UUID invoiceId, String reason) {}

  public record BatchSendRequest(LocalDate defaultDueDate, String defaultPaymentTerms) {}
}
