<!--
SYNC IMPACT REPORT
==================
Version Change: 0.0.0 → 1.0.0 (Initial Draft)
Modified Principles: All new (previously template placeholders)
Added Sections:
  - Core Principles (5 major principles)
  - Internal Platform Integration (Switch, Wixdbk, AuthNZ)
  - Resilience Patterns (Rate Limiting, Circuit Breakers)
  - Build & Deployment Standards
  - Service Communication Standards
  - Governance
Removed Sections: None
Templates Requiring Updates:
  - ✅ plan-template.md (Constitution Check section aligned)
  - ✅ spec-template.md (Myntra-specific NFRs added)
  - ✅ tasks-template.md (Gradle, resilience tasks added)
Deferred Items: None
-->

# Myntra Platform Services Constitution

## Core Principles

### I. Runtime Configuration Management (Switch Integration)

All services MUST integrate with Myntra's Switch platform for runtime configuration and feature flag management.

**Requirements**:
- Switch client MUST be configured with namespace, user, password, and URL
- Feature flags and dynamic configs MUST be fetched from Switch, not hardcoded
- Switch configs MUST refresh periodically (5-minute cron recommended)
- Rate limiting and circuit breaker configs MUST be stored in Switch
- Service startup MUST validate Switch connectivity

**Reference Implementation**:
- Switch Client: `com.myntra:switch:2.11.0`
- Config Pattern: `SwitchManager` class for feature gate fetching
- Refresh Pattern: `@Scheduled(cron)` for config reloads

### II. Secrets Management (Wixdbk + AuthNZ)

All credentials and sensitive configuration MUST be stored in Wixdbk and accessed via AuthNZ authentication.

**Requirements**:
- Database passwords, API keys, and secrets MUST NOT be in code or plain config files
- Wixdbk integration requires AuthNZ for JWT token-based authentication
- AuthNZ MUST be configured with Spiffe ID and socket path
- Credentials MUST be fetched at runtime using `WixdbkProviderConfig`
- Secret PIN file path MUST be configured per environment

**Dependencies**:
- `com.myntra:credentials-provider-util:1.2.3`
- `com.myntra.authnz:core:1.2.1`

**Reference Implementation**:
- `/repos/CG/subscription-manager/config/wixdbk/WixdbkCredentialProviderConfig.java`
- `/repos/CG/subscription-manager/config/authnz/AuthNZConfig.java`

### III. Resilience Patterns (Resilience4j)

All external service calls MUST be protected with rate limiting and circuit breakers using Resilience4j.

**Rate Limiting Requirements**:
- MUST use `resilience4j-spring-boot3` library (version 2.2.0 or latest LTS)
- Rate limit configs MUST be stored in Switch and refresh every 5 minutes
- Each API/client MUST have configurable limits per client
- Allow-list paths MUST be supported for bypassing limits
- Rate limit exceeded MUST return 429 status with retry-after header

**Circuit Breaker Requirements**:
- MUST use Resilience4j CircuitBreakerRegistry
- CB configs MUST be stored in Switch with periodic refresh
- Each external service MUST have named circuit breaker instance
- Prometheus metrics MUST be bound for CB state monitoring
- CB states: CLOSED, OPEN, HALF_OPEN, DISABLED (force disable via Switch)
- Automatic transition from OPEN to HALF_OPEN MUST be enabled
- CB ignore exceptions MUST be configurable per instance

**Reference Implementation**:
- `/repos/CG/subscription-manager/manager/RateLimitManager.java`
- `/repos/PROJ_payments/resilience/PaymentsCircuitBreaker.java`

### IV. Build & Profile Management (Gradle)

All services MUST use Gradle with standardized profile-based configuration management.

**Build Requirements**:
- Gradle wrapper MUST be used (consistent Gradle version)
- Spring Boot 3.3.x (or latest LTS) with dependency management
- RPM packaging for deployment (`nebula.ospackage` plugin)
- Jacoco for test coverage reporting
- Artifactory repositories for Myntra internal dependencies

**Profile Requirements**:
- Profiles directory structure: `profiles/{profile-name}/conf/`
- Each profile MUST have `application.yml` with environment-specific configs
- Standard profiles: `local`, `ci-debug`, `ci-prod`, `k8s-prod`, `docker`
- Startup/shutdown scripts MUST be in `profiles/{profile}/init/`
- Deployment scripts MUST be in `profiles/{profile}/scripts/`

**Gradle Dependencies (Mandatory)**:
```groovy
implementation 'io.github.resilience4j:resilience4j-spring-boot3:2.2.0'
implementation 'com.myntra:switch:2.11.0'
implementation 'com.myntra:credentials-provider-util:1.2.3'
implementation 'com.myntra.authnz:core:1.2.1'
implementation 'io.micrometer:micrometer-registry-prometheus:1.10.3'
```

