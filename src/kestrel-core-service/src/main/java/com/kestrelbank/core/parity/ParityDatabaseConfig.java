package com.kestrelbank.core.parity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * A parity run always starts from an empty schema (Flyway clean + migrate) so a PostgreSQL
 * database left over from earlier runs cannot leak state; requires
 * {@code spring.flyway.clean-disabled=false}, which run-parity.sh passes.
 */
@Configuration
@ConditionalOnProperty("kestrel.parity.cases")
public class ParityDatabaseConfig {

    @Bean
    FlywayMigrationStrategy cleanThenMigrate() {
        return flyway -> {
            flyway.clean();
            flyway.migrate();
        };
    }
}
