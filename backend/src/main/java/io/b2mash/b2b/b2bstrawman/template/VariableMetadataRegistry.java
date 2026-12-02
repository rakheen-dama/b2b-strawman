package io.b2mash.b2b.b2bstrawman.template;

import io.b2mash.b2b.b2bstrawman.fielddefinition.EntityType;
import io.b2mash.b2b.b2bstrawman.fielddefinition.FieldDefinition;
import io.b2mash.b2b.b2bstrawman.fielddefinition.FieldDefinitionRepository;
import io.b2mash.b2b.b2bstrawman.fielddefinition.FieldType;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Registry of available template variables per entity type. Powers the variable metadata endpoint
 * and the frontend variable picker. Static groups are manually curated; custom field groups are
 * dynamically loaded from the tenant's FieldDefinition records.
 */
@Component
public class VariableMetadataRegistry {

  static final Map<FieldType, String> FIELD_TYPE_TO_VARIABLE_TYPE =
      Map.of(
          FieldType.TEXT, "string",
          FieldType.NUMBER, "number",
          FieldType.DATE, "date",
          FieldType.CURRENCY, "currency",
          FieldType.BOOLEAN, "boolean",
          FieldType.DROPDOWN, "string",
          FieldType.URL, "string",
          FieldType.EMAIL, "string",
          FieldType.PHONE, "string");

  private final Map<TemplateEntityType, List<VariableGroup>> staticGroupsByType;
  private final Map<TemplateEntityType, List<LoopSource>> loopSourcesByType;
  private final FieldDefinitionRepository fieldDefinitionRepository;

  public VariableMetadataRegistry(FieldDefinitionRepository fieldDefinitionRepository) {
    this.fieldDefinitionRepository = fieldDefinitionRepository;
    staticGroupsByType = new EnumMap<>(TemplateEntityType.class);
    loopSourcesByType = new EnumMap<>(TemplateEntityType.class);

    registerProjectVariables();
    registerCustomerVariables();
    registerInvoiceVariables();
  }

  public VariableMetadataResponse getVariables(TemplateEntityType entityType) {
    var groups = new ArrayList<>(staticGroupsByType.getOrDefault(entityType, List.of()));
    appendCustomFieldGroups(groups, entityType);
    return new VariableMetadataResponse(
        List.copyOf(groups), loopSourcesByType.getOrDefault(entityType, List.of()));
  }

  /**
   * Variable key → display name for {@code entityType} (static groups and the tenant's custom field
   * definitions) — the readable names required-field warnings print (G89 632A(b)).
   */
  public Map<String, String> labelsFor(TemplateEntityType entityType) {
    var labels = new HashMap<String, String>();
    for (var group : getVariables(entityType).groups()) {
      for (var variable : group.variables()) {
        labels.putIfAbsent(variable.key(), variable.label());
      }
    }
    return labels;
  }

  // TODO: Batch DB queries — replace per-EntityType findByEntityTypeAndActiveTrueOrderBySortOrder()
  // calls with a single findByEntityTypeInAndActiveTrueOrderBySortOrder(List<EntityType>) for
  // performance (currently up to 3 separate queries for INVOICE templates).
  private void appendCustomFieldGroups(
      List<VariableGroup> groups, TemplateEntityType templateEntityType) {
    switch (templateEntityType) {
      case PROJECT -> {
        addCustomFieldGroup(groups, EntityType.PROJECT, "project", "Custom Fields");
        addCustomFieldGroup(groups, EntityType.CUSTOMER, "customer", "Client Custom Fields");
      }
      case CUSTOMER -> {
        addCustomFieldGroup(groups, EntityType.CUSTOMER, "customer", "Custom Fields");
      }
      case INVOICE -> {
        addCustomFieldGroup(groups, EntityType.INVOICE, "invoice", "Custom Fields");
        addCustomFieldGroup(groups, EntityType.CUSTOMER, "customer", "Client Custom Fields");
        addCustomFieldGroup(groups, EntityType.PROJECT, "project", "Matter Custom Fields");
      }
      case ORGANIZATION -> {
        // No custom fields for organization-level templates
      }
    }
  }

