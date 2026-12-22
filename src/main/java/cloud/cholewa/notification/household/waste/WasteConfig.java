package cloud.cholewa.notification.household.waste;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The properties of the waste collection reminders, bound whether the pass is scheduled or not - the manual trigger
 * reads them too - and the clock of the house their due times are read by.
 */
@Configuration
@EnableConfigurationProperties(WasteProperties.class)
class WasteConfig {

    @Bean
    Clock wasteClock(final WasteProperties properties) {
        return Clock.system(properties.zone());
    }
}
