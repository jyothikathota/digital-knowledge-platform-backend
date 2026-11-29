# Digital Knowledge Platform & Content Access Management System
**Project ID:** PS029  
**Academic Review:** Review-1  
**Architecture:** Service-Oriented Architecture (SOA) / Microservices  

---

## 1. Problem Statement
Educational institutions and modern digital repositories handle thousands of learning resources across varied departments and academic levels. Traditional monolithic platforms suffer from single points of failure, tight coupling between authentication, content delivery, and usage tracking, and inflexible permission policies. Students and faculty require secure, role-governed, fast, and scalable access to books, papers, and media with precise activity tracking.

## 2. Objectives
1. **Modular Separation**: Decouple Identity, Resource Catalog, Permission Control, and Telemetry into discrete, independently deployable microservices.
2. **Centralized Discovery & Routing**: Employ Netflix Eureka for dynamic service registration and Spring Cloud Gateway for unified client entry, reverse proxying, and route aggregation.
3. **Stateless Security**: Enforce token-based authentication using JSON Web Tokens (JWT) and BCrypt salted password hashing.
4. **Reliable Inter-Service Communication**: Facilitate synchronous REST-based communication between Access Service and Content Service to validate content availability for access requests and grants, and when checking access without an existing permission record.
5. **Auditing & Telemetry**: Maintain detailed reading activity, sessions, and duration in Usage Service.

---

## 3. Technology Stack
- **Programming Language:** Java 21 (configured Maven compiler baseline)
- **Framework:** Spring Boot 3.4.3
- **Microservices Orchestration:** Spring Cloud 2024.0.0 (Eureka Discovery Server, Spring Cloud Gateway)
- **Security & Authorization:** Spring Security, JSON Web Token (JJWT 0.12.6), BCrypt
- **Database:** Separate in-memory H2 databases by default (Spring Data JPA / Hibernate); PostgreSQL is not the current default
- **Inter-Service Communication:** Spring REST Client
- **Build & Dependency Tool:** Apache Maven (Maven Wrapper `mvnw`)
- **API Testing:** Postman / REST Client / cURL

---

## 4. Microservices & Port Allocation

| # | Service Name | Port | Description | Database |
|---|--------------|------|-------------|----------|
| 1 | **Eureka Server** (`discovery-server`) | `8761` | Dynamic service registration and discovery registry | None (In-memory registry) |
| 2 | **API Gateway** (`api-gateway`) | `8000` | Single entry point, routing requests to services | None |
| 3 | **Auth Service** (`auth-service`) | `8081` | User registration, login, BCrypt hashing, JWT generation | H2 in-memory (`dkp_auth`) |
| 4 | **Content Service** (`content-service`) | `8082` | Digital resource management, search, cataloging | H2 in-memory (`dkp_content`) |
| 5 | **Access Service** (`access-service`) | `8083` | Permission requests, grants, approval, revocation, access checks | H2 in-memory (`dkp_access`) |
| 6 | **Usage Service** (`usage-service`) | `8084` | Reading activity, history logging and telemetry | H2 in-memory (`dkp_usage`) |
| 7 | **Frontend Client** (`frontend`) | `5173` | React 19 + Vite Web Application | Local Storage (JWT / Session) |

Each backend service uses its own in-memory H2 database by default. Data is not durable across service restarts. PostgreSQL is not the current runtime default; Access and Usage support database connection environment overrides, while Auth and Content are configured directly for H2.

---

## 5. System Architecture & Project Flow

```
                                +-------------------+
                                |    Client/Browser |  Port: 5173 (Vite)
                                |  (React Web UI)   |
                                +---------+---------+
                                          |
                                    HTTP Requests
                                          |
                                          v
                                +-------------------+
                                |    API Gateway    |  Port: 8000
                                |  (Spring Cloud)   |
                                +----+----+----+----+
                                     |    |    |
        +----------------------------+    |    +---------------------------+
        |                                 |                                |
        v                                 v                                v
+---------------+                 +---------------+                +---------------+
| Auth Service  | Port: 8081      |Content Service| Port: 8082     | Usage Service | Port: 8084
| (Users & JWT) |                 |  (Resources)  |                | (Read History)|
+---------------+                 +-------^-------+                +---------------+
                                          |
                                    REST Client
                                  (Verify Content)
                                          |
                                  +-------+-------+
                                  | Access Service| Port: 8083
                                  | (Permissions) |
                                  +---------------+

               All microservices dynamically register with:
                        +----------------------+
                        |   Discovery Server   | Port: 8761
                        |   (Netflix Eureka)   |
                        +----------------------+
```

