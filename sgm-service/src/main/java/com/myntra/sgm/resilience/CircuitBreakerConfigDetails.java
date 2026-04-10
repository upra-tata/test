package com.myntra.sgm.resilience;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Details for a circuit breaker configuration.
 * Defines thresholds, windows, and timing parameters.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CircuitBreakerConfigDetails {

    // Failure threshold percentage
    private float failureRateThreshold = 50.0f;

    // Slow call threshold percentage
    private float slowCallRateThreshold = 50.0f;

    // Wait duration in open state (milliseconds)
    private long waitDurationInOpenState = 180000L; // 180 seconds

    // Slow call duration threshold (milliseconds)
    private long slowCallDurationThreshold = 10000L; // 10 seconds

    // Number of calls permitted in half-open state
    private int permittedNumberOfCalls = 50;

    // Minimum number of calls before calculating failure rate
    private int minimumNumberOfCalls = 400;

    // Sliding window size
    private int slidingWindowSize = 500;

    // Whether to disable the circuit breaker
    private boolean disable = false;

    /**
     * Builder with default values.
     */
    public static CircuitBreakerConfigDetailsBuilder builder() {
        return new CircuitBreakerConfigDetailsBuilder();
    }
}
