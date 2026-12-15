# Collections and Relations (the project's "ER diagram")

The **Course Enrollment Management System (FSD-23)** stores everything in **3 collections** in the `course_enrollment` MongoDB database. This page shows each collection's fields, what is **denormalized** for fast reads, and how collections **refer** to each other. It is the MongoDB version of an ER diagram.

| Collection | Purpose | Key Indexes | What it holds |
| :--- | :--- | :--- | :--- |
| `users` | Accounts & roles | `email` (`UNIQUE`) | `STUDENT` and `INSTRUCTOR` accounts |
| `courses` | Course catalog & deadlines | `instructorId`, `startDate` | Courses created by instructors with `startDate` |
| `enrollments` | Student–Course junction | `(studentId, courseId)` (`UNIQUE`) | Enrollment records, status (`ENROLLED`), and timestamps |

---

## Why each collection exists

Each collection answers one question the application must answer. If you removed it, something would break or become impossible.

| Collection | Why it exists (its job) | Without it | Written when | Read when |
| :--- | :--- | :--- | :--- | :--- |
| `users` | Knows **who** can log in, their BCrypt `passwordHash`, and their **role** (`STUDENT` or `INSTRUCTOR`). | No authentication, no role-based access control. | `POST /api/auth/register` | `POST /api/auth/login`, `GET /api/auth/me` |
| `courses` | Stores course details and the critical **`startDate` enrollment deadline**. | No courses to browse or enforce deadlines against. | `POST /api/courses`, `DELETE /api/courses/:id` | `GET /api/courses`, `GET /api/courses/instructor`, `POST /api/enrollments` |
| `enrollments` | Links students to courses and enforces **one enrollment per student per course** via a unique compound index. | Students could not enroll or view status; instructors could not view enrolled students. | `POST /api/enrollments`, `DELETE /api/enrollments/:courseId` | `GET /api/enrollments/my`, `GET /api/courses/:id/enrollments` |

---

## The diagram

**How to read it**

- A **box** is a collection (`USERS`, `COURSES`, `ENROLLMENTS`).
- A **dashed line** means **reference**: a field holds the `id` of a document in another collection.
- The symbols at the line ends are the counts: `||` exactly one, `o{` zero or more.
- `PK` = primary key (`_id`), `FK` = holds a reference, `UK` = unique index.

<details open>
<summary><b>Mermaid source</b> (paste into <a href="https://mermaid.live">mermaid.live</a>)</summary>

```mermaid
erDiagram
    USERS ||..o{ COURSES : "1:M creates (INSTRUCTOR)"
    USERS ||..o{ ENROLLMENTS : "1:M enrolls (STUDENT)"
    COURSES ||..o{ ENROLLMENTS : "1:M has"

    USERS {
        string id PK
        string name
        string email UK "stored lowercase"
        string passwordHash "BCrypt, never returned"
        string role "STUDENT | INSTRUCTOR"
        date createdAt
    }

    COURSES {
        string id PK
        string title
        string description
        date startDate "enrollment deadline (UTC)"
        string instructorId FK "users.id"
        string instructorName "denormalized"
        date createdAt
    }

    ENROLLMENTS {
        string id PK
        string studentId FK "users.id"
        string studentName "denormalized"
        string studentEmail "denormalized"
        string courseId FK "courses.id"
        string courseTitle "denormalized"
        string instructorName "denormalized"
        date courseStartDate "denormalized"
        string status "ENROLLED"
        date enrolledAt
    }
```

</details>

---

## Every relation, one row each

| # | Relation | Type | Field | Kind | Count |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `users` → `courses` (creator) | **1:M** | `courses.instructorId` + `instructorName` | **extended reference** | Each course has 1 instructor; an instructor creates 0..many courses |
| 2 | `users` → `enrollments` (student) | **1:M** | `enrollments.studentId` + `studentName` + `studentEmail` | **extended reference** | Each enrollment belongs to 1 student; a student has 0..many enrollments |
| 3 | `courses` → `enrollments` | **1:M** | `enrollments.courseId` + `courseTitle` + `courseStartDate` | **extended reference** | Each enrollment is for 1 course; a course has 0..many enrollments |
| 4 | `users` ↔ `courses` | **M:M** | `enrollments` (`UNIQUE(studentId, courseId)`) | **junction collection** | A student enrolls in many courses; a course has many students |

---

## Embed or reference: why each choice

| Data | Choice | Why |
| :--- | :--- | :--- |
| `enrollments` | **separate collection** | A popular course can have hundreds of students, and both students (`/api/enrollments/my`) and instructors (`/api/courses/:id/enrollments`) query enrollments independently. |
| `instructorName`, `courseTitle`, `studentName` | **extended reference (denormalized)** | Dashboards display course lists and student rosters in a single query without needing `$lookup` joins on every request. |
| `(studentId, courseId)` | **compound unique index** | Guarantees at the database level that a student cannot enroll in the same course twice, even under concurrent requests. |

---

## Check the relations yourself

Open `mongosh` and run `use course_enrollment`:

**1. Follow a reference with `$lookup`** (courses with their instructor's email):
```js
db.courses.aggregate([
  { $lookup: { from: "users", localField: "instructorId", foreignField: "_id", as: "instructor" } },
  { $project: { _id: 0, title: 1, startDate: 1, instructorEmail: { $first: "$instructor.email" } } }
])
```

**2. Count enrollments per course:**
```js
db.courses.aggregate([
  { $lookup: { from: "enrollments", localField: "_id", foreignField: "courseId", as: "enrolled" } },
  { $project: { _id: 0, title: 1, enrolledCount: { $size: "$enrolled" } } },
  { $sort: { enrolledCount: -1 } }
])
```

**3. Integrity check (no broken `courseId` references):**
```js
db.enrollments.aggregate([
  { $lookup: { from: "courses", localField: "courseId", foreignField: "_id", as: "c" } },
  { $match: { c: { $size: 0 } } },
  { $count: "brokenCourseLinks" }
])
```
