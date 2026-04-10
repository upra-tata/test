# Feature Specification: Social Graph Mapping (SGM)

**Feature Branch**: `001-social-graph-mapping`  
**Created**: 2026-04-10  
**Status**: Draft  
**Input**: Requirement Specification: Social Graph Mapping (SGM) for Non-Affiliate Users

## Clarifications

### Session 2026-04-10

- **Q**: What data type should uidx be?  
  **A**: UUID (128-bit) - clarified that user identifier should be UUID format, not int64 as originally documented in requirements
- **Q**: What is the expected total user base size for backfill?  
  **A**: 10 million users - typical scale for established e-commerce platform; at 1000 users/minute this requires ~7 days of processing
- **Q**: Should users have one global sharing_key or multiple platform-specific keys?  
  **A**: One global sharing_key per user (Option A) - Single key works across all platforms; platform_type tracks where key was generated, not separate keys per platform
- **Q**: What cache strategy should meet the sub-10ms latency requirement?  
  **A**: Distributed cache only (Option C) - Redis/Memcached layer for key retrieval; no client session caching to ensure consistency across devices
- **Q**: How should the backfill handle interruption and resumption?  
  **A**: Checkpoint-based resumption with idempotency (recommended) - Records progress checkpoints periodically, skips already-processed users on resume leveraging FR-003 idempotency

## User Scenarios & Testing *(mandatory)*

### User Story 1 - New User Registration with Sharing Key (Priority: P1)

When a new user registers on the platform, the system automatically generates a unique sharing key for them. This key enables the user to share products, posts, and profiles with proper attribution tracking.

**Why this priority**: This is the core onboarding flow that establishes the foundation for all social sharing attribution. Without this, non-affiliate users cannot participate in the social graph.

**Independent Test**: Can be tested by registering a new test user account and verifying that a sharing_key is automatically created and associated with the user's uidx.

**Acceptance Scenarios**:

1. **Given** a new user completes registration, **When** the Account Service triggers the key generation, **Then** a unique opaque sharing_key is created and stored in the registry with a 1:1 mapping to the user's uidx
2. **Given** the same user registers again (retry scenario), **When** the key generation is triggered, **Then** the system returns the existing sharing_key instead of creating a duplicate (idempotency)

---

### User Story 2 - Existing User Backfill (Priority: P1)

All existing users in the Myntra ecosystem who don't have sharing keys need to be backfilled with keys through a one-time batch process.

**Why this priority**: This ensures all existing users can participate in social sharing attribution immediately after deployment, maintaining consistency across the user base.

**Independent Test**: Can be tested by running the backfill process on a subset of existing users and verifying that each receives a unique sharing_key stored in the registry.

**Acceptance Scenarios**:

1. **Given** a batch of existing users without sharing keys, **When** the backfill process runs, **Then** each user receives a unique, immutable sharing_key mapped to their uidx
2. **Given** a user already has a sharing_key, **When** the backfill process encounters them, **Then** their existing key is preserved and no new key is generated

---

### User Story 3 - Client-Side Key Retrieval for Sharing (Priority: P1)

When a logged-in user opens a share sheet (on PDP, UGC post, Profile, or Collection), the client application retrieves their sharing_key and appends it to the share link's utm_campaign parameter for attribution tracking.

**Why this priority**: This is the primary user-facing functionality that enables social graph tracking. The retrieval must be fast to avoid UX delays when sharing.

**Independent Test**: Can be tested by simulating a user opening a share sheet and verifying that the sharing_key is retrieved from cache/registry and appended to the share link within acceptable latency.

**Acceptance Scenarios**:

1. **Given** a logged-in user opens the share sheet on any supported surface (PDP, UGC, Profile, Collection), **When** the client requests the sharing_key, **Then** the key is retrieved in under 10ms and available for link generation
2. **Given** the sharing_key registry is temporarily unavailable, **When** the client attempts to retrieve the key, **Then** the system falls back to standard share links without the key, allowing sharing to proceed without breaking the UX

---

### User Story 4 - Multi-Platform Support (Priority: P2)

The sharing key system supports multiple platform variants (APP, WEB, M-SITE) through a platform_type discriminator, enabling future extensibility without structural changes.

**Why this priority**: This ensures the architecture can scale to support different platform-specific tracking needs without database migrations or service redesign.

**Independent Test**: Can be tested by creating sharing keys for the same user across different platform types and verifying each maintains independent tracking.

