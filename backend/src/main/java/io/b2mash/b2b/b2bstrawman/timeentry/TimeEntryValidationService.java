package io.b2mash.b2b.b2bstrawman.timeentry;

import io.b2mash.b2b.b2bstrawman.compliance.CustomerLifecycleGuard;
import io.b2mash.b2b.b2bstrawman.compliance.LifecycleAction;
import io.b2mash.b2b.b2bstrawman.customer.CustomerProjectRepository;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.project.ProjectLifecycleGuard;
import java.util.Collection;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Validates project lifecycle and customer lifecycle eligibility before time entry creation.
 * Extracted from TimeEntryService to reduce constructor bloat.
 *
 * <p>Founder ruling 2026-11-29: closing a matter locks new work until it is reopened, so every time
 * recording write on a CLOSED or ARCHIVED matter is refused here ({@link
 * ProjectLifecycleGuard#requireNotClosed}, which also holds the matter row FOR SHARE until commit).
 */
@Service
class TimeEntryValidationService {

  /** Refusal wording for a new time recording: "... Reopen it to log time on it." */
  static final String CLOSED_MATTER_LOG = "log time on it";

  /**
   * Refusal wording for editing, deleting or re-rating one: "... to change its time recordings."
   */
  static final String CLOSED_MATTER_CHANGE = "change its time recordings";

  private final ProjectLifecycleGuard projectLifecycleGuard;
  private final CustomerProjectRepository customerProjectRepository;
  private final CustomerRepository customerRepository;
  private final CustomerLifecycleGuard customerLifecycleGuard;

  TimeEntryValidationService(
      ProjectLifecycleGuard projectLifecycleGuard,
      CustomerProjectRepository customerProjectRepository,
      CustomerRepository customerRepository,
      CustomerLifecycleGuard customerLifecycleGuard) {
    this.projectLifecycleGuard = projectLifecycleGuard;
    this.customerProjectRepository = customerProjectRepository;
    this.customerRepository = customerRepository;
    this.customerLifecycleGuard = customerLifecycleGuard;
  }

  /**
   * Validates that the matter is neither CLOSED nor ARCHIVED and that any linked customer permits
   * time entry creation. Must be the transaction's first load of the matter.
   */
  void validateProjectAndCustomer(UUID projectId) {
    projectLifecycleGuard.requireNotClosed(projectId, CLOSED_MATTER_LOG);

    // Check lifecycle guard if project is linked to a customer
    customerProjectRepository
        .findFirstCustomerByProjectId(projectId)
        .ifPresent(
            custId ->
                customerRepository
                    .findById(custId)
                    .ifPresent(
                        customer ->
                            customerLifecycleGuard.requireActionPermitted(
                                customer, LifecycleAction.CREATE_TIME_ENTRY)));
  }

  /** Refuses a change to an existing time recording on a CLOSED or ARCHIVED matter. */
  void requireMatterOpenForChange(UUID projectId) {
    projectLifecycleGuard.requireNotClosed(projectId, CLOSED_MATTER_CHANGE);
  }

  /** Refuses new time on any CLOSED or ARCHIVED matter in the set, naming the matter. */
  void requireMattersOpenForNewTime(Collection<UUID> projectIds) {
    projectLifecycleGuard.requireNoneClosed(projectIds, CLOSED_MATTER_LOG);
  }

  /** {@code true} when the matter is CLOSED or ARCHIVED (read FOR SHARE); for skip semantics. */
  boolean isMatterClosed(UUID projectId) {
    return projectLifecycleGuard.isClosed(projectId);
  }
}
