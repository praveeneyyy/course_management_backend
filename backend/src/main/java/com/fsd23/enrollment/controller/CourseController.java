package com.fsd23.enrollment.controller;

import com.fsd23.enrollment.model.Course;
import com.fsd23.enrollment.repository.CourseRepository;
import com.fsd23.enrollment.repository.EnrollmentRepository;
import io.jsonwebtoken.Claims;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;

    public CourseController(CourseRepository courseRepository, EnrollmentRepository enrollmentRepository) {
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
    }

    private Map<String, Long> counts() {
        return enrollmentRepository.totalsByCourse().stream().collect(java.util.stream.Collectors.toMap(
                EnrollmentRepository.Total::id, EnrollmentRepository.Total::total));
    }

    @GetMapping
    public ResponseEntity<?> getAllCourses() {
        var totals = counts();
        List<Map<String, Object>> courses = courseRepository.findAllByOrderByStartDateAsc().stream()
                .map(c -> Map.<String, Object>of(
                        "id", c.getId(),
                        "title", c.getTitle(),
                        "description", c.getDescription(),
                        "startDate", c.getStartDate().toString(),
                        "instructorId", c.getInstructorId(),
                        "instructorName", c.getInstructorName(),
                        "subject", c.getInstructorId().startsWith("catalog:") ? c.getInstructorName() : "General",
                        "enrolledCount", totals.getOrDefault(c.getId(), 0L)
                ))
                .toList();
        return ResponseEntity.ok(Map.of("courses", courses));
    }

    @GetMapping("/instructor")
    public ResponseEntity<?> getInstructorCourses(Authentication auth) {
        String instructorId = auth.getName();
        var totals = counts();
        List<Map<String, Object>> courses = courseRepository.findByInstructorIdOrderByCreatedAtDesc(instructorId).stream()
                .map(c -> Map.<String, Object>of(
                        "id", c.getId(),
                        "title", c.getTitle(),
                        "description", c.getDescription(),
                        "startDate", c.getStartDate().toString(),
                        "instructorId", c.getInstructorId(),
                        "enrolledCount", totals.getOrDefault(c.getId(), 0L)
                ))
                .toList();
        return ResponseEntity.ok(Map.of("courses", courses));
    }

    @PostMapping
    public ResponseEntity<?> createCourse(@RequestBody Map<String, String> body, Authentication auth) {
        String title = body.get("title");
        String description = body.get("description");
        String startDateStr = body.get("startDate");

        if (title == null || title.isBlank() || title.length() > 120 ||
                description == null || description.isBlank() || description.length() > 2000 || startDateStr == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Title, description, and startDate are required."));
        }

        Instant startDate;
        try {
            startDate = Instant.parse(startDateStr);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid startDate format. Provide an ISO-8601 date."));
        }

        Claims claims = (Claims) auth.getCredentials();
        String instructorId = auth.getName();
        String instructorName = claims.get("name", String.class);

        Course course = new Course(title.trim(), description.trim(), startDate, instructorId, instructorName);
        course = courseRepository.save(course);

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("course", course));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<?> reviseDescription(@PathVariable String id, @RequestBody Map<String, String> body, Authentication auth) {
        // Coordinate writes with course removal on the single Render instance.
        synchronized (courseRepository) {
            Course course = courseRepository.findById(id).orElse(null);
            if (course == null) return ResponseEntity.status(404).body(Map.of("error", "Course not found."));
            if (!course.getInstructorId().equals(auth.getName())) {
                return ResponseEntity.status(403).body(Map.of("error", "Access denied."));
            }
            String description = body.get("description");
            if (description == null || description.isBlank() || description.length() > 2000) {
                return ResponseEntity.badRequest().body(Map.of("error", "Enter a description up to 2,000 characters."));
            }
            course.setDescription(description.trim());
            return ResponseEntity.ok(Map.of("course", courseRepository.save(course)));
        }
    }

    @GetMapping("/{id}/enrollments")
    public ResponseEntity<?> getCourseEnrollments(@PathVariable String id, Authentication auth) {
        var courseOpt = courseRepository.findById(id);
        if (courseOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Course not found."));
        }
        Course course = courseOpt.get();
        if (!course.getInstructorId().equals(auth.getName())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Access denied. You can only view enrollments for your own courses."));
        }

        var students = enrollmentRepository.findByCourseIdOrderByEnrolledAtDesc(id).stream()
                .map(e -> Map.of(
                        "enrollmentId", e.getId(),
                        "studentId", e.getStudentId(),
                        "name", e.getStudentName(),
                        "email", e.getStudentEmail(),
                        "status", e.getStatus(),
                        "enrolledAt", e.getEnrolledAt().toString()
                ))
                .toList();

        return ResponseEntity.ok(Map.of("courseId", course.getId(), "courseTitle", course.getTitle(), "students", students));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteCourse(@PathVariable String id, Authentication auth) {
        // Coordinate writes with course removal on the single Render instance.
        synchronized (courseRepository) {
            var courseOpt = courseRepository.findById(id);
            if (courseOpt.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Course not found."));
            }
            if (!courseOpt.get().getInstructorId().equals(auth.getName())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Access denied."));
            }
            if (enrollmentRepository.countByCourseId(id) > 0) {
                return ResponseEntity.status(409).body(Map.of("error", "Courses with enrollments cannot be deleted."));
            }
            courseRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "Course deleted successfully."));
        }
    }
}