### End-to-End Execution Flow:
1. **User Registration & Login**: Client calls `/api/auth/register` and `/api/auth/login`. Auth Service validates credentials using BCrypt and issues a signed JWT.
2. **Resource Ingestion**: Content Managers or Admins post learning material to `/api/content`.
3. **Access Authorization**: Access Service checks an existing permission record directly. It calls Content Service to verify the resource for access requests and direct grants, and when an access check has no existing permission record. A found permission record is evaluated without a Content Service lookup.
4. **Telemetry & Reading History**: Usage Service records submitted reading/activity events, action types and duration via `/api/usage/record`. It does not independently verify that the user has an active access permission; recording telemetry should not be treated as authorization to access the resource.

---

## 6. Logical Database Schema

The following is the logical database-per-service schema. It does not mean the current runtime uses PostgreSQL: all four services default to separate in-memory H2 databases, and their data is lost when the service restarts. Access and Usage accept database environment overrides; Auth and Content currently use H2 directly in their application configuration.

### 1. `users` (`dkp_auth`)
- `id` (BIGSERIAL PRIMARY KEY)
- `name` (VARCHAR(100) NOT NULL)
- `email` (VARCHAR(150) UNIQUE NOT NULL)
- `password` (VARCHAR(255) NOT NULL - BCrypt hashed)
- `role` (VARCHAR(50) NOT NULL - `STUDENT`, `INSTRUCTOR`, `ADMIN`)

### 2. `contents` (`dkp_content`)
- `id` (BIGSERIAL PRIMARY KEY)
- `title` (VARCHAR(200) NOT NULL)
- `author` (VARCHAR(100) NOT NULL)
- `content_type` (VARCHAR(50) NOT NULL - e.g., `BOOK`, `ARTICLE`, `VIDEO`)
- `category` (VARCHAR(100) NOT NULL)
- `description` (TEXT)
- `resource_url` (VARCHAR(500) NOT NULL)

### 3. `access_permissions` (`dkp_access`)
- `id` (BIGSERIAL PRIMARY KEY)
- `user_id` (BIGINT NOT NULL)
- `content_id` (BIGINT NOT NULL)
- `access_type` (VARCHAR(50) NOT NULL - e.g., `READ`, `DOWNLOAD`)
- `start_date` (TIMESTAMP NOT NULL)
- `end_date` (TIMESTAMP)
- `status` (VARCHAR(20) NOT NULL - `ACTIVE`, `EXPIRED`, `REVOKED`)

### 4. `reading_history` (`dkp_usage`)
- `id` (BIGSERIAL PRIMARY KEY)
- `user_id` (BIGINT NOT NULL)
- `content_id` (BIGINT NOT NULL)
- `action` (VARCHAR(50) NOT NULL - `READ`, `DOWNLOAD`)
- `started_at` (TIMESTAMP NOT NULL)
- `last_accessed` (TIMESTAMP NOT NULL)
- `duration` (INT NOT NULL - in minutes)

---

## 7. API Reference

### Auth Service (`/api/auth`)
- `POST /api/auth/register` : Register a new user (default role: `STUDENT`)
- `POST /api/auth/login` : Authenticate user & return JWT token
- `GET /api/auth/validate` : Validate the JWT in the `Authorization: Bearer <token>` request header
- `POST /api/auth/forgot-password` : Start a password-reset request (response does not reveal whether the email is registered)
- `POST /api/auth/reset-password` : Reset the password using a valid reset token
- `GET /api/auth/profile/{userId}` : Retrieve user profile
- `PUT /api/auth/profile/{userId}` : Update user profile name
- `GET /api/auth/users` : List all users (Admin view)
- `PUT /api/auth/users/{userId}/role` : Update user role (`STUDENT`, `INSTRUCTOR`, `ADMIN`)
- `DELETE /api/auth/users/{userId}` : Delete user account
- `GET /api/auth/stats` : Admin user statistics

