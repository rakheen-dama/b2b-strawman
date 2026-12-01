package io.b2mash.b2b.b2bstrawman.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.b2mash.b2b.b2bstrawman.demo.seed.LegalDemoDataSeeder;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustPrimaryLock;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Phase 95 678A (ADR-404, HB-5, HB-7): who may write {@code trust_accounts.is_primary}, over main
 * classes only. The flag is set or cleared by {@code TrustAccountService.makePrimary} and {@code
 * closeTrustAccount} (setters) and by {@code createTrustAccount} and the demo seeder (constructor);
 * each service method takes {@link TrustPrimaryLock} before it reads or writes a primary. Nothing
 * else takes that lock — no posting does, so it adds no edge to the posting lock order.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustPrimaryWritersScanTest {

  private static final String CREATE = "TrustAccountService.createTrustAccount";
  private static final String MAKE_PRIMARY = "TrustAccountService.makePrimary";
  private static final String CLOSE = "TrustAccountService.closeTrustAccount";

  /** The entity's own steps the lock must precede, besides every account repository call. */
  private static final Set<String> LOCKED_ENTITY_STEPS = Set.of("setPrimary", "close", "<init>");

  private JavaClasses main;

  @BeforeAll
  void importMainClasses() {
    main =
        new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("io.b2mash.b2b.b2bstrawman");
  }

  @Test
  void theFlagIsSetOnlyByMakePrimaryAndClose() {
    assertThat(callersOf(TrustAccount.class, "setPrimary")).containsExactly(CLOSE, MAKE_PRIMARY);
    assertThat(callersOf(TrustAccount.class, "close")).containsExactly(CLOSE);
  }

  @Test
  void anAccountIsConstructedOnlyByCreateAndTheDemoSeeder() {
    var callers =
        accessesTo(TrustAccount.class, "<init>")
            .filter(call -> !call.getOriginOwner().isEquivalentTo(TrustAccount.class))
            .toList();
    assertThat(callers).extracting(call -> call.getOriginOwner().getName()).isNotEmpty();
    assertThat(callers.stream().map(call -> call.getOriginOwner().getName()).distinct())
        .containsExactlyInAnyOrder(
            TrustAccountService.class.getName(), LegalDemoDataSeeder.class.getName());
    assertThat(
            callers.stream()
                .filter(call -> call.getOriginOwner().isEquivalentTo(TrustAccountService.class))
                .map(TrustPrimaryWritersScanTest::origin)
                .distinct())
        .containsExactly(CREATE);
  }

  @Test
  void createMakePrimaryAndCloseTakeTheLockFirst() {
    JavaClass service = main.get(TrustAccountService.class);
    for (var name : List.of("createTrustAccount", "makePrimary", "closeTrustAccount")) {
      JavaMethod method =
          service.getMethods().stream()
              .filter(m -> m.getName().equals(name))
              .findFirst()
              .orElseThrow();
      int lockLine =
          lines(method, call -> call.getTargetOwner().isEquivalentTo(TrustPrimaryLock.class))
              .min(Comparator.naturalOrder())
              .orElseThrow(() -> new AssertionError(name + " does not take TrustPrimaryLock"));
      var stepLines =
          lines(
                  method,
                  // Any repository call (an inherited one has the repository as its owner too):
                  // an entity loaded before the lock would not be refreshed by the locking read.
                  // The lock itself is a TrustPrimaryLock call.
                  call ->
                      call.getTargetOwner().isEquivalentTo(TrustAccountRepository.class)
                          || (call.getTargetOwner().isEquivalentTo(TrustAccount.class)
                              && LOCKED_ENTITY_STEPS.contains(call.getName())))
              .toList();
      assertThat(stepLines).as("%s reads or writes an account", name).isNotEmpty();
      assertThat(stepLines)
          .as("%s takes TrustPrimaryLock (line %s) before every account step", name, lockLine)
          .allMatch(line -> line > lockLine);
    }
  }

  @Test
  void onlyTheAccountServiceTakesTheLock() {
    assertThat(callersOf(TrustPrimaryLock.class, "acquire"))
        .containsExactly(CLOSE, CREATE, MAKE_PRIMARY);
    assertThat(callersOf(TrustAccountRepository.class, "lockPrimaryFlag"))
        .containsExactly("TrustPrimaryLock.acquire");
  }

  // --- helpers ---

  /** "Class.method" of every caller of {@code owner.name}, sorted. */
  private Set<String> callersOf(Class<?> owner, String name) {
    return accessesTo(owner, name)
        .map(TrustPrimaryWritersScanTest::origin)
        .collect(Collectors.toCollection(TreeSet::new));
  }

  private Stream<JavaAccess<?>> accessesTo(Class<?> owner, String name) {
    return main.stream()
        .flatMap(c -> c.getAccessesFromSelf().stream())
        .filter(a -> a.getTargetOwner().isEquivalentTo(owner) && a.getName().equals(name));
  }

  private static Stream<Integer> lines(JavaMethod method, Predicate<JavaAccess<?>> matching) {
    return method.getAccessesFromSelf().stream().filter(matching).map(JavaAccess::getLineNumber);
  }

  private static String origin(JavaAccess<?> access) {
    JavaCodeUnit unit = access.getOrigin();
    return unit.getOwner().getSimpleName() + "." + unit.getName();
  }
}