  private void addCustomFieldGroup(
      List<VariableGroup> groups, EntityType entityType, String prefix, String label) {
    List<FieldDefinition> fields =
        fieldDefinitionRepository.findByEntityTypeAndActiveTrueOrderBySortOrder(entityType);
    if (fields.isEmpty()) {
      return;
    }
    var promotedSlugs = promotedSlugsFor(entityType);
    var variables =
        fields.stream()
            .filter(fd -> !promotedSlugs.contains(fd.getSlug()))
            .map(
                fd ->
                    new VariableInfo(
                        prefix + ".customFields." + fd.getSlug(),
                        fd.getName(),
                        FIELD_TYPE_TO_VARIABLE_TYPE.getOrDefault(fd.getFieldType(), "string")))
            .toList();
    if (variables.isEmpty()) {
      return;
    }
    groups.add(new VariableGroup(label, prefix + ".customFields", variables));
  }

  private static Set<String> promotedSlugsFor(EntityType entityType) {
    return switch (entityType) {
      case CUSTOMER -> PromotedFieldSlugs.CUSTOMER;
      case PROJECT -> PromotedFieldSlugs.PROJECT;
      case INVOICE -> PromotedFieldSlugs.INVOICE;
      case TASK -> PromotedFieldSlugs.TASK;
    };
  }

  private void registerProjectVariables() {
    var groups = new ArrayList<VariableGroup>();

    groups.add(
        new VariableGroup(
            "Matter",
            "project",
            List.of(
                new VariableInfo("project.id", "Matter ID", "string"),
                new VariableInfo("project.name", "Matter Name", "string"),
                new VariableInfo("project.description", "Description", "string"),
                new VariableInfo("project.createdAt", "Created At", "date"),
                // Promoted structural project fields (Epic 460)
                new VariableInfo("project.referenceNumber", "Reference Number", "string"),
                new VariableInfo("project.priority", "Priority", "string"),
                new VariableInfo("project.workType", "Work Type", "string"))));

    groups.add(
        new VariableGroup(
            "Client",
            "customer",
            List.of(
                new VariableInfo("customer.id", "Client ID", "string"),
                new VariableInfo("customer.name", "Client Name", "string"),
                new VariableInfo("customer.email", "Client Email", "string"),
                // Promoted structural customer fields (Epic 459)
                new VariableInfo("customer.taxNumber", "Tax Number", "string"),
                new VariableInfo("customer.registrationNumber", "Registration Number", "string"),
                new VariableInfo("customer.entityType", "Entity Type", "string"),
                new VariableInfo("customer.contactName", "Primary Contact Name", "string"),
                new VariableInfo("customer.contactEmail", "Primary Contact Email", "string"),
                new VariableInfo("customer.contactPhone", "Primary Contact Phone", "string"),
                new VariableInfo("customer.addressLine1", "Address Line 1", "string"),
                new VariableInfo("customer.addressLine2", "Address Line 2", "string"),
                new VariableInfo("customer.city", "City", "string"),
                new VariableInfo("customer.stateProvince", "State / Province", "string"),
                new VariableInfo("customer.postalCode", "Postal Code", "string"),
                new VariableInfo("customer.country", "Country", "string"),
                new VariableInfo("customer.financialYearEnd", "Financial Year End", "date"))));

    groups.add(
        new VariableGroup(
            "Lead",
            "lead",
            List.of(
                new VariableInfo("lead.id", "Lead ID", "string"),
                new VariableInfo("lead.name", "Lead Name", "string"),
                new VariableInfo("lead.email", "Lead Email", "string"))));

    groups.add(
        new VariableGroup(
            "Budget",
            "budget",
            List.of(
                new VariableInfo("budget.hours", "Budget Hours", "number"),
                new VariableInfo("budget.amount", "Budget Amount", "currency"),
                new VariableInfo("budget.currency", "Budget Currency", "string"))));

    groups.add(buildOrgGroup());
    groups.add(buildGeneratedGroup());

    staticGroupsByType.put(TemplateEntityType.PROJECT, List.copyOf(groups));

    loopSourcesByType.put(
        TemplateEntityType.PROJECT,
        List.of(
            new LoopSource(
                "members",
                "Matter Members",
                List.of("PROJECT"),
                List.of("id", "name", "email", "role")),
            new LoopSource(
                "tags", "Tags", List.of("PROJECT", "CUSTOMER"), List.of("name", "color"))));
  }

