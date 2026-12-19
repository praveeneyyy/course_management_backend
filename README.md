# Course Enrollment API

[**Open the Vercel app**](https://coursemanagementsystem-opal.vercel.app) · [**Render API**](https://course-management-system-gils.onrender.com) · [Health](https://course-management-system-gils.onrender.com/api/health)

Students manage enrollment and instructors manage their own courses and rosters. Public registration creates STUDENT accounts only; instructors must be provisioned by an authenticated ADMIN. [Frontend source](https://github.com/praveeneyyy/course_management_system)


- **Backend:** Java 17, Spring Boot 3.4.1, Spring Security (JWT), Spring Data MongoDB
- **Database:** MongoDB (`users`, `courses`, `enrollments` collections)

## User Roles & Permissions
| Capability | `STUDENT` | `INSTRUCTOR` |
| :--- | :---: | :---: |
| Public signup | ✅ | ❌ |
| Sign in | ✅ | ✅ |
| View Available Courses | ✅ | ✅ |
| Enroll in Courses (before `startDate`) | ✅ | ❌ |
| View Own Enrollment Status | ✅ | ❌ |
| Create & Delete Courses (with `startDate`) | ❌ | ✅ |
| View Enrolled Students per Course | ❌ | ✅ |

**Deadline** — HTTP 400 at or after the start instant.

**Admin provisioning:** `POST /api/auth/instructors` requires an ADMIN token; the public register route does not grant elevated roles.

## API Endpoints
- `GET /`, `GET /api`, `GET /api/`, `GET /api/health` — Public service status; these do not verify a MongoDB query
- `POST /api/auth/register` — Create a student account
- `POST /api/auth/instructors` — Create an instructor as an authenticated admin
- `POST /api/auth/login` — Authenticate and receive JWT
- `GET /api/auth/me` — Get authenticated user
- `GET /api/courses` — List all courses (JWT required)
- `GET /api/courses/instructor` — List instructor's courses (`INSTRUCTOR`)
- `POST /api/courses` — Create course with `startDate` (`INSTRUCTOR`)
- `PATCH /api/courses/:id` — Update a course (`INSTRUCTOR`, owner only)
- `GET /api/courses/:id/flashcard` — Get the course flashcard (JWT required)
- `GET /api/courses/:id/enrollments` — View enrolled students (`INSTRUCTOR`)
- `DELETE /api/courses/:id` — Delete course (`INSTRUCTOR`)
- `POST /api/enrollments` — Enroll in course (`STUDENT`)
- `GET /api/enrollments/my` — View student's enrollments (`STUDENT`)
- `DELETE /api/enrollments/:courseId` — Unenroll before `startDate` (`STUDENT`)

## Run locally

Use Java 17, Maven and MongoDB. Set JWT_SECRET before startup (for example, `export JWT_SECRET=$(openssl rand -hex 32)`). Export MONGODB_URI, JWT_SECRET (at least 32 random bytes) and CORS_ORIGIN in your shell. See backend/.env.example for the variable names. Keep credentials out of Git.

```sh
cd backend
mvn spring-boot:run
```

Check http://localhost:8080/api/health. Import the collection and environment from qa into Postman for local testing.

### Role-aware evaluator walkthrough

Run against a disposable database, not the deployed student catalog. Seed an ADMIN fixture directly in that test database, then log in as ADMIN and use its bearer token on `POST /api/auth/instructors`. Log in separately as the provisioned INSTRUCTOR; use that token to create a future course, list instructor courses, and read that course's roster. Register and sign in as a STUDENT; use the student token to enroll and view or cancel its own enrollment before the course starts. Refresh the owner's roster to verify enrollment. Run `backend/verify.py` through the API verification workflow for the automated version, including negative checks.

ADMIN is a provisioning role, not a substitute for INSTRUCTOR or STUDENT during endpoint checks. A signed-in account with the wrong role gets HTTP 403, as does an instructor attempting to edit or read another instructor's roster. The API documents routes here and ships a Postman collection; it does not expose Swagger UI in production.

## Render

Use main with root directory `backend`, build command `bash render-build.sh` and start command `.jdk/bin/java -Xmx256m -XX:ActiveProcessorCount=2 -jar target/course-enrollment-backend-1.0.0.jar`. Set the production database, JWT secret and frontend origin in Render.

## Course updates

`PATCH /api/courses/{id}` accepts `{"description":"Updated details"}` from the owning instructor. Courses with enrollments cannot be removed. Enrollment and withdrawal close at the UTC start instant. The in-process lock assumes a single API instance.

## Spring 2027 catalog

The first startup imports 29 course documents from backend/src/main/resources/catalog-2027.json. Stable CW27 identifiers and a catalog_imports marker allow safe restarts. Set CATALOG_IMPORT_ENABLED=false before startup to skip the import. The API reads MongoDB for both instructor-created and imported courses. Imported courses belong to subject teams, not individual login accounts. They start every two days at 10:00 IST from January 18 to March 15, 2027. Deadlines are fixed.

## Study cards

`GET /api/courses/{id}/flashcard` requires a signed-in user. The 29 catalog questions and answers are inserted into `course_flashcards` by course ID. Existing answers survive restarts. A course without an authored card uses its title and current description as a review prompt.

## Instructor access

Public registration creates students only. To set up the first admin, the database owner must verify the intended account holder and change the role of that specific student record in the application’s MongoDB `users` collection to `ADMIN` by its unique ID. Sign out and back in, then use **Add instructor** on the admin dashboard. Share initial credentials privately. Existing instructors can still sign in.