**Acceptance Scenarios**:

1. **Given** a user accesses the platform via the mobile app, **When** their sharing_key is generated, **Then** it is stored with platform_type = APP indicating where it originated
2. **Given** the same user later shares content via web, **When** they use the share functionality, **Then** the same global sharing_key is used for consistent cross-platform attribution

---

### Edge Cases

- What happens when two concurrent requests try to generate a key for the same uidx simultaneously?
- How does the system handle UUID collision scenarios (extremely rare but theoretically possible)?
- What occurs when the sharing_key registry storage is at capacity?
- How does the client behave if the sharing_key contains special characters that need URL encoding?
- What happens if the Account Service sends a key generation trigger for a non-existent uidx?
- How does the system handle retrieval requests during a database failover or maintenance window?
- How does the backfill process recover and resume if interrupted by deployment, failure, or maintenance after several days of processing?

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: System MUST generate a unique, opaque, URL-safe sharing_key for every non-affiliate user (uidx)
- **FR-002**: System MUST maintain a 1:1 immutable mapping between uidx (UUID) and sharing_key
- **FR-003**: System MUST support idempotent key generation - repeat calls for the same uidx return the existing key
- **FR-004**: System MUST provide a backfill mechanism with checkpoint-based resumption to generate keys for all existing users without sharing_keys; must record progress periodically and support resumption from last checkpoint without reprocessing completed users
- **FR-005**: System MUST integrate with the Account Service to trigger real-time key generation upon new user registration
- **FR-006**: System MUST expose an interface for clients to retrieve the sharing_key for the logged-in uidx
- **FR-007**: System MUST support a platform_type discriminator (APP, WEB, M-SITE) to track where the key was originally generated, while maintaining one global sharing_key per user across all platforms
- **FR-008**: System MUST ensure sharing_key format prevents uidx enumeration or scraping (e.g., Base62 encoding)

### Non-Functional Requirements

- **NFR-001**: sharing_key assignments MUST be immutable - once assigned, keys cannot be changed or reassigned
- **NFR-002**: Key retrieval latency MUST be sub-10ms via distributed cache (Redis/Memcached); no client session caching to ensure cross-device consistency
- **NFR-003**: All user identifiers MUST be stored as UUID (128-bit)
- **NFR-004**: System MUST implement fail-safe behavior - if registry is unavailable, sharing proceeds without the key
- **NFR-005**: sharing_key format MUST be opaque and URL-safe for embedding in utm_campaign parameters

### Key Entities *(include if feature involves data)*

- **sharing_key_registry**: Central registry storing the 1:1 mapping between uidx and sharing_key. Core attributes: uidx (primary key), sharing_key (unique index), platform_type (where key was generated), created_at. Note: One sharing_key per user works across all platforms.
- **registry_metadata**: Tracks additional metadata about sharing_key usage. Core attributes: sharing_key (primary key), is_active, last_fetched_at, version.
- **uidx**: User identifier (UUID) - the internal unique identifier for users across the Myntra ecosystem.
- **sharing_key**: Opaque, URL-safe string (e.g., Base62 encoded) that serves as the external identifier for social attribution.
- **platform_type**: Discriminator indicating the platform variant (APP, WEB, M-SITE) for extensibility.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Key retrieval completes in under 10 milliseconds for 95% of requests
- **SC-002**: 100% of new users receive a sharing_key within 1 second of account creation
- **SC-003**: Backfill process successfully generates keys for 100% of existing users (~10 million) at a rate of at least 1000 users per minute, completing within 7 days
- **SC-004**: Zero sharing functionality degradation when registry is temporarily unavailable (fail-safe works 100% of the time)
- **SC-005**: No duplicate sharing_keys exist in the system (100% uniqueness guarantee)
- **SC-006**: All shared links include the sharing_key in utm_campaign for users who have keys

## Assumptions

- The Account Service can reliably trigger key generation events for new user registrations
- The Myntra ecosystem uses UUID as the standard user identifier format
- Client applications retrieve sharing_key from distributed cache on each share sheet open (no client-side session caching to maintain consistency across devices)
- The sharing_key will be appended to utm_campaign parameter specifically for organic share links
- Total user base is approximately 10 million users; backfill must complete within 7 days at 1000 users/minute processing rate
- The system will not need to support reassignment or migration of sharing_keys between users
- URL-safe encoding (Base62) provides sufficient opacity to prevent enumeration attacks
