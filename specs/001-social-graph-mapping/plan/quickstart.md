# Quickstart Guide: SGM Service

**Feature**: Social Graph Mapping (SGM)  
**Date**: 2026-04-10

---

## Prerequisites

- Java 21 LTS (Amazon Corretto or Eclipse Temurin)
- Maven 3.9+
- Docker & Docker Compose (for local development)
- IDE (IntelliJ IDEA recommended)
- Git

---

## 1. Environment Setup

### 1.1 Install Java 21

```bash
# macOS (Homebrew)
brew install --cask temurin

# Verify
java -version
# OpenJDK 64-Bit Server VM Temurin-21.0.x
```

### 1.2 Install Maven

```bash
# macOS
brew install maven

# Verify
mvn -version
# Apache Maven 3.9.x
```

### 1.3 Clone Repository

```bash
git clone https://github.com/myntra/sgm-service.git
cd sgm-service
```

---

## 2. Local Development

### 2.1 Start Infrastructure (Docker Compose)

```bash
# Start PostgreSQL, Redis, Kafka
docker-compose -f docker-compose.dev.yml up -d

# Verify services
docker-compose ps

# PostgreSQL: localhost:5432
# Redis: localhost:6379
# Kafka: localhost:9092
```

**docker-compose.dev.yml**:
```yaml
version: '3.8'
services:
  postgres:
    image: postgres:16-alpine
    environment:
      POSTGRES_DB: sgm
      POSTGRES_USER: sgm
      POSTGRES_PASSWORD: sgm
    ports:
      - "5432:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data

  redis:
    image: redis:7-alpine
    ports:
      - "6379:6379"
    command: redis-server --appendonly yes

  zookeeper:
    image: confluentinc/cp-zookeeper:7.5.0
    environment:
      ZOOKEEPER_CLIENT_PORT: 2181

  kafka:
    image: confluentinc/cp-kafka:7.5.0
    depends_on:
      - zookeeper
    ports:
      - "9092:9092"
    environment:
      KAFKA_BROKER_ID: 1
      KAFKA_ZOOKEEPER_CONNECT: zookeeper:2181
      KAFKA_ADVERTISED_LISTENERS: PLAINTEXT://localhost:9092
      KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1

volumes:
  postgres_data:
```

### 2.2 Configure Application

Create `application-local.yml`:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/sgm
    username: sgm
    password: sgm
  
  data:
    redis:
      host: localhost
      port: 6379
      timeout: 2000ms
  
  kafka:
    bootstrap-servers: localhost:9092
    consumer:
      group-id: sgm-local

server:
  port: 8080

logging:
  level:
    com.myntra.sgm: DEBUG
```

### 2.3 Run Migrations

```bash
# Flyway automatically runs on startup
# Or manually:
mvn flyway:migrate -Dflyway.configFiles=flyway.conf
```

### 2.4 Start Application

```bash
# Using Maven
mvn spring-boot:run -Dspring-boot.run.profiles=local

# Or run from IDE
# Main class: com.myntra.sgm.SgmServiceApplication
```

**Verify startup**:
```bash
curl http://localhost:8080/actuator/health
# {"status":"UP"}
```

---

## 3. Testing

### 3.1 Run Unit Tests

```bash
mvn test
```

### 3.2 Run Integration Tests

```bash
# Requires Docker (Testcontainers)
mvn integration-test

# Or with profile
mvn test -P integration-test
```

### 3.3 Manual Testing

```bash
# Generate key for new user
curl -X POST http://localhost:8080/api/v1/keys \
  -H "Content-Type: application/json" \
  -d '{
    "uidx": "550e8400-e29b-41d4-a716-446655440000",
    "platform_type": "APP"
  }'

# Response:
# {
#   "uidx": "550e8400-e29b-41d4-a716-446655440000",
#   "sharing_key": "aK9mP2vL7xZ",
#   "platform_type": "APP",
#   "created_at": "2026-04-10T12:00:00Z"
# }

# Retrieve key
curl http://localhost:8080/api/v1/keys/550e8400-e29b-41d4-a716-446655440000 \
  -H "X-Platform-Type: APP"
