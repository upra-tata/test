# Technology Research & Decisions

**Feature**: Social Graph Mapping (SGM)  
**Date**: 2026-04-10

---

## Research Summary

This document captures technology decisions for the SGM service, focusing on LTS versions, trade-offs, and rationale.

---

## 1. Programming Language

### Decision: Java 21 LTS


| Option      | LTS Status       | Pros                                   | Cons                          | Decision               |
| ----------- | ---------------- | -------------------------------------- | ----------------------------- | ---------------------- |
| **Java 21** | ✅ Until 2031     | Virtual Threads, ZGC, Pattern Matching | Migration from older versions | ✅ **Selected**         |
| Java 17     | ✅ Until 2029     | Mature, stable                         | Missing Virtual Threads       | ❌ Missing key features |
| Kotlin      | ⚠️ JetBrains LTS | Concise, null-safe                     | Team expertise, compilation   | ❌ Learning curve       |
| Go          | ✅ Google support | Fast compile, small binaries           | Ecosystem immaturity          | ❌ Less ecosystem       |


**Rationale**:

- Virtual Threads (Project Loom) enable handling 10k+ concurrent connections with minimal memory
- ZGC provides sub-millisecond pause times for latency-sensitive workloads
- Spring Boot 3.x requires Java 17+; Java 21 is the latest LTS
- Team has existing Java expertise

---

## 2. Web Framework

### Decision: Spring Boot 3.2.x with WebFlux


| Option              | Version   | Pros                           | Cons                  | Decision        |
| ------------------- | --------- | ------------------------------ | --------------------- | --------------- |
| **Spring Boot 3.2** | 3.2.x LTS | Mature, reactive, native image | Resource intensive    | ✅ **Selected**  |
| Quarkus             | 3.x       | Fast startup, low memory       | Less mature ecosystem | ❌ Too new       |
| Micronaut           | 4.x       | AOT compilation, low memory    | Smaller community     | ❌ Less adoption |
| Vert.x              | 4.x       | Event-driven, lightweight      | Manual boilerplate    | ❌ More code     |


**Rationale**:

- Spring WebFlux provides non-blocking I/O for high-concurrency key retrieval
- Reactive Redis integration out of the box
- Excellent Kafka support with reactive consumers
- Native image support for potential serverless migration

---

## 3. Database

### Decision: PostgreSQL 16


| Option         | Version | Pros                      | Cons                 | Decision                    |
| -------------- | ------- | ------------------------- | -------------------- | --------------------------- |
| **PostgreSQL** | 16 LTS  | ACID, UUID support, JSON  | Write throughput     | ✅ **Selected**              |
| MySQL          | 8.0     | Widely used, mature       | Less feature-rich    | ❌ JSON support weaker       |
| MongoDB        | 7.x     | Flexible schema, sharding | Eventual consistency | ❌ Strong consistency needed |
| Cassandra      | 4.x     | High write throughput     | Complex operations   | ❌ Overkill for 10M rows     |
| CockroachDB    | 23.x    | Distributed SQL           | Cost, complexity     | ❌ Overkill                  |


**Rationale**:

- Native UUID type support (no conversion needed)
- ACID guarantees for 1:1 mapping immutability
- Excellent concurrency control for idempotency
- Proven at scale (10M+ rows trivial for PG)
- LTS support until 2028

---

## 4. Caching Layer

### Decision: Redis 7.x


| Option    | Version | Pros                            | Cons                    | Decision               |
| --------- | ------- | ------------------------------- | ----------------------- | ---------------------- |
| **Redis** | 7.x LTS | Sub-ms latency, data structures | Memory cost             | ✅ **Selected**         |
| Memcached | 1.6.x   | Simple, fast                    | No persistence, limited | ❌ Missing features     |
| Hazelcast | 5.x     | Distributed, embedded           | Complex clustering      | ❌ Overkill             |
| Caffeine  | 3.x     | In-process, fast                | Not distributed         | ❌ Multi-instance issue |


**Rationale**:

- Sub-millisecond latency achievable (< 2ms typical)
- Supports TTL for automatic expiration
- Redis Cluster for high availability
- Spring Data Redis provides reactive support
- Pipeline support for batch backfill operations

**Cache Strategy**:

- **Pattern**: Cache-Aside (application manages cache)
- **TTL**: 24 hours with background refresh
- **Eviction**: LRU (Least Recently Used)
- **Consistency**: Eventual (acceptable for key retrieval)

---

## 5. Message Queue

### Decision: Apache Kafka


| Option        | Version | Pros                    | Cons                      | Decision            |
| ------------- | ------- | ----------------------- | ------------------------- | ------------------- |
| **Kafka**     | 3.6.x   | High throughput, replay | Operational complexity    | ✅ **Selected**      |
| RabbitMQ      | 3.12.x  | Simple, routing         | Lower throughput          | ❌ Scale limitations |
| AWS SQS       | N/A     | Managed, simple         | Vendor lock-in, latency   | ❌ Latency concerns  |
| Redis Streams | 7.x     | Simple, unified         | Not designed for queueing | ❌ Wrong use case    |


**Rationale**:

- Spring Kafka provides excellent integration
- Consumer groups for horizontal scaling
- Replay capability for backfill scenarios
- Exactly-once processing with idempotency
- Myntra already has Kafka infrastructure

