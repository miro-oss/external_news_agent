package com.example.be.global.config;

import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.stereotype.Component;

@Component
public class GlobalNewsFeedsMigrationStrategy implements FlywayMigrationStrategy {
    private static final MigrationVersion SEED_VERSION = MigrationVersion.fromVersion("67");

    @Override
    public void migrate(Flyway flyway) {
        // 일부 DB는 V67을 로컬에서 이미 적용했고, 기존 main 배포는 V66에서 V68로 넘어갔다.
        var ignored = Arrays.stream(flyway.info().all())
                .filter(migration -> migration.getState() == MigrationState.IGNORED)
                .toList();
        if (ignored.size() == 1 && isGlobalFeedSeed(ignored.getFirst())) {
            Flyway.configure()
                    .configuration(flyway.getConfiguration())
                    .target(SEED_VERSION)
                    .outOfOrder(true)
                    .validateOnMigrate(true)
                    .load()
                    .migrate();
        }
        flyway.migrate();
    }

    private static boolean isGlobalFeedSeed(MigrationInfo migration) {
        return SEED_VERSION.equals(migration.getVersion())
                && "V67__seed_global_news_feeds.sql".equals(migration.getScript());
    }
}
