# Authentication and identity

Browser authentication uses Spring Security server-side sessions. The session cookie is HttpOnly, SameSite=Lax and Secure when `VERIFIAI_SECURE_COOKIE=true`. The server creates a new session on login and enforces an absolute expiry. Logout invalidates the session and clears its cookie. Deploy the restricted hosted mode behind HTTPS. State-changing browser requests need a Spring CSRF token obtained at `/api/v1/auth/csrf`. The frontend never stores a reusable password or Basic header. [Browser security](../../backend-spring/src/main/java/com/verifiai/security/SecurityConfig.java) · [Auth endpoints](../../backend-spring/src/main/java/com/verifiai/security/AuthApi.java)

```mermaid
sequenceDiagram
    Browser->>Spring: GET /api/v1/auth/csrf
    Browser->>Spring: POST register or login with CSRF header
    Spring->>PostgreSQL: Verify identity or create identity and profile in one transaction
    Spring-->>Browser: New session cookie and public identity fields
    Browser->>Spring: GET /api/v1/auth/me
    Spring-->>Browser: Role, profile ID, onboarding step and expiry
```

Flyway V6 adds a normalized unique username, UUID, role, account status and BCrypt hash for new users. It reserves the existing development and operator usernames. Those rows keep using generated environment credentials, with candidate ownership still attached to the same immutable username. The migration leaves archived recommendation references and candidate IDs intact. Registration always creates the candidate role, and database uniqueness resolves simultaneous registration. [Migration](../../backend-spring/src/main/resources/db/migration/V6__identity_and_onboarding.sql) · [Accounts](../../backend-spring/src/main/java/com/verifiai/security/Accounts.java)

Local scripts can use Basic only for the three configured operators. `VERIFIAI_LOCAL_BASIC=false` disables this separate filter chain, which is mandatory for the hosted demo profile. Catalogue import and evaluation execution require an administrator role. Public registration cannot create an administrator. Email delivery, email verification and password-reset emails are outside this release. [Deployment guide](../operations/deployment-guide.md)
