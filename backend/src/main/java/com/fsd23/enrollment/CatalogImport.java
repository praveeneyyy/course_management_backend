package com.fsd23.enrollment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd23.enrollment.model.Course;
import com.fsd23.enrollment.repository.CourseRepository;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.Arrays;
import java.util.stream.Collectors;

@Component
@ConditionalOnProperty(name = "catalog.import.enabled", matchIfMissing = true)
public class CatalogImport implements ApplicationRunner {
    record Item(String code, String subject, String title, String description, Instant start) {}
    record Completed(@Id String id, Instant importedAt) {}
    private final CourseRepository courses;
    private final MongoTemplate mongo;
    private final ObjectMapper mapper;

    public CatalogImport(CourseRepository courses, MongoTemplate mongo, ObjectMapper mapper) {
        this.courses = courses;
        this.mongo = mongo;
        this.mapper = mapper;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        String batch = "catalog-2027";
        if (mongo.findById(batch, Completed.class, "catalog_imports") != null) return;
        Item[] items;
        try (var input = new ClassPathResource(batch + ".json").getInputStream()) {
            items = mapper.readValue(input, Item[].class);
        }
        var ids = Arrays.stream(items).map(Item::code).collect(Collectors.toSet());
        if (ids.size() != 29 || items.length != ids.size()) throw new IllegalStateException("Invalid catalog batch");
        var existing = courses.findAllById(ids).stream().map(Course::getId).collect(Collectors.toSet());
        for (Item item : items) {
            if (existing.contains(item.code())) continue;
            Course course = new Course(item.title(), item.description(), item.start(),
                    "catalog:" + item.subject(), item.subject());
            course.setId(item.code());
            try {
                courses.insert(course);
            } catch (org.springframework.dao.DuplicateKeyException ex) {
                if (!courses.existsById(item.code())) throw ex;
            }
        }
        var stored = courses.findAllById(ids);
        if (stored.size() != ids.size()) throw new IllegalStateException("Incomplete catalog import");
        mongo.save(new Completed(batch, Instant.now()), "catalog_imports");
        LoggerFactory.getLogger(CatalogImport.class).info("Verified {} catalog courses in MongoDB, {} upcoming",
                stored.size(), stored.stream().filter(x -> x.getStartDate().isAfter(Instant.now())).count());
    }
}
