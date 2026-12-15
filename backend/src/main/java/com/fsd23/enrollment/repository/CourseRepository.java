package com.fsd23.enrollment.repository;

import com.fsd23.enrollment.model.Course;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;

public interface CourseRepository extends MongoRepository<Course, String> {
    List<Course> findAllByOrderByStartDateAsc();
    List<Course> findByInstructorIdOrderByCreatedAtDesc(String instructorId);
}
