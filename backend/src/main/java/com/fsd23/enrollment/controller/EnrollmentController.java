package com.fsd23.enrollment.controller;

import com.fsd23.enrollment.model.Course;
import com.fsd23.enrollment.model.Enrollment;
import com.fsd23.enrollment.repository.CourseRepository;
import com.fsd23.enrollment.repository.EnrollmentRepository;
import io.jsonwebtoken.Claims;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/enrollments")
public class EnrollmentController {

    private final EnrollmentRepository enrollmentRepository;
    private final CourseRepository courseRepository;

    public EnrollmentController(EnrollmentRepository enrollmentRepository, CourseRepository courseRepository) {
        this.enrollmentRepository = enrollmentRepository;
        this.courseRepository = courseRepository;
    }

    @PostMapping
    public ResponseEntity<?> enroll(@RequestBody Map<String, String> body, Authentication auth) {
        // Coordinate writes with course removal on the single Render instance.
        synchronized (courseRepository) {
            String courseId = body.get("courseId");
            if (courseId == null || courseId.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("error", "courseId is required."));
            }

            var courseOpt = courseRepository.findById(courseId);
            if (courseOpt.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Course not found."));
            }

            Course course = courseOpt.get();

            // Critical Business Rule: Enrollment must not be allowed after the course start date.
            if (!Instant.now().isBefore(course.getStartDate())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Enrollment rejected: Course start date has already passed."));
            }

            String studentId = auth.getName();
            if (enrollmentRepository.existsByStudentIdAndCourseId(studentId, courseId)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "You are already enrolled in this course."));
            }

            Claims claims = (Claims) auth.getCredentials();
            Enrollment enrollment = new Enrollment();
            enrollment.setStudentId(studentId);
            enrollment.setStudentName(claims.get("name", String.class));
            enrollment.setStudentEmail(claims.get("email", String.class));
            enrollment.setCourseId(course.getId());
            enrollment.setCourseTitle(course.getTitle());
            enrollment.setInstructorName(course.getInstructorName());
            enrollment.setCourseStartDate(course.getStartDate());

            if (!Instant.now().isBefore(course.getStartDate())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Enrollment has closed."));
            }
            enrollment = enrollmentRepository.save(enrollment);
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("enrollment", enrollment));
        }
    }

    @GetMapping("/my")
    public ResponseEntity<?> getMyEnrollments(Authentication auth) {
        var enrollments = enrollmentRepository.findByStudentIdOrderByEnrolledAtDesc(auth.getName()).stream()
                .map(e -> Map.of(
                        "id", e.getId(),
                        "courseId", e.getCourseId(),
                        "courseTitle", e.getCourseTitle(),
                        "instructorName", e.getInstructorName(),
                        "startDate", e.getCourseStartDate().toString(),
                        "status", e.getStatus(),
                        "enrolledAt", e.getEnrolledAt().toString()
                ))
                .toList();
        return ResponseEntity.ok(Map.of("enrollments", enrollments));
    }

    @DeleteMapping("/{courseId}")
    public ResponseEntity<?> unenroll(@PathVariable String courseId, Authentication auth) {
        var courseOpt = courseRepository.findById(courseId);
        if (courseOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Course not found."));
        }
        if (!Instant.now().isBefore(courseOpt.get().getStartDate())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Cannot unenroll after the course start date."));
        }
        var enrollmentOpt = enrollmentRepository.findByStudentIdAndCourseId(auth.getName(), courseId);
        if (enrollmentOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Enrollment not found."));
        }
        enrollmentRepository.delete(enrollmentOpt.get());
        return ResponseEntity.ok(Map.of("message", "Unenrolled successfully."));
    }
}
