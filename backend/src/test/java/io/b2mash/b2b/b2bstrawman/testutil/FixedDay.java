package io.b2mash.b2b.b2bstrawman.testutil;

import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * "Today" for a few Spring beans, without a new Spring context key (RG-a, first used by the #1946
 * characterisation test): each bean's {@code clock} field is swapped for a fixed SA clock at midday
 * of {@code day} while {@code step} runs, and restored afterwards — also when the step fails. Only
 * the beans named see the day; everything else (posting timestamps, list lock times) keeps the real
 * clock, so swap only the beans whose "today" the test is about.
 */
public final class FixedDay {

  /** A test step that may throw. */
  public interface Step {
    void run() throws Exception;
  }

  private FixedDay() {}

  /** Runs {@code step} with "today" = {@code day} in each of {@code beans}. */
  public static void onDay(LocalDate day, Step step, Object... beans) throws Exception {
    var fixed =
        Clock.fixed(day.atTime(LocalTime.NOON).atZone(KaziTime.ZONE).toInstant(), KaziTime.ZONE);
    var targets = new ArrayList<Object>();
    var saved = new ArrayList<Object>();
    for (Object bean : beans) {
      Object target = AopTestUtils.getUltimateTargetObject(bean);
      targets.add(target);
      saved.add(ReflectionTestUtils.getField(target, "clock"));
    }
    try {
      targets.forEach(t -> ReflectionTestUtils.setField(t, "clock", fixed));
      step.run();
    } finally {
      for (int i = 0; i < targets.size(); i++) {
        ReflectionTestUtils.setField(targets.get(i), "clock", saved.get(i));
      }
    }
  }
}
