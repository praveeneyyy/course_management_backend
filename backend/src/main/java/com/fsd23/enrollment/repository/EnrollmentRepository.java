package com.fsd23.enrollment.repository;

import com.fsd23.enrollment.model.Enrollment;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface EnrollmentRepository extends MongoRepository<Enrollment, String> {
    boolean existsByStudentIdAndCourseId(String studentId, String courseId);
    Optional<Enrollment> findByStudentIdAndCourseId(String studentId, String courseId);
    List<Enrollment> findByStudentIdOrderByEnrolledAtDesc(String studentId);
    List<Enrollment> findByCourseIdOrderByEnrolledAtDesc(String courseId);
    record Total(String id, long total) {}

    @org.springframework.data.mongodb.repository.Aggregation(pipeline = {
        "{ '$group': { '_id': '$courseId', 'total': { '$sum': 1 } } }"
    })
    List<Total> totalsByCourse();

    long countByCourseId(String courseId);
}
