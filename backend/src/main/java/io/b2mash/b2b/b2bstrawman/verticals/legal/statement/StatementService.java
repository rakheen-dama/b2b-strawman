package io.b2mash.b2b.b2bstrawman.verticals.legal.statement;

import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.customerbackend.event.DocumentCreatedEvent;
import io.b2mash.b2b.b2bstrawman.document.Document;
import io.b2mash.b2b.b2bstrawman.document.DocumentRepository;
import io.b2mash.b2b.b2bstrawman.event.DocumentGeneratedEvent;
import io.b2mash.b2b.b2bstrawman.exception.EntityNoun;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.integration.storage.StorageService;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.member.ProjectAccessService;
import io.b2mash.b2b.b2bstrawman.multitenancy.ActorContext;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.s3.S3PresignedUrlService;
import io.b2mash.b2b.b2bstrawman.template.DocumentTemplate;
import io.b2mash.b2b.b2bstrawman.template.DocumentTemplateRepository;
import io.b2mash.b2b.b2bstrawman.template.GeneratedDocument;
import io.b2mash.b2b.b2bstrawman.template.GeneratedDocumentRepository;
import io.b2mash.b2b.b2bstrawman.template.PdfRenderingService;
import io.b2mash.b2b.b2bstrawman.template.TemplateEntityType;
import io.b2mash.b2b.b2bstrawman.template.TiptapRenderer;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.dto.GenerateStatementRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.dto.StatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.dto.StatementSummary;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.event.StatementOfAccountGeneratedEvent;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustDataVisibility;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional orchestrator for Statement of Account generation (Phase 67, Epic 491A, architecture
 * §67.4.3 / ADR-250). Co-gated under the {@code disbursements} module — every public method calls
 * {@link VerticalModuleGuard#requireModule(String)} at the top.
 *
 * <p>Bypasses {@link io.b2mash.b2b.b2bstrawman.template.GeneratedDocumentService#generateDocument}
 * because Statement of Account context is period-bound (start/end dates) and the standard {@code
 * TemplateContextBuilder.buildContext(entityId, memberId)} interface is too narrow. We build the
 * context ourselves via {@link StatementOfAccountContextBuilder}, render via {@link
 * TiptapRenderer}, convert to PDF via {@link PdfRenderingService#htmlToPdf(String)}, upload, and
 * persist a {@link GeneratedDocument}. Audit + domain event publish in the same transaction.
 *
 * <p>Every public method also requires view access to the matter (G89-F54): owner / admin, or a
 * matter member — else 404, as the matter's other tabs.
 */
@Service
public class StatementService {

  private static final Logger log = LoggerFactory.getLogger(StatementService.class);

  static final String MODULE_ID = "disbursements";
  static final String SYSTEM_TEMPLATE_SLUG = "statement-of-account";
  private static final Duration DOWNLOAD_URL_EXPIRY = Duration.ofHours(1);
  private static final DateTimeFormatter FILENAME_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

  /** Snapshot summary key of a several-account statement's all-accounts total (FU-95-11). */
  private static final String SNAPSHOT_TOTAL_HELD_ALL_ACCOUNTS = "trust_total_held_all_accounts";

  private final VerticalModuleGuard moduleGuard;
  private final ProjectRepository projectRepository;
  private final DocumentTemplateRepository documentTemplateRepository;
  private final GeneratedDocumentRepository generatedDocumentRepository;
  private final DocumentRepository documentRepository;
  private final StatementOfAccountContextBuilder contextBuilder;
  private final TiptapRenderer tiptapRenderer;
  private final PdfRenderingService pdfRenderingService;
  private final StorageService storageService;
  private final AuditService auditService;
  private final MemberNameResolver memberNameResolver;
  private final ApplicationEventPublisher eventPublisher;
  private final TrustDataVisibility trustDataVisibility;
  private final ProjectAccessService projectAccessService;

  public StatementService(
      VerticalModuleGuard moduleGuard,
      ProjectRepository projectRepository,
      DocumentTemplateRepository documentTemplateRepository,
      GeneratedDocumentRepository generatedDocumentRepository,
      DocumentRepository documentRepository,
      StatementOfAccountContextBuilder contextBuilder,
      TiptapRenderer tiptapRenderer,
      PdfRenderingService pdfRenderingService,
      StorageService storageService,
      AuditService auditService,
      MemberNameResolver memberNameResolver,
      ApplicationEventPublisher eventPublisher,
      TrustDataVisibility trustDataVisibility,
      ProjectAccessService projectAccessService) {
    this.moduleGuard = moduleGuard;
    this.projectRepository = projectRepository;
    this.documentTemplateRepository = documentTemplateRepository;
    this.generatedDocumentRepository = generatedDocumentRepository;
    this.documentRepository = documentRepository;
    this.contextBuilder = contextBuilder;
    this.tiptapRenderer = tiptapRenderer;
    this.pdfRenderingService = pdfRenderingService;
    this.storageService = storageService;
    this.auditService = auditService;
    this.memberNameResolver = memberNameResolver;
    this.eventPublisher = eventPublisher;
    this.trustDataVisibility = trustDataVisibility;
    this.projectAccessService = projectAccessService;
  }

  @Transactional
  public StatementResponse generate(
      UUID projectId, GenerateStatementRequest request, UUID memberId) {
    moduleGuard.requireModule(MODULE_ID);
    requireMatterAccess(projectId);

    // Phase 88 U13 / ADR-350: explicit client-notification intent (notifyClient implies share).
    boolean notifyClient = request.isNotifyClient();
    boolean shareWithClient = request.isShareWithClient();

    var project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException(EntityNoun.MATTER, projectId));

    var template = resolveTemplate(request.templateId());

    Map<String, Object> context =
        contextBuilder.build(projectId, request.periodStart(), request.periodEnd());

    String html = renderHtml(template, context);
    byte[] pdfBytes = pdfRenderingService.htmlToPdf(html);

    String fileName = buildFileName(template.getSlug(), project, request.periodEnd());
    String tenantId = RequestScopes.requireTenantId();
    String s3Key = S3PresignedUrlService.buildGeneratedKey(tenantId, UUID.randomUUID(), fileName);
    storageService.upload(s3Key, pdfBytes, "application/pdf");

    StatementSummary summary = extractSummary(context);
    // G89-F52 (D18): the stored PDF prints trust money unless it was withheld from this member.
    boolean containsTrustData =
        trustDataVisibility.visibleToCurrentMember() && !summary.trustWithheld();

    var generatedDoc =
        new GeneratedDocument(
            template.getId(),
            TemplateEntityType.PROJECT,
            projectId,
            fileName,
            s3Key,
            pdfBytes.length,
            memberId);
    var snapshot = new HashMap<String, Object>();
    snapshot.put("template_name", template.getName());
    snapshot.put("entity_type", "PROJECT");
    snapshot.put("entity_id", projectId.toString());
    snapshot.put("period_start", request.periodStart().toString());
    snapshot.put("period_end", request.periodEnd().toString());
    // Persist the summary as-of generation time so GET by id returns the same numbers as the saved
    // PDF even if underlying fees/disbursements/trust data changes afterwards.
    snapshot.put("summary", summarySnapshotMap(summary));
    generatedDoc.setContextSnapshot(snapshot);
    generatedDoc.setContainsTrustData(containsTrustData);
    generatedDoc = generatedDocumentRepository.save(generatedDoc);

    // GAP-L-74 part A / GAP-L-74-followup: persist a paired Document row so the SoA appears on
    // the standard documents pipeline that the portal queries (PortalQueryService
    // .listProjectDocuments filters visibility IN (SHARED, PORTAL)). Mirrors
    // GeneratedDocumentService.createLinkedDocument PROJECT branch (the standard generate path),
    // but inlined here because StatementService deliberately bypasses
    // GeneratedDocumentService.generateDocument for the period-bound context (see class Javadoc).
    // Phase 88 U13 / ADR-350 (G-C5): INTERNAL until the firm explicitly shares — PORTAL only when
    // the request carries shareWithClient (or notifyClient, which implies share).
    var pairedDocument =
        new Document(projectId, fileName, "application/pdf", pdfBytes.length, memberId);
    pairedDocument.assignS3Key(s3Key);
    pairedDocument.confirmUpload();
    pairedDocument.setVisibility(
        shareWithClient ? Document.Visibility.PORTAL : Document.Visibility.INTERNAL);
    pairedDocument.setContainsTrustData(containsTrustData);
    var savedDocument = documentRepository.save(pairedDocument);
    generatedDoc.linkToDocument(savedDocument.getId());
    // generatedDoc is managed in this @Transactional — Hibernate flushes the link on commit.

    // GAP-OBS-Day61 / E2.5: SoA bypasses DocumentService.confirmUpload (which is the canonical
    // emitter of DocumentCreatedEvent → portal projection upsert). Without this manual publish,
    // shared SoA documents never appear in `portal.portal_documents` (the projection ignores
    // INTERNAL ones). Mirror DocumentService.java:320-332.
    // Slice 25 (E2.6 refactor) will route SoA through the unified path and delete this inline
    // emission.
    eventPublisher.publishEvent(
        new DocumentCreatedEvent(
            savedDocument.getId(),
            savedDocument.getProjectId(),
            savedDocument.getCustomerId(),
            savedDocument.getFileName(),
            savedDocument.getScope(),
            savedDocument.getVisibility(),
            savedDocument.getS3Key(),
            savedDocument.getSize(),
            savedDocument.getContentType(),
            RequestScopes.requireOrgId(),
            tenantId));

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("statement.generated")
            .entityType("generated_document")
            .entityId(generatedDoc.getId())
            .details(
                Map.of(
                    "project_id", projectId.toString(),
                    "period_start", request.periodStart().toString(),
                    "period_end", request.periodEnd().toString(),
                    "template_id", template.getId().toString(),
                    "file_name", fileName,
                    "shared_with_client", shareWithClient,
                    "notify_client", notifyClient))
            .build());

    eventPublisher.publishEvent(
        StatementOfAccountGeneratedEvent.of(
            projectId, generatedDoc.getId(), request.periodStart(), request.periodEnd(), memberId));

    // GAP-OBS-Day61 / E2.5: also publish DocumentGeneratedEvent so notification + activity-feed
    // listeners (NotificationEventHandler.onDocumentGenerated et al.) wake up the same way they do
    // for the canonical GeneratedDocumentService.generateDocument path. SoA bypasses
    // GeneratedDocumentService.createLinkedDocument (see class Javadoc), so without this publish
    // SoA generation is silent on the activity feed. Mirrors the emission shape at
    // GeneratedDocumentService.java:209-225. Slice 25 (E2.6 refactor) may delete this inline
    // publish once SoA routes through the unified GeneratedDocumentService path.
    String orgId = RequestScopes.requireOrgId();
    String actorName = memberNameResolver.resolveName(memberId);
    eventPublisher.publishEvent(
        new DocumentGeneratedEvent(
            "document.generated",
            "generated_document",
            generatedDoc.getId(),
            projectId,
            memberId,
            actorName,
            tenantId,
            orgId,
            Instant.now(),
            Map.of(
                "file_name",
                fileName,
                "template_name",
                template.getName(),
                "scope",
                "PROJECT",
                "visibility",
                savedDocument.getVisibility(),
                // ADR-350: PortalDocumentNotificationHandler emails the client only when true.
                "notify_client",
                notifyClient),
            // GAP-L-97: PortalDocumentNotificationHandler keys the email headline + dedup off the
            // template SLUG; the display name stays in details.template_name for activity-feed UX.
            template.getSlug(),
            TemplateEntityType.PROJECT,
            projectId,
            fileName,
            generatedDoc.getId()));

    log.info(
        "Generated Statement of Account: project={}, period={}..{}, generatedDoc={}",
        projectId,
        request.periodStart(),
        request.periodEnd(),
        generatedDoc.getId());

    String pdfUrl = pdfUrl(generatedDoc.getId());
    return new StatementResponse(
        generatedDoc.getId(),
        template.getId(),
        generatedDoc.getGeneratedAt(),
        html,
        pdfUrl,
        new StatementResponse.MatterRef(projectId, project.getName()),
        summary,
        request.periodStart(),
        request.periodEnd(),
        generatedDoc.isContainsTrustData());
  }

  @Transactional(readOnly = true)
  public Page<StatementResponse> list(UUID projectId, Pageable pageable) {
    moduleGuard.requireModule(MODULE_ID);
    requireMatterAccess(projectId);

    var project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException(EntityNoun.MATTER, projectId));

    // 634B: a statement row is a document generate() produced — its snapshot carries the
    // `summary` block — from the base statement-of-account template or one of its
    // statement-of-account-* clones (the same slugs resolveTemplate accepts). A SoA generated from
    // the generic document menu has no summary (the tab printed R 0,00 for it), and filtering on
    // the base template id alone dropped every statement generated from a clone.
    List<GeneratedDocument> withSummary =
        generatedDocumentRepository
            .findByPrimaryEntityTypeAndPrimaryEntityIdOrderByGeneratedAtDesc(
                TemplateEntityType.PROJECT, projectId)
            .stream()
            .filter(gd -> gd.getContextSnapshot() != null)
            .filter(gd -> gd.getContextSnapshot().get("summary") instanceof Map<?, ?>)
            .toList();
    Set<UUID> statementTemplateIds =
        documentTemplateRepository
            .findAllById(
                withSummary.stream()
                    .map(GeneratedDocument::getTemplateId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet()))
            .stream()
            .filter(t -> isStatementTemplateSlug(t.getSlug()))
            .map(DocumentTemplate::getId)
            .collect(Collectors.toSet());
    List<GeneratedDocument> all =
        withSummary.stream()
            .filter(gd -> statementTemplateIds.contains(gd.getTemplateId()))
            .toList();

    int from = (int) Math.min(pageable.getOffset(), all.size());
    int to = (int) Math.min(from + pageable.getPageSize(), all.size());
    List<StatementResponse> page =
        all.subList(from, to).stream().map(gd -> toResponseSummary(gd, project)).toList();
    return new org.springframework.data.domain.PageImpl<>(page, pageable, all.size());
  }

  @Transactional(readOnly = true)
  public StatementResponse getById(UUID projectId, UUID id) {
    moduleGuard.requireModule(MODULE_ID);
    requireMatterAccess(projectId);

    var project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException(EntityNoun.MATTER, projectId));

    var generatedDoc =
        generatedDocumentRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("GeneratedDocument", id));

    if (!projectId.equals(generatedDoc.getPrimaryEntityId())) {
      throw new ResourceNotFoundException("GeneratedDocument", id);
    }

    // Return snapshot-backed summary only. We deliberately do NOT re-render htmlPreview from
    // current DB state: doing so would diverge from the saved PDF if fees/disbursements/trust data
    // changed after generation. The client fetches the PDF via pdfUrl for the authoritative view.
    StatementSummary summary = forReader(extractSnapshotSummary(generatedDoc.getContextSnapshot()));

    String pdfUrl = pdfUrl(generatedDoc.getId());
    return new StatementResponse(
        generatedDoc.getId(),
        generatedDoc.getTemplateId(),
        generatedDoc.getGeneratedAt(),
        null,
        pdfUrl,
        new StatementResponse.MatterRef(projectId, project.getName()),
        summary,
        snapshotDate(generatedDoc.getContextSnapshot(), "period_start"),
        snapshotDate(generatedDoc.getContextSnapshot(), "period_end"),
        generatedDoc.isContainsTrustData());
  }

  // ---------- helpers ----------

  /** G89-F54: the statements of a matter are visible only to whoever may view the matter (404). */
  private void requireMatterAccess(UUID projectId) {
    projectAccessService.requireViewAccess(projectId, ActorContext.fromRequestScopes());
  }

  /**
   * G89-F55: the statement PDF's download route — the generated-document download (302 to a
   * presigned URL, with its matter and trust checks); {@code /api/documents/{id}/pdf} never
   * existed.
   */
  static String pdfUrl(UUID generatedDocumentId) {
    return "/api/generated-documents/" + generatedDocumentId + "/download";
  }

  /**
   * A yyyy-MM-dd value from the generation snapshot (written by {@link #generate} as top-level
   * {@code period_start} / {@code period_end}); null when the snapshot or key is absent or the
   * value is unparseable.
   */
  private static LocalDate snapshotDate(Map<String, Object> snapshot, String key) {
    if (snapshot == null || !(snapshot.get(key) instanceof String value) || value.isBlank()) {
      return null;
    }
    try {
      return LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /** The base statement-of-account slug or one of its clones ({@code statement-of-account-*}). */
  private static boolean isStatementTemplateSlug(String slug) {
    return slug != null
        && (slug.equals(SYSTEM_TEMPLATE_SLUG) || slug.startsWith(SYSTEM_TEMPLATE_SLUG + "-"));
  }

  private DocumentTemplate resolveTemplate(UUID templateId) {
    if (templateId != null) {
      var tpl =
          documentTemplateRepository
              .findById(templateId)
              .orElseThrow(() -> new ResourceNotFoundException("DocumentTemplate", templateId));
      // Guard against callers passing the id of an unrelated template (e.g. engagement-letter).
      // Both base templates (slug = SYSTEM_TEMPLATE_SLUG) and any clones (slug starts with the
      // system slug + "-") are accepted.
      String slug = tpl.getSlug();
      if (!isStatementTemplateSlug(slug)) {
        throw new InvalidStateException(
            "Template is not a statement-of-account template",
            "templateId " + templateId + " resolves to a template with slug '" + slug + "'.");
      }
      return tpl;
    }
    return documentTemplateRepository
        .findBySlug(SYSTEM_TEMPLATE_SLUG)
        .orElseThrow(
            () ->
                ResourceNotFoundException.withDetail(
                    "Statement template missing",
                    "Default Statement of Account template (slug='"
                        + SYSTEM_TEMPLATE_SLUG
                        + "') is not installed for this tenant."));
  }

  private String renderHtml(DocumentTemplate template, Map<String, Object> context) {
    Map<String, Object> content =
        template.getContent() != null ? template.getContent() : Map.of("type", "doc");
    // LZKC-017: pass the SoA-specific format hints so standalone amounts/dates render with the
    // same locale treatment as loop-table columns (this path bypasses
    // PdfRenderingService.buildFormatHints — see StatementOfAccountContextBuilder.formatHints()).
    return tiptapRenderer.render(
        content,
        context,
        Map.of(),
        template.getCss(),
        StatementOfAccountContextBuilder.formatHints());
  }

  private String buildFileName(String templateSlug, Project project, LocalDate periodEnd) {
    String base = slugify(project.getName());
    String date = periodEnd.format(FILENAME_DATE);
    return templateSlug + "-" + base + "-" + date + ".pdf";
  }

  private String slugify(String raw) {
    if (raw == null || raw.isBlank()) return "matter";
    String s = raw.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    if (s.isEmpty()) return "matter";
    return s.length() > 50 ? s.substring(0, 50) : s;
  }

  @SuppressWarnings("unchecked")
  private StatementSummary extractSummary(Map<String, Object> context) {
    Object raw = context.get("summary");
    if (!(raw instanceof Map<?, ?> map)) {
      return zeroSummary();
    }
    Map<String, Object> summary = (Map<String, Object>) map;
    StatementSummary result = toStatementSummary(summary);
    // FU-95-11: a statement printing several trust accounts also records their total (the
    // document's "Total held in trust, all accounts"); the builder sets trust.multi_account only
    // then, and never for a withheld block.
    if (context.get("trust") instanceof Map<?, ?> trust
        && "yes".equals(trust.get("multi_account"))
        && trust.get("total_held") != null) {
      result = result.withTrustTotalHeldAllAccounts(toBigDecimal(trust.get("total_held")));
    }
    return result;
  }

  /**
   * A summary map (the builder's context block or a stored snapshot) as a {@link StatementSummary}.
   * A {@code trust_withheld} marker (CodeRabbit #5) yields the withheld state — no trust figure; a
   * map without it (every snapshot saved before the marker) keeps its stored {@code
   * trust_balance_held} as today. A stored {@code trust_total_held_all_accounts} (FU-95-11, several
   * accounts) is read back; without it (one account, or saved before it) the total is null.
   */
  private static StatementSummary toStatementSummary(Map<String, Object> summary) {
    var result =
        new StatementSummary(
            toBigDecimal(summary.get("total_fees")),
            toBigDecimal(summary.get("total_disbursements")),
            toBigDecimal(summary.get("previous_balance_owing")),
            toBigDecimal(summary.get("payments_received")),
            toBigDecimal(summary.get("closing_balance_owing")),
            toBigDecimal(summary.get("trust_balance_held")));
    Object withheld = summary.get("trust_withheld");
    boolean isWithheld =
        Boolean.TRUE.equals(withheld) || (withheld instanceof String s && Boolean.parseBoolean(s));
    if (isWithheld) {
      return result.withTrustWithheld();
    }
    Object total = summary.get(SNAPSHOT_TOTAL_HELD_ALL_ACCOUNTS);
    return total != null ? result.withTrustTotalHeldAllAccounts(toBigDecimal(total)) : result;
  }

  /**
   * G89-F51 (CodeRabbit #4): the summary as THIS caller may see it — with trust accounting on, a
   * reader without VIEW_TRUST gets the trust figure withheld, whatever was saved; the stored
   * snapshot is never changed. Same rule as the document builders ({@link TrustDataVisibility}).
   */
  private StatementSummary forReader(StatementSummary summary) {
    return trustDataVisibility.withheldFromCurrentMember() ? summary.withTrustWithheld() : summary;
  }

  private static java.math.BigDecimal toBigDecimal(Object o) {
    if (o instanceof java.math.BigDecimal bd) return bd;
    if (o instanceof Number n) return new java.math.BigDecimal(n.toString());
    if (o instanceof String s && !s.isBlank()) {
      try {
        return new java.math.BigDecimal(s);
      } catch (NumberFormatException e) {
        return java.math.BigDecimal.ZERO;
      }
    }
    return java.math.BigDecimal.ZERO;
  }

  private StatementSummary zeroSummary() {
    var z = java.math.BigDecimal.ZERO;
    return new StatementSummary(z, z, z, z, z, z);
  }

  private StatementResponse toResponseSummary(GeneratedDocument gd, Project project) {
    // Snapshot-backed: list + getById must surface the at-generation-time numbers, not live DB
    // state.
    StatementSummary summary = forReader(extractSnapshotSummary(gd.getContextSnapshot()));
    String pdfUrl = pdfUrl(gd.getId());
    return new StatementResponse(
        gd.getId(),
        gd.getTemplateId(),
        gd.getGeneratedAt(),
        null,
        pdfUrl,
        new StatementResponse.MatterRef(project.getId(), project.getName()),
        summary,
        snapshotDate(gd.getContextSnapshot(), "period_start"),
        snapshotDate(gd.getContextSnapshot(), "period_end"),
        gd.isContainsTrustData());
  }

  private Map<String, Object> summarySnapshotMap(StatementSummary s) {
    var m = new LinkedHashMap<String, Object>();
    m.put("total_fees", s.totalFees() != null ? s.totalFees().toPlainString() : "0");
    m.put(
        "total_disbursements",
        s.totalDisbursements() != null ? s.totalDisbursements().toPlainString() : "0");
    m.put(
        "previous_balance_owing",
        s.previousBalanceOwing() != null ? s.previousBalanceOwing().toPlainString() : "0");
    m.put(
        "payments_received",
        s.paymentsReceived() != null ? s.paymentsReceived().toPlainString() : "0");
    m.put(
        "closing_balance_owing",
        s.closingBalanceOwing() != null ? s.closingBalanceOwing().toPlainString() : "0");
    if (s.trustWithheld()) {
      // CodeRabbit #5: no trust figure was read — record the withheld state, never a zero.
      m.put("trust_withheld", true);
    } else {
      m.put(
          "trust_balance_held",
          s.trustBalanceHeld() != null ? s.trustBalanceHeld().toPlainString() : "0");
      if (s.trustTotalHeldAllAccounts() != null) {
        // FU-95-11: several accounts only — one-account snapshots stay exactly as before
        m.put(SNAPSHOT_TOTAL_HELD_ALL_ACCOUNTS, s.trustTotalHeldAllAccounts().toPlainString());
      }
    }
    return m;
  }

  @SuppressWarnings("unchecked")
  private StatementSummary extractSnapshotSummary(Map<String, Object> snapshot) {
    if (snapshot == null) {
      return zeroSummary();
    }
    Object raw = snapshot.get("summary");
    if (!(raw instanceof Map<?, ?> map)) {
      return zeroSummary();
    }
    Map<String, Object> summary = (Map<String, Object>) map;
    return toStatementSummary(summary);
  }
}