### Content Service (`/api/content`)
- `GET /api/content/health` : Public health check
- `POST /api/content` : Create content (Instructor/Admin)
- `GET /api/content` : Retrieve all contents (authenticated)
- `GET /api/content/{id}` : Retrieve content by ID and permission-dependent resource URL (authenticated)
- `PUT /api/content/{id}` : Update content details (Instructor/Admin)
- `DELETE /api/content/{id}` : Delete content (Instructor/Admin)
- `GET /api/content/search?keyword={keyword}` : Search by title, author, or category (authenticated)

### Access Service (`/api/access`)
- `POST /api/access/request` : Request access for the authenticated user's own ID (Student/Instructor/Admin; status: `PENDING`)
- `POST /api/access/grant` : Directly grant access to the target `userId` in the request body (Instructor/Admin)
- `PUT /api/access/approve/{id}` : Approve a pending request (Instructor/Admin)
- `PUT /api/access/reject/{id}` : Reject a pending request (Instructor/Admin)
- `GET /api/access/check/{userId}/{contentId}` : Verify access status for the authenticated user, or another user only for Admin
- `GET /api/access/permission-check/{contentId}` : Check the authenticated user's active permission
- `GET /api/access/user/{userId}` : Retrieve permissions for the authenticated user, or another user only for Admin
- `GET /api/access` : Retrieve all permissions (Admin only)
- `DELETE /api/access/{id}` : Revoke permission (Admin only)
- `GET /api/access/stats` : Access control statistics (Admin only)

### Usage Service (`/api/usage`)
- `POST /api/usage/record` : Record activity against the authenticated user's ID (authenticated; does not verify active access permission)
- `GET /api/usage/history/{userId}` : Retrieve the authenticated user's history; the path ID does not select another user
- `GET /api/usage/stats/{userId}` : Retrieve the authenticated user's analytics; the path ID does not select another user
- `GET /api/usage` : Retrieve all activity logs (Admin only)
- `GET /api/usage/content/{contentId}` : Retrieve resource analytics (Instructor/Admin)
- `GET /api/usage/stats` : Platform-wide telemetry statistics (Admin only)

All protected routes require a valid Bearer JWT. Auth issues tokens; Gateway and the Content, Access and Usage resource servers validate them. These services must use the same `JWT_SECRET`. Configure a stable secret in the invoking PowerShell environment before startup; it must be at least 32 UTF-8 bytes. The startup script does not generate or print a key and aborts if it is missing or too short. It also refuses a coordinated startup when any backend service port is already occupied, rather than mixing existing processes with newly started services. Do not commit the secret.

---

## 8. Quick Start Guide (Windows PowerShell)

### Prerequisites
- **Java 21** (`java -version`); Maven is configured to compile for Java 21.
- **Node.js `^20.19.0` or `>=22.12.0`** (`node --version`)
- **Maven Wrapper** (included in repository as `mvnw.cmd`)

Before starting the platform, install the frontend dependencies:

```powershell
cd frontend
npm ci
cd ..
```

Before startup, provide the shared `JWT_SECRET` through your approved local secret-management method. Do not put the value in this repository or in command output.

### Everyday Startup (Recommended)
To start the entire platform reliably in dependency order:

```powershell
# Open Windows PowerShell in project root:
.\start-platform.ps1 -Wait
```

This automated script performs:
1. Prerequisite verification (Java, Node.js, Maven wrapper).
2. Validates the shared `JWT_SECRET` without displaying it.
3. Checks whether microservice JARs exist or are out of date; builds them automatically if needed.
4. Validates tracked PID identities and aborts before launch if any backend port is occupied; port 5173 may be reused only when its listener is the expected, HTTP-healthy Vite process.
5. Starts **Eureka Discovery Server** on Port **8761** and waits for an HTTP 2xx response.
6. Starts **Auth Service** (8081), **Content Service** (8082), **Access Service** (8083), and **Usage Service** (8084).
7. Registers all microservices with Eureka.
8. Starts **API Gateway** (8000) and checks its unauthenticated Actuator health endpoint; protected Content APIs remain authenticated.
9. Checks and starts **Frontend** (Port 5173), requiring an HTTP 2xx response.
10. Confirms each HTTP health response comes from the expected process listening on that service port; startup fails explicitly and rolls back only verified processes launched by that invocation.
11. With `-Wait`, keeps the script in supervisor mode. Pressing `Ctrl+C` stops the backend services through `stop-platform.ps1`; the frontend is not included by default and may remain running.