### V. Health Check & Load Balancer Integration

All services MUST implement standardized health check endpoints for load balancer management.

**Health Check Requirements**:
- Endpoint: `GET /health/check` - Returns 200 OK if in LB, 404 if not
- Endpoint: `GET /health/bringInLB` - Marks service as ready (returns 200)
- Endpoint: `GET /health/bringOutOfLB` - Marks service as not ready (returns 200)
- Endpoint: `GET /health/hello` - Hello message if in LB (for debugging)
- In-LB state MUST be maintained in memory (boolean flag)
- Health checks SHOULD be used by K8s/Docker startup scripts

**Reference Implementation**:
- `/repos/CG/subscription-manager/controller/HealthCheck.java`

## Internal Platform Integration Standards

### Switch Configuration Pattern

```yaml
# application.yml
switch:
  url: http://switch.{env}.myntra.com/
  user: ${SWITCH_USER}
  password: ${SWITCH_PASSWORD}
  namespace: ${SWITCH_NAMESPACE}
```

```java
@Component
@AllArgsConstructor
public class SwitchManager {
    private final SwitchClient switchClient;
    
    public <T> T getConfig(String key, T defaultValue, Class<T> type) {
        return switchClient.fetchFeatureGate(key, defaultValue, type);
    }
}
```

### Wixdbk + AuthNZ Configuration Pattern

```yaml
# application.yml
wixdbk:
  serviceName: ${SERVICE_NAME}
  wixdbkUrl: http://wixdbk.{env}.myntra.com/api/
  wixdbkConnectTimeOut: 3500
  wixdbkSocketTimeout: 3500
  wixdbkSecretPinFilePath: /myntra/{service}/conf/secretpinvalue.json
  credentials:
    - credentialName: {db}_RW
      providerType: "WIXDBK"
      confidentialityLevel: "SENSITIVE"

authnz:
  authNZMandatory: true
  appName: ${SERVICE_NAME}
  spiffeId: spiffe://myntra.com/{service}
  spiffeSocketPath: unix:///run/spire/sockets/agent.sock
  jwtTimeout: 5000
  globalSwitchUrl: http://switch.{env}.myntra.com/
```

### Resilience4j Configuration Pattern

```yaml
# application.yml - Static defaults (overridden by Switch)
resilience4j:
  circuitbreaker:
    configs:
      default:
        slidingWindowSize: 500
        slidingWindowType: COUNT_BASED
        waitDurationInOpenState: 180s
        failureRateThreshold: 50
        minimumNumberOfCalls: 400
        registerHealthIndicator: true
```

```java
@Scheduled(cron="${cb.reload.cron:0 0/5 * * * ?}")
public void reloadCircuitBreaker() {
    List<CircuitBreakerConfigEntry> configs = switchClient.getCBConfigs();
    if (isReloadRequired(configs)) {
        reinitializeCircuitBreakers(configs);
    }
}
```

## Service Communication Standards

### GRPC Services

When implementing GRPC services:
- Proto definitions MUST be in shared repository
- Server MUST use `grpc-server-spring-boot-starter`
- Client MUST use `grpc-client-spring-boot-starter`
- Deadline/timeout MUST be configured per method
- Resilience patterns (CB, RL) MUST wrap GRPC calls

### REST API Standards

- Base path: `/{service-name}` (e.g., `/subscription-manager`)
- Context path MUST be configured in `application.yml`
- Max HTTP header size: 200KB (configurable per profile)
- Server port: 8080 (default), profile-specific overrides allowed

## Governance

**Version**: 1.0.0 | **Ratified**: 2026-04-10 | **Last Amended**: 2026-04-10

### Amendment Process

1. Propose changes via PR to this constitution
2. Architecture team review required
3. Reference implementations MUST be updated before merge
4. All dependent services SHOULD be notified of breaking changes

### Compliance Review

- All PRs MUST be checked against constitution principles
- CI pipeline MUST validate Switch, Wixdbk, AuthNZ integration
- Resilience patterns MUST be verified in integration tests
- Profile configurations MUST be validated for each environment

### Reference Repositories

| Pattern | Repository Path |
|---------|-----------------|
| Switch + Rate Limiting + Wixdbk + AuthNZ | `/repos/CG/subscription-manager` |
| Circuit Breaker | `/repos/PROJ_payments/service/src/main/java/com/myntra/payments/resilience` |
| Health Check | `/repos/CG/subscription-manager/controller/HealthCheck.java` |
| Gradle Build | `/repos/CG/subscription-manager/build.gradle` |
| Profile Configs | `/repos/CG/subscription-manager/profiles/` |

---

*This constitution defines the mandatory patterns for all Myntra platform services. Exceptions require Architecture team approval.*