  private void registerCustomerVariables() {
    var groups = new ArrayList<VariableGroup>();

    groups.add(
        new VariableGroup(
            "Client",
            "customer",
            List.of(
                new VariableInfo("customer.id", "Client ID", "string"),
                new VariableInfo("customer.name", "Client Name", "string"),
                new VariableInfo("customer.email", "Client Email", "string"),
                new VariableInfo("customer.phone", "Client Phone", "string"),
                new VariableInfo("customer.status", "Client Status", "string"),
                // Promoted structural customer fields (Epic 459)
                new VariableInfo("customer.taxNumber", "Tax Number", "string"),
                new VariableInfo("customer.registrationNumber", "Registration Number", "string"),
                new VariableInfo("customer.entityType", "Entity Type", "string"),
                new VariableInfo("customer.contactName", "Primary Contact Name", "string"),
                new VariableInfo("customer.contactEmail", "Primary Contact Email", "string"),
                new VariableInfo("customer.contactPhone", "Primary Contact Phone", "string"),
                new VariableInfo("customer.addressLine1", "Address Line 1", "string"),
                new VariableInfo("customer.addressLine2", "Address Line 2", "string"),
                new VariableInfo("customer.city", "City", "string"),
                new VariableInfo("customer.stateProvince", "State / Province", "string"),
                new VariableInfo("customer.postalCode", "Postal Code", "string"),
                new VariableInfo("customer.country", "Country", "string"),
                new VariableInfo("customer.financialYearEnd", "Financial Year End", "date"))));

    groups.add(
        new VariableGroup(
            "Fee note summary",
            "invoiceSummary",
            List.of(new VariableInfo("totalOutstanding", "Total Outstanding", "currency"))));

    groups.add(buildOrgGroup());
    groups.add(buildGeneratedGroup());

    // G89 D11: the client's trust ledger (ClientTrustStatementContext; absent without trust
    // accounting or trust activity). Appended last so the existing group order is unchanged.
    groups.add(
        new VariableGroup(
            "Trust account",
            "trust",
            List.of(
                new VariableInfo("trust.account_name", "Trust Account Name", "string"),
                new VariableInfo("trust.statement_date", "Trust Statement Date", "date"),
                new VariableInfo("trust.opening_balance", "Trust Opening Balance", "currency"),
                new VariableInfo("trust.closing_balance", "Trust Balance Held", "currency"),
                // 648F: the section 86(4) investment block (ClientTrustStatementContext
                // .investedBlock); currency hints so the client trust statement prints ZA amounts
                new VariableInfo(
                    "trust.invested.capital_placed",
                    "Placed in section 86(4) investment",
                    "currency"),
                new VariableInfo(
                    "trust.invested.interest_gross", "Section 86(4) interest — gross", "currency"),
                new VariableInfo(
                    "trust.invested.interest_fund_share",
                    "Fund share of section 86(4) interest (5%)",
                    "currency"),
                new VariableInfo(
                    "trust.invested.interest_net", "Section 86(4) investment interest", "currency"),
                new VariableInfo(
                    "trust.invested.returned_to_trust", "Investment returned to trust", "currency"),
                new VariableInfo(
                    "trust.invested.closing_balance",
                    "Invested on your instruction (section 86(4))",
                    "currency"),
                new VariableInfo("trust.invested.total_held", "Held in trust", "currency"),
                // 681B (ADR-407): present only for a client with several accounts to print
                new VariableInfo("trust.account_count", "Number of trust accounts", "number"),
                new VariableInfo(
                    "trust.total_held", "Total held in trust, all accounts", "currency"))));

    staticGroupsByType.put(TemplateEntityType.CUSTOMER, List.copyOf(groups));

    loopSourcesByType.put(
        TemplateEntityType.CUSTOMER,
        List.of(
            new LoopSource("projects", "Matters", List.of("CUSTOMER"), List.of("id", "name")),
            new LoopSource(
                "invoices",
                "Fee notes",
                List.of("CUSTOMER"),
                List.of(
                    "invoiceNumber",
                    "issueDate",
                    "dueDate",
                    "total",
                    "currency",
                    "status",
                    "runningBalance")),
            new LoopSource(
                "trust.lines",
                "Trust ledger lines",
                List.of("CUSTOMER"),
                List.of(
                    "transactionDate",
                    "type",
                    "reference",
                    "description",
                    "amount",
                    "runningBalance",
                    "accountLabel")),
            new LoopSource(
                "tags", "Tags", List.of("PROJECT", "CUSTOMER"), List.of("name", "color")),
            // 648F (R-F): the client trust statement's section 86(4) interest table — appended
            // last so the existing loop-source order is unchanged
            new LoopSource(
                "trust.invested.interest_entries",
                "Section 86(4) interest entries",
                List.of("CUSTOMER"),
                List.of(
                    "entryDate", "grossAmount", "fundShareAmount", "netAmount", "accountLabel")),
            // 681B: one row per account, with several accounts to print — appended last too
            new LoopSource(
                "trust.accounts",
                "Trust accounts",
                List.of("CUSTOMER"),
                List.of(
                    "account_label",
                    "opening_balance",
                    "closing_balance",
                    "invested_balance",
                    "total_held"))));
  }