### Checking Platform Health at Any Time
In any PowerShell terminal, run:
```powershell
.\status-platform.ps1
```
This prints the real-time listening status, listener identity, tracked process ID, HTTP status code, and latency for every service. Unexpected listeners are shown separately and are never treated as Knowledge Commons processes.
`LISTENING` reports only the TCP socket state; `HTTP_Healthy` is `YES` only for an HTTP 2xx response. A listening port that returns 401 or no HTTP response is not healthy. The command exits with a non-zero status if any component is not HTTP healthy.
The Gateway, Access Service, and Usage Service expose only `/actuator/health` over HTTP; health details are hidden. The Auth and Content checks use their existing public validation/health endpoints.

### Stopping the Platform
```powershell
.\stop-platform.ps1
```
To also stop the frontend:
```powershell
.\stop-platform.ps1 -IncludeFrontend
```
When using `.\start-platform.ps1 -Wait`, press `Ctrl+C` to stop the backend services, then run `.\stop-platform.ps1 -IncludeFrontend` if you also want to stop the frontend.
The stop script verifies executable and command-line identity before stopping any tracked or port-discovered process. Stale or reused PIDs and unrelated listeners are preserved.

### Auth-only restart (review before use)
After reviewing `restart-auth-service.ps1`, run it from the PowerShell session containing the existing `JWT_SECRET` and all six configured demo credential variables:
```powershell
.\restart-auth-service.ps1
```
The helper inherits those values without displaying them and launches a dedicated child process that sets `DEMO_LOGIN_ENABLED=true`; the caller's environment is never changed. It stops only a sole, identity-verified Auth listener on port 8081, then requires verified process ownership, HTTP 200, and an `UP` Auth registration in Eureka before updating PID tracking. It starts Auth with the `dev` profile; the demo-login endpoint remains unavailable in production profiles.

---

## 9. Pre-Configured Demo Accounts (For Review-2 & Hackathon)

Demo accounts are seeded only when Auth Service runs with the `dev` or `test` profile and all six environment variables below are set. Their values determine the actual login email/password; the application does not provide default demo credentials:

| Role | Required environment variables | Intended Dashboard |
|------|-------------------------------|-------------------|
| **Student** | `DEMO_STUDENT_EMAIL`, `DEMO_STUDENT_PASSWORD` | `/dashboard` (Catalog, Reading, Requests) |
| **Instructor** | `DEMO_INSTRUCTOR_EMAIL`, `DEMO_INSTRUCTOR_PASSWORD` | `/instructor/dashboard` (Analytics, Resources) |
| **Admin** | `DEMO_ADMIN_EMAIL`, `DEMO_ADMIN_PASSWORD` | `/admin/dashboard` (User management, Access approvals, System telemetry) |

Role-based Quick Demo Logins are available only in the `dev` and `test` profiles and default to disabled. Set `DEMO_LOGIN_ENABLED=true` to opt in; the endpoint uses the configured demo accounts without sending their passwords to the frontend.

Quick-login buttons on the login page only fill the email and password fields with preset values. They do not create accounts or guarantee that those values match the configured demo credentials.

---

## 10. Web Access URLs

- **Frontend Application:** [http://localhost:5173](http://localhost:5173)
- **API Gateway:** [http://localhost:8000](http://localhost:8000)
- **Eureka Service Registry:** [http://localhost:8761](http://localhost:8761)

---

## 11. Troubleshooting & FAQs

### Problem: "Failed to fetch" on Login or Register
- **Cause**: The API Gateway (`http://localhost:8000`) or Auth Service (`http://localhost:8081`) was not running.
- **Solution**: Run `.\start-platform.ps1 -Wait` in PowerShell. Run `.\status-platform.ps1` to ensure API Gateway (8000) and Auth Service (8081) show `HEALTHY` / `200`.

### Problem: Port already in use (e.g., 8761, 8000, 8081-8084)
- **Solution**: Startup deliberately aborts before launching anything when a backend port is occupied. Inspect `.\status-platform.ps1` and the owning PID first; stop an existing process only after confirming its identity and protecting any in-memory data.

### Problem: Logs and Debugging
- Check individual service logs in the `logs/` directory:
  - `logs/discovery-server.log`
  - `logs/auth-service.log`
  - `logs/content-service.log`
  - `logs/access-service.log`
  - `logs/usage-service.log`
  - `logs/api-gateway.log`
  - `logs/frontend.log`
