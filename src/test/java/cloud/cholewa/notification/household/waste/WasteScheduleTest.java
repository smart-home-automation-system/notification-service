package cloud.cholewa.notification.household.waste;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.CronExpression;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

//The schedule of the waste collection reminders (HAS-626): application.yaml as the home profile reads it, the pass
//every five minutes, nothing scheduled while it is off, both passes bounded
class WasteScheduleTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withInitializer(context -> context.getEnvironment().getPropertySources()
            .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(Passes.class, WasteConfig.class, WasteSchedule.class);

    @Test
    void should_read_the_times_of_the_house() {
        contextRunner
            .withPropertyValues("spring.profiles.active=home")
            .run(context -> {
                assertThat(context).hasSingleBean(WasteSchedule.class);
                assertThat(context.getBean(WasteProperties.class)).isEqualTo(new WasteProperties(true,
                    Duration.ofMinutes(5), LocalTime.of(9, 0), LocalTime.of(20, 0), LocalTime.of(19, 0),
                    LocalTime.of(22, 0), "0 0 9 1,15 12 *", ZoneId.of("Europe/Warsaw")));
            });
    }

    //the delay as Spring schedules it: "5m" of application.yaml, not 5 ms - and the first pass waits one too
    @Test
    void should_look_for_a_reminder_every_five_minutes() {
        contextRunner
            .withUserConfiguration(Scheduling.class)
            .withPropertyValues("spring.profiles.active=home")
            .run(context -> assertThat(context.getBean(ScheduledTaskHolder.class).getScheduledTasks())
                .map(ScheduledTask::getTask)
                .filteredOn(FixedDelayTask.class::isInstance)
                .map(FixedDelayTask.class::cast)
                .singleElement()
                .satisfies(task -> {
                    assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofMinutes(5));
                    assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofMinutes(5));
                }));
    }

    @Test
    void should_look_for_the_next_year_twice_in_december_in_the_zone_of_the_house() throws NoSuchMethodException {
        final Scheduled check = WasteSchedule.class.getDeclaredMethod("checkSchedule").getAnnotation(Scheduled.class);
        assertThat(check.cron()).isEqualTo("${household.waste.schedule-check-at}");
        assertThat(check.zone()).isEqualTo("${household.waste.zone}");

        contextRunner
            .withPropertyValues("spring.profiles.active=home")
            .run(context -> {
                final WasteProperties properties = context.getBean(WasteProperties.class);
                final CronExpression cron = CronExpression.parse(properties.scheduleCheckAt());
                final ZonedDateTime first = cron.next(ZonedDateTime.of(LocalDateTime.of(2027, 1, 1, 0, 0), properties.zone()));
                assertThat(first.toInstant()).hasToString("2027-12-01T08:00:00Z");
                assertThat(cron.next(first).toInstant()).hasToString("2027-12-15T08:00:00Z");
            });
    }

    //the manual trigger reads the properties with the schedule off
    @Test
    void should_schedule_nothing_while_it_is_off() {
        contextRunner
            .withPropertyValues("spring.profiles.active=home,local")
            .run(context -> assertThat(context).doesNotHaveBean(WasteSchedule.class)
                .hasSingleBean(WasteProperties.class).hasBean("wasteClock"));
    }

    //a window no pass is certain to fall into would lose its reminder without a word
    @ParameterizedTest
    @ValueSource(strings = {
        "household.waste.check-every=0m", "household.waste.check-every=31m", "household.waste.zone=Mars/Olympus",
        "household.waste.advance-until=08:00", "household.waste.evening-until=19:04", "household.waste.evening-at=late"
    })
    void should_refuse_what_would_lose_a_reminder(final String property) {
        contextRunner
            .withPropertyValues("spring.profiles.active=home", property)
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void should_bound_both_passes() {
        final WasteReminders reminders = mock(WasteReminders.class);
        final WasteScheduleCheck check = mock(WasteScheduleCheck.class);
        when(reminders.run()).thenReturn(Mono.never());
        when(check.run()).thenReturn(Mono.never());
        final WasteSchedule schedule = new WasteSchedule(reminders, check);

        StepVerifier.withVirtualTime(schedule::remind)
            .thenAwait(Duration.ofMinutes(4).plusSeconds(1))
            .verifyComplete();
        StepVerifier.withVirtualTime(schedule::checkSchedule)
            .thenAwait(Duration.ofMinutes(4).plusSeconds(1))
            .verifyComplete();
    }

    @Configuration(proxyBeanMethods = false)
    static class Passes {

        @Bean
        WasteReminders wasteReminders() {
            return mock(WasteReminders.class);
        }

        @Bean
        WasteScheduleCheck wasteScheduleCheck() {
            return mock(WasteScheduleCheck.class);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Scheduling {
    }
}