  private void registerInvoiceVariables() {
    var groups = new ArrayList<VariableGroup>();

    groups.add(
        new VariableGroup(
            "Fee note",
            "invoice",
            List.of(
                new VariableInfo("invoice.id", "Fee note ID", "string"),
                new VariableInfo("invoice.invoiceNumber", "Fee note number", "string"),
                new VariableInfo("invoice.status", "Fee note status", "string"),
                new VariableInfo("invoice.issueDate", "Issue Date", "date"),
                new VariableInfo("invoice.dueDate", "Due Date", "date"),
                new VariableInfo("invoice.subtotal", "Subtotal", "currency"),
                new VariableInfo("invoice.taxAmount", "Tax Amount", "currency"),
                new VariableInfo("invoice.total", "Total", "currency"),
                new VariableInfo("invoice.currency", "Currency", "string"),
                new VariableInfo("invoice.notes", "Notes", "string"),
                // Promoted structural invoice fields (Epic 460)
                new VariableInfo("invoice.poNumber", "PO Number", "string"),
                new VariableInfo("invoice.taxType", "Tax Type", "string"),
                new VariableInfo("invoice.billingPeriodStart", "Billing Period Start", "date"),
                new VariableInfo("invoice.billingPeriodEnd", "Billing Period End", "date"))));

    groups.add(
        new VariableGroup(
            "Client",
            "customer",
            List.of(
                new VariableInfo("customer.id", "Client ID", "string"),
                new VariableInfo("customer.name", "Client Name", "string"),
                new VariableInfo("customer.email", "Client Email", "string"),
                // Promoted structural customer fields (Epic 459)
                new VariableInfo("customer.taxNumber", "Tax Number", "string"),
                new VariableInfo("customer.registrationNumber", "Registration Number", "string"),
                new VariableInfo("customer.entityType", "Entity Type", "string"),
                new VariableInfo("customer.contactName", "Primary Contact Name", "string"),
                new VariableInfo("customer.contactEmail", "Primary Contact Email", "string"),
                new VariableInfo("customer.contactPhone", "Primary Contact Phone", "string"),
                new VariableInfo("customer.addressLine1", "Address Line 1", "string"),
                new VariableInfo("customer.addressLine2", "Address Line 2", "string"),
                new VariableInfo("customer.city", "City", "string"),
                new VariableInfo("customer.stateProvince", "State / Province", "string"),
                new VariableInfo("customer.postalCode", "Postal Code", "string"),
                new VariableInfo("customer.country", "Country", "string"),
                new VariableInfo("customer.financialYearEnd", "Financial Year End", "date"))));

    groups.add(
        new VariableGroup(
            "Matter",
            "project",
            List.of(
                new VariableInfo("project.id", "Matter ID", "string"),
                new VariableInfo("project.name", "Matter Name", "string"),
                // Promoted structural project fields (Epic 460)
                new VariableInfo("project.referenceNumber", "Reference Number", "string"),
                new VariableInfo("project.priority", "Priority", "string"),
                new VariableInfo("project.workType", "Work Type", "string"))));

    groups.add(buildOrgGroup());
    groups.add(buildGeneratedGroup());

    staticGroupsByType.put(TemplateEntityType.INVOICE, List.copyOf(groups));

    loopSourcesByType.put(
        TemplateEntityType.INVOICE,
        List.of(
            new LoopSource(
                "lines",
                "Fee note lines",
                List.of("INVOICE"),
                List.of("description", "quantity", "unitPrice", "amount"))));
  }