---

## 6. Connection Pool

### Decision: R2DBC with PostgreSQL

For reactive stack, traditional JDBC blocking pools don't work.


| Option          | Type     | Pros                       | Cons               | Decision              |
| --------------- | -------- | -------------------------- | ------------------ | --------------------- |
| **R2DBC**       | Reactive | Non-blocking, backpressure | Newer, less mature | ✅ **Selected**        |
| JDBC + HikariCP | Blocking | Mature, fast               | Blocking I/O       | ❌ Doesn't fit WebFlux |


**Rationale**:

- R2DBC is the standard for reactive database access in Spring
- Backpressure handling prevents overwhelming the database
- Connection pooling with r2dbc-pool

---

## 7. Migration Tool

### Decision: Flyway


| Option     | Pros                                  | Cons              | Decision           |
| ---------- | ------------------------------------- | ----------------- | ------------------ |
| **Flyway** | Simple, SQL-based, Spring integration | Version conflicts | ✅ **Selected**     |
| Liquibase  | XML/YAML support, rollbacks           | More complex      | ❌ Overkill         |
| Manual     | Full control                          | Error-prone       | ❌ Not maintainable |


**Rationale**:

- Native Spring Boot integration
- Versioned SQL scripts (V1__init.sql)
- Repeatable migrations for reference data
- Baseline support for existing databases

---

## 8. Testing Strategy

### Unit Testing: JUnit 5 + Mockito

- Standard for Spring Boot
- Excellent Kotlin-like assertions with AssertJ

### Integration Testing: Testcontainers


| Technology       | Purpose                                    |
| ---------------- | ------------------------------------------ |
| Testcontainers   | PostgreSQL, Redis, Kafka in Docker         |
| WireMock         | External service mocking                   |
| Spring Boot Test | Slice testing (@WebFluxTest, @DataJpaTest) |


**Rationale**:

- Testcontainers provides real database/Redis for integration tests
- No mocks for persistence layer - tests real behavior
- CI/CD compatible (Docker required)

---

## 9. Monitoring

### Decision: Micrometer + Prometheus


| Layer         | Technology                        |
| ------------- | --------------------------------- |
| Metrics       | Micrometer (Spring Boot Actuator) |
| Storage       | Prometheus                        |
| Visualization | Grafana                           |
| Logging       | SLF4J + Logback (JSON format)     |
| Tracing       | Micrometer Tracing + Brave        |


**Rationale**:

- Micrometer is the standard metrics facade for Spring Boot 3.x
- Prometheus exposition format
- Distributed tracing with trace_id/span_id

---

## 10. Deployment

### Decision: Kubernetes


| Aspect   | Decision                        |
| -------- | ------------------------------- |
| Platform | Kubernetes 1.28+                |
| Ingress  | NGINX Ingress Controller        |
| Scaling  | Horizontal Pod Autoscaler (HPA) |
| Database | AWS RDS PostgreSQL (managed)    |
| Cache    | AWS ElastiCache Redis (managed) |
| Kafka    | Amazon MSK (managed)            |


**Rationale**:

- Kubernetes is the standard at Myntra
- HPA for automatic scaling based on CPU/memory/custom metrics
- Managed services reduce operational burden

---

## Decision Summary Table


| Layer      | Technology               | Version   | LTS Until | Justification          |
| ---------- | ------------------------ | --------- | --------- | ---------------------- |
| Language   | Java                     | 21 LTS    | 2031      | Virtual Threads, ZGC   |
| Framework  | Spring Boot              | 3.2.x     | 2026+     | Reactive, mature       |
| Web        | Spring WebFlux           | 3.2.x     | -         | Non-blocking I/O       |
| Database   | PostgreSQL               | 16        | 2028      | ACID, UUID support     |
| Cache      | Redis                    | 7.x       | 2027+     | Sub-ms latency         |
| Messaging  | Apache Kafka             | 3.6.x     | -         | High throughput        |
| Migration  | Flyway                   | 10.x      | -         | Schema versioning      |
| Testing    | JUnit 5 + Testcontainers | 5.10/1.19 | -         | Real integration tests |
| Monitoring | Micrometer               | 1.12.x    | -         | Metrics standard       |
| Deployment | Kubernetes               | 1.28+     | -         | Industry standard      |


---

## Risk Assessment


| Risk               | Likelihood | Impact | Mitigation                                   |
| ------------------ | ---------- | ------ | -------------------------------------------- |
| R2DBC immaturity   | Medium     | Medium | Thorough testing, fallback to JDBC if issues |
| Redis memory cost  | Low        | Medium | Monitoring, eviction policies, right-sizing  |
| Kafka consumer lag | Low        | High   | Monitoring, auto-scaling, dead letter queues |
| UUID collision     | Very Low   | High   | Monitoring alerts, statistical impossibility |


---

## References

1. [Spring Boot 3.2 Release Notes](https://spring.io/blog)
2. [Java 21 Virtual Threads](https://openjdk.org/projects/loom/)
3. [PostgreSQL 16 Documentation](https://www.postgresql.org/docs/16/)
4. [Redis 7.x Documentation](https://redis.io/docs/)
5. [Kafka Documentation](https://kafka.apache.org/documentation/)

