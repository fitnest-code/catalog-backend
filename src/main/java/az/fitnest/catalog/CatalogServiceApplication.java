package az.fitnest.catalog;

import az.fitnest.catalog.configuration.ReservationBookingProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.repository.configuration.EnableRedisRepositories;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.TimeZone;

@SpringBootApplication
@EnableAsync
@EnableJpaAuditing
@EnableKafka
@org.springframework.scheduling.annotation.EnableScheduling
@EnableJpaRepositories(basePackages = "az.fitnest.catalog.repository")
@EnableRedisRepositories(basePackages = {})
@EnableConfigurationProperties(ReservationBookingProperties.class)
public class CatalogServiceApplication {

    public static void main(String[] args) {
        // before Spring: pgjdbc copies the JVM zone into every DB session (day grouping, timestamptz)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Baku"));
        try {
            SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_INHERITABLETHREADLOCAL);
        } catch (Throwable t) {
            System.err.println("Warning: unable to set SecurityContextHolder strategy: " + t.getMessage());
        }
        SpringApplication.run(CatalogServiceApplication.class, (String[]) args);
    }
}