  private VariableGroup buildOrgGroup() {
    return new VariableGroup(
        "Organization",
        "org",
        List.of(
            new VariableInfo("org.name", "Organization Name", "string"),
            new VariableInfo("org.defaultCurrency", "Default Currency", "string"),
            new VariableInfo("org.brandColor", "Brand Color", "string"),
            new VariableInfo("org.documentFooterText", "Document Footer", "string"),
            // Type "image": rendered as an <img> letterhead element by VariableFormatter
            // (LZKC-007). The non-"string" type also routes it into
            // PdfRenderingService.buildFormatHints for every entity type.
            new VariableInfo("org.logoUrl", "Logo", "image"),
            // Firm letterhead (Phase 88 U8, ADR-353) — leaf keys only: org.addressLines (list) and
            // the org.bankingDetails / org.signatory groups (maps) are not bindable as variables;
            // org.principal_attorney is a deprecated context-only alias and deliberately not
            // offered. Type "string" → no format hint (buildFormatHints unchanged).
            new VariableInfo("org.taxRegistrationNumber", "Tax Registration Number", "string"),
            new VariableInfo("org.address", "Firm Address", "string"),
            new VariableInfo("org.phone", "Firm Phone", "string"),
            new VariableInfo("org.email", "Firm Email", "string"),
            new VariableInfo("org.website", "Firm Website", "string"),
            new VariableInfo("org.bankingDetails.bankName", "Bank Name", "string"),
            new VariableInfo("org.bankingDetails.branchCode", "Branch Code", "string"),
            new VariableInfo("org.bankingDetails.accountNumber", "Bank Account Number", "string"),
            new VariableInfo("org.bankingDetails.accountType", "Bank Account Type", "string"),
            new VariableInfo(
                "org.bankingDetails.referenceNote", "Payment Reference Note", "string"),
            new VariableInfo("org.signatory.name", "Signatory Name", "string"),
            new VariableInfo("org.signatory.designation", "Signatory Designation", "string")));
  }

  private VariableGroup buildGeneratedGroup() {
    return new VariableGroup(
        "Generated",
        "generated",
        List.of(
            new VariableInfo("generatedAt", "Generated At", "date"),
            new VariableInfo("generatedBy.name", "Generated By Name", "string"),
            new VariableInfo("generatedBy.email", "Generated By Email", "string")));
  }

  // --- DTOs ---

  public record VariableMetadataResponse(
      List<VariableGroup> groups, List<LoopSource> loopSources) {}

  public record VariableGroup(String label, String prefix, List<VariableInfo> variables) {}

  public record VariableInfo(String key, String label, String type) {}

  public record LoopSource(
      String key, String label, List<String> entityTypes, List<String> fields) {}
}