```

---

## 4. Development Workflow

### 4.1 Code Structure

```
src/
├── main/
│   ├── java/com/myntra/sgm/
│   │   ├── config/          # Configuration classes
│   │   ├── controller/      # REST controllers
│   │   ├── service/         # Business logic
│   │   ├── repository/      # Data access
│   │   ├── model/           # Entities, DTOs
│   │   ├── kafka/           # Consumers/Producers
│   │   ├── cache/           # Redis operations
│   │   └── exception/       # Error handling
│   └── resources/
│       ├── application.yml
│       ├── application-local.yml
│       └── db/migration/    # Flyway scripts
└── test/
    ├── java/...             # Unit & integration tests
    └── resources/           # Test data
```

### 4.2 Key Classes

| Class | Purpose |
|-------|---------|
| `SharingKeyController` | REST endpoints |
| `KeyGenerationService` | Generate sharing keys |
| `KeyRetrievalService` | Retrieve with caching |
| `BackfillService` | Batch processing |
| `SharingKeyCache` | Redis operations |
| `UserRegistrationConsumer` | Kafka consumer |

### 4.3 Debugging

```bash
# Enable debug logging
export LOG_LEVEL_DEBUG=true
mvn spring-boot:run

# Remote debugging
mvn spring-boot:run -Dspring-boot.run.jvmArguments="-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005"
```

---

## 5. Common Tasks

### 5.1 Reset Database

```bash
# Stop containers
docker-compose -f docker-compose.dev.yml down -v

# Start fresh
docker-compose -f docker-compose.dev.yml up -d
```

### 5.2 View Logs

```bash
# Application logs
mvn spring-boot:run | grep -E "(ERROR|WARN|INFO)"

# Docker logs
docker-compose -f docker-compose.dev.yml logs -f postgres
docker-compose -f docker-compose.dev.yml logs -f redis
```

### 5.3 Connect to Database

```bash
# PostgreSQL CLI
docker exec -it sgm_postgres psql -U sgm -d sgm

# Redis CLI
docker exec -it sgm_redis redis-cli
```

### 5.4 Trigger Backfill (Local)

```bash
curl -X POST http://localhost:8080/api/v1/admin/backfill \
  -H "Authorization: Bearer {admin_token}" \
  -d '{
    "batch_size": 100,
    "rate_per_minute": 1000,
    "resume_from": null
  }'
```

---

## 6. Troubleshooting

### Issue: Connection refused to PostgreSQL

```bash
# Check if container is running
docker-compose ps

# Check logs
docker-compose logs postgres

# Verify port
lsof -i :5432
```

### Issue: Redis connection timeout

```bash
# Check Redis
redis-cli ping
# Should return PONG

# Check maxmemory
redis-cli INFO memory
```

### Issue: Kafka consumer not receiving messages

```bash
# List topics
kafka-topics --bootstrap-server localhost:9092 --list

# Check consumer groups
kafka-consumer-groups --bootstrap-server localhost:9092 --describe --group sgm-local

# Produce test message
echo '{"uidx":"550e8400-e29b-41d4-a716-446655440000","platform_type":"APP"}' | \
  kafka-console-producer --broker-list localhost:9092 --topic user.registration.completed
```

### Issue: Slow query performance

```bash
# Enable query logging in PostgreSQL
SET log_min_duration_statement = 100;

# Check slow queries
SELECT query, mean_exec_time FROM pg_stat_statements ORDER BY mean_exec_time DESC;
```

---

## 7. IDE Setup

### IntelliJ IDEA

1. Import as Maven project
2. Enable annotation processing (Lombok)
3. Configure code style (Myntra Java Style)
4. Set run configuration:
   - Main class: `com.myntra.sgm.SgmServiceApplication`
   - VM options: `-Dspring.profiles.active=local`

### VS Code

```bash
# Install extensions
# - Extension Pack for Java
# - Spring Boot Extension Pack
# - Lombok Annotations Support

# Open project
code .
```

---

## 8. Resources

- **Specification**: [spec.md](../spec.md)
- **HLD**: [HLD.md](./HLD.md)
- **LLD**: [LLD.md](./LLD.md)
- **API Docs**: http://localhost:8080/swagger-ui.html (when running)
- **Actuator**: http://localhost:8080/actuator

---

## 9. Getting Help

| Resource | Contact |
|----------|---------|
| Team Slack | #sgm-dev |
| Tech Lead | John Doe (@johndoe) |
| Architecture | Jane Smith (@janesmith) |
| On-call | PagerDuty rotation |

---

**Happy Coding!** 🚀
