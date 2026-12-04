package io.b2mash.b2b.b2bstrawman.takeon;

import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.infrastructure.jobqueue.JobEnqueuer;
import io.b2mash.b2b.b2bstrawman.integration.storage.StorageService;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.orgrole.CapabilityAuthorizationService;
import io.b2mash.b2b.b2bstrawman.provisioning.OrganizationRepository;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.AccountHeader;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.FirmHeader;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.InvestmentLine;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.OutstandingLine;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.ReconciledPosition;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.SignOffSection;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.SourceFile;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportSnapshot.UnidentifiedLine;
import io.b2mash.b2b.b2bstrawman.takeon.dataset.TrustPositionEquation.TrustPositionSummary;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TrustOpeningPlan;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TrustOpeningSelfCheck;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The take-on report (Phase 93 657C, §17.3.12, ADR-391, FD-15): written once by the trust commit
 * ({@link #snapshot}, inside its transaction, after the self-check, so it describes exactly the
 * position posted), and read as JSON by {@code TakeOnReportController} — never {@code
 * ReportingController}, P-12. Audits {@code takeon.report.generated}.
 *
 * <p>FU-95-7c: every read (and "Try again") needs {@code MANAGE_TRUST} (the controller) and {@code
 * VIEW_TRUST} (here, first): the report prints the full trust and investment account numbers, which
 * only a {@code MANAGE_TRUST} holder may read (XC-2), and the balances, which need {@code
 * VIEW_TRUST}. The stored snapshot and files are never masked.
 *
 * <p>657D (§17.3.12, §17.4.2): the report's PDF and CSV ({@link TakeOnReportRenderer}, rendered by
 * the drain) are downloaded through {@link #download} — streamed from S3, never presigned, each
 * download audited {@code takeon.report.downloaded} in a transaction of its own (FU-12); 202 +
 * {@code Retry-After} while a file is being rendered, 409 {@code REPORT_RENDER_FAILED} once the
 * render gave up; {@link #retryRender} ("Try again") resets the attempts and enqueues the drain.
 * Every report response carries {@code files { pdf, csv }}, each {@code READY | RENDERING |
 * FAILED}.
 */
@Service
public class TakeOnReportService {

  /** One report in a list (the results page, the account's take-on reports). */
  public record TakeOnReportSummaryResponse(
      UUID id,
      UUID batchId,
      UUID trustAccountId,
      LocalDate cutoverDate,
      Instant generatedAt,
      String generatedByName,
      TakeOnReportFiles files) {}

  /** The report as JSON: the stored snapshot ({@link TakeOnReportSnapshot}) and its SHA-256. */
  public record TakeOnReportResponse(
      UUID id,
      UUID batchId,
      UUID trustAccountId,
      LocalDate cutoverDate,
      String snapshotSha256,
      Instant generatedAt,
      Map<String, Object> snapshot,
      TakeOnReportFiles files) {}

  /** 657D: the state of the report's two files. */
  public record TakeOnReportFiles(TakeOnReportFileState pdf, TakeOnReportFileState csv) {}

  /**
   * 657D: one file — {@code READY} (rendered: its SHA-256, size and render time), {@code RENDERING}
   * (not yet; the drain renders it) or {@code FAILED} (the render gave up after five attempts; "Try
   * again" resets it).
   */
  public record TakeOnReportFileState(
      String status, String sha256, Long fileSize, Instant renderedAt) {}

  /** 657D: a downloaded report file. */
  public record TakeOnReportDownload(byte[] bytes, String contentType, String fileName) {}

  public static final String FILE_READY = "READY";
  public static final String FILE_RENDERING = "RENDERING";
  public static final String FILE_FAILED = "FAILED";

  /** FU-95-7c: the balances' capability, beside the controller's {@code MANAGE_TRUST}. */
  static final String VIEW_TRUST = "VIEW_TRUST";

  private static final Logger log = LoggerFactory.getLogger(TakeOnReportService.class);

  private final TakeOnReportRepository reports;
  private final TakeOnSourceRepository sources;
  private final TrustAccountRepository trustAccounts;
  private final TrustMonthlyListService monthlyLists;
  private final OrganizationRepository organizations;
  private final MemberNameResolver memberNames;
  private final TakeOnAudit audit;
  private final TakeOnReportFileRepository reportFiles;
  private final TakeOnReportRenderRepository renders;
  private final StorageService storage;
  private final JobEnqueuer jobEnqueuer;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final CapabilityAuthorizationService capabilities;

  public TakeOnReportService(
      TakeOnReportRepository reports,
      TakeOnSourceRepository sources,
      TrustAccountRepository trustAccounts,
      TrustMonthlyListService monthlyLists,
      OrganizationRepository organizations,
      MemberNameResolver memberNames,
      TakeOnAudit audit,
      TakeOnReportFileRepository reportFiles,
      TakeOnReportRenderRepository renders,
      StorageService storage,
      JobEnqueuer jobEnqueuer,
      PlatformTransactionManager transactionManager,
      Clock clock,
      CapabilityAuthorizationService capabilities) {
    this.reports = reports;
    this.sources = sources;
    this.trustAccounts = trustAccounts;
    this.monthlyLists = monthlyLists;
    this.organizations = organizations;
    this.memberNames = memberNames;
    this.audit = audit;
    this.reportFiles = reportFiles;
    this.renders = renders;
    this.storage = storage;
    this.jobEnqueuer = jobEnqueuer;
    this.tx = new TransactionTemplate(transactionManager);
    this.clock = clock;
    this.capabilities = capabilities;
  }

  // --- reads (MANAGE_TRUST on the controller, VIEW_TRUST here — FU-95-7c) ---

  /** {@code GET /api/take-on/reports?trustAccountId=}: newest cutover first; all when null. */
  @Transactional(readOnly = true)
  public List<TakeOnReportSummaryResponse> list(UUID trustAccountId) {
    capabilities.requireCapability(VIEW_TRUST);
    var found =
        trustAccountId == null
            ? reports.findAllByOrderByGeneratedAtDesc()
            : reports.findByTrustAccountIdOrderByCutoverDateDesc(trustAccountId);
    var names = memberNames.resolveNames(found.stream().map(TakeOnReport::getGeneratedBy).toList());
    var ids = found.stream().map(TakeOnReport::getId).toList();
    var fileStates = files(ids);
    return found.stream()
        .map(
            r ->
                new TakeOnReportSummaryResponse(
                    r.getId(),
                    r.getBatchId(),
                    r.getTrustAccountId(),
                    r.getCutoverDate(),
                    r.getGeneratedAt(),
                    names.get(r.getGeneratedBy()),
                    fileStates.get(r.getId())))
        .toList();
  }

  /** {@code GET /api/take-on/reports/{reportId}}: the snapshot as stored. */
  @Transactional(readOnly = true)
  public TakeOnReportResponse get(UUID reportId) {
    capabilities.requireCapability(VIEW_TRUST);
    return response(load(reportId));
  }

  /**
   * 657D: {@code GET /api/take-on/reports/{reportId}/pdf|csv} — the stored file, streamed from S3
   * (never presigned), then audited {@code takeon.report.downloaded} in a transaction of its own.
   * 404 for an unknown report; 202 + {@code Retry-After} while the file is not rendered; 409 {@code
   * REPORT_RENDER_FAILED} once its render gave up. Not transactional: each read is its own short
   * transaction and the audit row is written after them (FU-12).
   */
  public TakeOnReportDownload download(UUID reportId, TakeOnReportFile.Format format) {
    capabilities.requireCapability(VIEW_TRUST);
    var report = load(reportId);
    var file = reportFiles.findByReportIdAndFormat(reportId, format);
    if (file.isEmpty()) {
      boolean failed = renders.findById(reportId).map(TakeOnReportRender::isFailed).orElse(false);
      throw failed ? TakeOnProblems.reportRenderFailed() : TakeOnProblems.reportRendering();
    }
    byte[] bytes = storage.download(file.get().getS3Key());
    audit.reportDownloaded(report, format);
    return new TakeOnReportDownload(bytes, format.contentType(), fileName(report, format));
  }

  /**
   * 657D (A-14): "Try again" — {@code POST /api/take-on/reports/{reportId}/render}. Resets the
   * render's attempts and {@code failed_at} (its own transaction), then enqueues {@code
   * take_on_drain} in a second one, as {@code TakeOnCommitFacade} does (a failed enqueue is logged:
   * the sweep enqueues it within a minute). A report whose files are both ready is left as it is.
   * Returns the report, its missing files now {@code RENDERING}.
   */
  public TakeOnReportResponse retryRender(UUID reportId) {
    capabilities.requireCapability(VIEW_TRUST);
    Boolean missing =
        tx.execute(
            status -> {
              load(reportId);
              if (reportFiles.findByReportId(reportId).size()
                  == TakeOnReportFile.Format.values().length) {
                return false;
              }
              renders.ensureExists(reportId);
              var render = renders.findById(reportId).orElseThrow();
              render.reset();
              renders.saveAndFlush(render);
              return true;
            });
    if (Boolean.TRUE.equals(missing)) {
      try {
        jobEnqueuer.enqueue(
            TakeOnDrainJobHandler.JOB_TYPE,
            RequestScopes.requireTenantId(),
            RequestScopes.requireOrgId(),
            RequestScopes.getShardIdOrDefault(),
            null);
      } catch (RuntimeException e) {
        log.warn(
            "take_on_drain enqueue failed for report={} — the sweep will enqueue it ({})",
            reportId,
            e.getClass().getSimpleName());
      }
    }
    return tx.execute(status -> response(load(reportId)));
  }

  private TakeOnReport load(UUID reportId) {
    return reports
        .findById(reportId)
        .orElseThrow(() -> new ResourceNotFoundException("Take-on report", reportId));
  }

  private TakeOnReportResponse response(TakeOnReport report) {
    return new TakeOnReportResponse(
        report.getId(),
        report.getBatchId(),
        report.getTrustAccountId(),
        report.getCutoverDate(),
        report.getSnapshotSha256(),
        report.getGeneratedAt(),
        report.getSnapshot(),
        files(List.of(report.getId())).get(report.getId()));
  }

  /** The file states of {@code reportIds} (two batched reads). */
  private Map<UUID, TakeOnReportFiles> files(Collection<UUID> reportIds) {
    if (reportIds.isEmpty()) {
      return Map.of();
    }
    var rendered =
        reportFiles.findByReportIdIn(reportIds).stream()
            .collect(Collectors.groupingBy(TakeOnReportFile::getReportId));
    var failed =
        renders.findByReportIdIn(reportIds).stream()
            .filter(TakeOnReportRender::isFailed)
            .map(TakeOnReportRender::getReportId)
            .collect(Collectors.toSet());
    return reportIds.stream()
        .distinct()
        .collect(
            Collectors.toMap(
                Function.identity(),
                id -> {
                  var byFormat =
                      rendered.getOrDefault(id, List.of()).stream()
                          .collect(
                              Collectors.toMap(TakeOnReportFile::getFormat, Function.identity()));
                  boolean gaveUp = failed.contains(id);
                  return new TakeOnReportFiles(
                      state(byFormat.get(TakeOnReportFile.Format.PDF), gaveUp),
                      state(byFormat.get(TakeOnReportFile.Format.CSV), gaveUp));
                }));
  }

  private static TakeOnReportFileState state(TakeOnReportFile file, boolean gaveUp) {
    if (file != null) {
      return new TakeOnReportFileState(
          FILE_READY, file.getSha256(), file.getFileSize(), file.getRenderedAt());
    }
    return new TakeOnReportFileState(gaveUp ? FILE_FAILED : FILE_RENDERING, null, null, null);
  }

  /** {@code take-on-report-{account}-{cutover}.pdf|csv}, the account name as a safe slug. */
  static String fileName(TakeOnReport report, TakeOnReportFile.Format format) {
    Object account = report.getSnapshot().get("account");
    String name =
        account instanceof Map<?, ?> a && a.get("name") instanceof String n ? n : "trust-account";
    String slug =
        name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
    if (slug.isEmpty()) {
      slug = "trust-account";
    }
    if (slug.length() > 60) {
      slug = slug.substring(0, 60).replaceAll("-+$", "");
    }
    return "take-on-report-" + slug + "-" + report.getCutoverDate() + "." + format.extension();
  }

  // --- the snapshot (the trust commit's transaction) ---

  /**
   * Builds and saves the report of {@code batch}, committed under {@code signOff} as {@code plan},
   * the books having read {@code figures} after posting (R-9). Mandatory: only inside the commit.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public TakeOnReport snapshot(
      TakeOnBatch batch,
      TakeOnSignOff signOff,
      TrustOpeningPlan plan,
      TrustOpeningSelfCheck.Figures figures) {
    LocalDate c = batch.getCutoverDate();
    TrustAccount g = account(plan.bankingAccountId());
    boolean midMonth = batch.isMidMonthAcknowledged() && !TrustMonthlyListService.isMonthEnd(c);

    var previous =
        position(
            batch.getBankBalance(),
            batch.getOutstandingDepositsTotal(),
            batch.getOutstandingPaymentsTotal(),
            batch.getCashbookBalance(),
            batch.getFundLedgerBalance(),
            batch.getInvestedTotal());
    var banking = figures.banking();
    // Kazi holds no bank statement at the cutover date: the bank line is the one entered.
    var kazi =
        position(
            batch.getBankBalance(),
            banking.outstandingDeposits(),
            banking.outstandingPayments(),
            banking.position().cashbook(),
            banking.position().fundLedger(),
            figures.invested());
    var differences =
        position(
            BigDecimal.ZERO,
            minus(banking.outstandingDeposits(), batch.getOutstandingDepositsTotal()),
            minus(banking.outstandingPayments(), batch.getOutstandingPaymentsTotal()),
            minus(banking.position().cashbook(), batch.getCashbookBalance()),
            minus(banking.position().fundLedger(), batch.getFundLedgerBalance()),
            minus(figures.invested(), batch.getInvestedTotal()));

    var summary = TrustPositionSummary.from(batch.getSummary());
    var flags = new ArrayList<String>();
    if (midMonth) {
      flags.add(TakeOnReportSnapshot.MID_MONTH_CUTOVER);
    }
    summary.ifPresent(s -> flags.addAll(s.flags()));

    var snapshot =
        new TakeOnReportSnapshot(
            new FirmHeader(TakeOnBatchViews.firmName(organizations).orElse(null)),
            new AccountHeader(
                g.getId(),
                g.getAccountName(),
                g.getAccountNumber(),
                g.getBankName(),
                g.getAccountType().name(),
                g.getRequireDualApproval()),
            c.toString(),
            midMonth,
            previous,
            kazi,
            differences,
            TakeOnReportSnapshot.section(g.getAccountName(), monthlyLists.liveList(g.getId(), c)),
            plan.investmentAccountIds().stream()
                .map(
                    i ->
                        TakeOnReportSnapshot.section(
                            account(i).getAccountName(), monthlyLists.liveList(i, c)))
                .toList(),
            plan.investments().stream().map(this::investment).toList(),
            plan.unidentifiedItems().stream()
                .map(
                    u ->
                        new UnidentifiedLine(
                            u.receivedDate().toString(),
                            ChronoUnit.DAYS.between(u.receivedDate(), c),
                            TakeOnReportSnapshot.amount(u.amount()),
                            u.bankReference() != null ? u.bankReference() : u.description()))
                .toList(),
            plan.outstandingItems().stream()
                .map(
                    o ->
                        new OutstandingLine(
                            o.kind().name(),
                            o.originalDate().toString(),
                            o.reference(),
                            o.clientId(),
                            o.clientName(),
                            o.matterId(),
                            o.matterName(),
                            TakeOnReportSnapshot.amount(o.amount())))
                .toList(),
            summary.map(TrustPositionSummary::equation).orElse(null),
            List.copyOf(flags),
            signOffSection(batch, signOff, g),
            sources.findByBatchIdOrderBySectionAsc(batch.getId()).stream()
                .map(this::source)
                .toList(),
            batch.getId());

    var report =
        reports.saveAndFlush(
            new TakeOnReport(
                batch.getId(),
                g.getId(),
                c,
                snapshot.toMap(),
                batch.getCommitRequestedBy(),
                clock.instant()));
    audit.reportGenerated(report);
    return report;
  }

  private InvestmentLine investment(TrustOpeningPlan.Investment i) {
    return new InvestmentLine(
        i.basis().name(),
        i.clientId(),
        i.clientName(),
        i.matterId(),
        i.matterName(),
        i.investmentAccountId(),
        account(i.investmentAccountId()).getAccountName(),
        i.institution(),
        i.accountNumber(),
        TakeOnReportSnapshot.amount(i.principal()),
        i.interestRatePercent().stripTrailingZeros().toPlainString(),
        i.depositDate().toString(),
        TakeOnReportSnapshot.amount(i.accruedInterest()),
        TakeOnReportSnapshot.amount(i.fundAmount()),
        TakeOnReportSnapshot.amount(i.balancePerConfirmation()),
        i.instructionReference(),
        i.instructionDate() == null ? null : i.instructionDate().toString(),
        i.endorsementConfirmed());
  }

  /**
   * The sign-off section: the signer, the declaration, the preparer; "Prepared and signed off by
   * the same person" when they are one member (FD-31) and "Authorised by the take-on sign-off" on a
   * dual-approval account (FD-25).
   */
  private SignOffSection signOffSection(TakeOnBatch batch, TakeOnSignOff signOff, TrustAccount g) {
    boolean samePerson = signOff.getMemberId().equals(batch.getCreatedBy());
    var notes = new ArrayList<String>();
    if (samePerson) {
      notes.add(TakeOnReportSnapshot.SAME_PERSON);
    }
    if (g.getRequireDualApproval()) {
      notes.add(TakeOnReportSnapshot.AUTHORISED_BY_SIGN_OFF);
    }
    return new SignOffSection(
        signOff.getMemberName(),
        signOff.getRoleName(),
        signOff.getStatementVersion(),
        signOff.getStatementText(),
        signOff.getSignedAt().toString(),
        memberNames.resolveName(batch.getCreatedBy()),
        samePerson,
        List.copyOf(notes));
  }

  private SourceFile source(TakeOnSource s) {
    return new SourceFile(
        s.getFileName(),
        s.getSection().name(),
        s.getSheetName(),
        s.getFileSha256(),
        s.getRowCount(),
        s.getUploadedBy() == null ? null : memberNames.resolveName(s.getUploadedBy()),
        s.getUploadedAt() == null ? null : s.getUploadedAt().toString());
  }

  private static ReconciledPosition position(
      BigDecimal bank,
      BigDecimal deposits,
      BigDecimal payments,
      BigDecimal cashbook,
      BigDecimal fund,
      BigDecimal invested) {
    BigDecimal adjusted = zero(bank).add(zero(deposits)).subtract(zero(payments));
    return new ReconciledPosition(
        TakeOnReportSnapshot.amount(zero(bank)),
        TakeOnReportSnapshot.amount(zero(deposits)),
        TakeOnReportSnapshot.amount(zero(payments)),
        TakeOnReportSnapshot.amount(adjusted),
        TakeOnReportSnapshot.amount(zero(cashbook)),
        TakeOnReportSnapshot.amount(zero(fund)),
        TakeOnReportSnapshot.amount(zero(invested)));
  }

  private static BigDecimal minus(BigDecimal a, BigDecimal b) {
    return zero(a).subtract(zero(b));
  }

  private static BigDecimal zero(BigDecimal value) {
    return value == null ? BigDecimal.ZERO : value;
  }

  private TrustAccount account(UUID id) {
    return trustAccounts
        .findById(id)
        .orElseThrow(() -> new IllegalStateException("Trust account " + id + " is gone"));
  }
}
