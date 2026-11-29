package io.b2mash.b2b.b2bstrawman.architecture;

import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.nameMatching;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.MatterClosureService;

/**
 * Founder ruling 2026-11-29 (PR #1913): the {@code *OnOverrideClose} methods ({@code
 * CourtCalendarService.cancelOpenCourtDatesOnOverrideClose}, {@code
 * PrescriptionTrackerService.resolveOpenTrackersOnOverrideClose}) skip the closed-matter guard
 * because {@code MatterClosureService.performClose} holds the matter {@code FOR UPDATE} while it
 * calls them. Any other caller would write to a matter without that lock or that guard, so only the
 * closure service may call them.
 */
@AnalyzeClasses(
    packages = "io.b2mash.b2b.b2bstrawman",
    importOptions = ImportOption.DoNotIncludeTests.class)
class OverrideCloseCallersArchTest {

  @ArchTest
  static final ArchRule on_override_close_methods_are_called_only_by_the_closure_service =
      noClasses()
          .that()
          .doNotBelongToAnyOf(MatterClosureService.class)
          .should()
          .callMethodWhere(target(nameMatching(".*OnOverrideClose")))
          .because(
              "the *OnOverrideClose methods skip the closed-matter guard and rely on"
                  + " MatterClosureService.performClose holding the matter FOR UPDATE");
}
