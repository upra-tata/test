package com.myntra.sgm.resilience;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DTO for circuit breaker configuration entries.
 * Maps to Switch configuration for dynamic CB management.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CircuitBreakerConfigEntry {

    private String name;
    private CircuitBreakerConfigDetails data;

    /**
     * Check if this entry has valid configuration data.
     */
    public boolean hasValidConfig() {
        return data != null;
    }
}
