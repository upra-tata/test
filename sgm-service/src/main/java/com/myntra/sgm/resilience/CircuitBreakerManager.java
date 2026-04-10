package com.myntra.sgm.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager for Resilience4j Circuit Breakers.
 * Supports dynamic configuration refresh from Switch.
 */
@Slf4j
@Component
public class CircuitBreakerManager {

    private volatile CircuitBreakerRegistry circuitBreakerRegistry;
    private final MeterRegistry meterRegistry;

    // Cache of last known configurations for comparison
    private final ConcurrentHashMap<String, CircuitBreakerConfig> lastKnownConfigs = new ConcurrentHashMap<>();

    public CircuitBreakerManager(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /**
     * Initialize circuit breakers with default configuration.
     */
    @PostConstruct
    public void init() {
        log.info("Initializing Circuit Breaker Registry");
        this.circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults();

        // Create default circuit breakers
        createCircuitBreaker("keyGeneration", getDefaultKeyGenerationConfig());
        createCircuitBreaker("keyRetrieval", getDefaultKeyRetrievalConfig());

        // Bind metrics
        createPrometheusMetrics();

        log.info("Circuit Breaker initialization complete");
    }

    /**
     * Get a circuit breaker by name. Creates with default config if not exists.
     */
    public CircuitBreaker getCircuitBreaker(String name) {
        if (circuitBreakerRegistry == null) {
            init();
        }

        try {
            return circuitBreakerRegistry.circuitBreaker(name, name);
        } catch (Exception e) {
            log.warn("Circuit breaker {} not found, creating with default config", name);
            createCircuitBreaker(name, getDefaultConfig());
            return circuitBreakerRegistry.circuitBreaker(name, name);
        }
    }

    /**
     * Check if a circuit breaker is open (failing).
     */
    public boolean isCircuitOpen(String circuitBreakerName) {
        CircuitBreaker cb = getCircuitBreaker(circuitBreakerName);
        return cb == null ||
               CircuitBreaker.State.OPEN.equals(cb.getState()) ||
               CircuitBreaker.State.FORCED_OPEN.equals(cb.getState());
    }

    /**
     * Check if fail-safe mode should be activated.
     */
    public boolean shouldActivateFailSafe(String circuitBreakerName) {
        return isCircuitOpen(circuitBreakerName);
    }

    /**
     * Scheduled task to reload circuit breaker configuration from Switch.
     * Runs every 5 minutes.
     */
    @Scheduled(cron = "${sgm.circuitbreaker.reload.cron:0 0/5 * * * ?}")
    public void reloadCircuitBreakerConfig() {
        log.info("Checking for circuit breaker configuration updates");

        // TODO: Fetch configuration from Switch
        // List<CircuitBreakerConfigEntry> configs = switchManager.getConfig("cbConfig", ...);

        // For now, just log that the cron is working
        log.debug("Circuit breaker config reload check completed");
    }

    /**
     * Create a circuit breaker with the given configuration.
     */
    private void createCircuitBreaker(String name, CircuitBreakerConfig config) {
        circuitBreakerRegistry.addConfiguration(name, config);
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker(name, name);
        lastKnownConfigs.put(name, config);
        log.info("Created circuit breaker: {} with state: {}", name, cb.getState());
    }

    /**
     * Bind circuit breaker metrics to Prometheus.
     */
    private void createPrometheusMetrics() {
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(circuitBreakerRegistry)
                .bindTo(meterRegistry);
        log.info("Circuit Breaker metrics bound to Prometheus");
    }

    /**
     * Get default configuration for key generation.
     */
    private CircuitBreakerConfig getDefaultKeyGenerationConfig() {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slowCallRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .slowCallDurationThreshold(Duration.ofSeconds(1))
                .permittedNumberOfCallsInHalfOpenState(20)
                .minimumNumberOfCalls(20)
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(100)
                .enableAutomaticTransitionFromOpenToHalfOpen()
                .build();
    }

    /**
     * Get default configuration for key retrieval.
     */
    private CircuitBreakerConfig getDefaultKeyRetrievalConfig() {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slowCallRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .slowCallDurationThreshold(Duration.ofMillis(500))
                .permittedNumberOfCallsInHalfOpenState(20)
                .minimumNumberOfCalls(20)
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(100)
                .enableAutomaticTransitionFromOpenToHalfOpen()
                .build();
    }

    /**
     * Get generic default configuration.
     */
    private CircuitBreakerConfig getDefaultConfig() {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .permittedNumberOfCallsInHalfOpenState(10)
                .minimumNumberOfCalls(10)
                .slidingWindowSize(100)
                .enableAutomaticTransitionFromOpenToHalfOpen()
                .build();
    }

    /**
     * Build Resilience4j config from our DTO.
     */
    private CircuitBreakerConfig buildConfigFromDTO(CircuitBreakerConfigDetails details) {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(details.getFailureRateThreshold())
                .slowCallRateThreshold(details.getSlowCallRateThreshold())
                .waitDurationInOpenState(Duration.ofMillis(details.getWaitDurationInOpenState()))
                .slowCallDurationThreshold(Duration.ofMillis(details.getSlowCallDurationThreshold()))
                .permittedNumberOfCallsInHalfOpenState(details.getPermittedNumberOfCalls())
                .minimumNumberOfCalls(details.getMinimumNumberOfCalls())
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(details.getSlidingWindowSize())
                .enableAutomaticTransitionFromOpenToHalfOpen()
                .build();
    }
}
