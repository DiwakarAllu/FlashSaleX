package com.flashsalex.cdc.service;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cdc.enabled", havingValue = "true", matchIfMissing = true)
public class CdcHealthIndicator implements HealthIndicator {

    private final ProductChangeStreamPublisher publisher;

    @Override
    public Health health() {
        ProductChangeStreamPublisher.State state = publisher.getState();
        Health.Builder health = state == ProductChangeStreamPublisher.State.RUNNING
                ? Health.up()
                : Health.down();
        return health.withDetail("cdcState", state).build();
    }
}
