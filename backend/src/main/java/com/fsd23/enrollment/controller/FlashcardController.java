package com.fsd23.enrollment.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd23.enrollment.repository.CourseRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashSet;
import java.util.Map;

@RestController
public class FlashcardController implements ApplicationRunner {
    public record Card(@Id String code, String question, String answer) {}
    private static final String COLLECTION = "course_flashcards";
    private final CourseRepository courses;
    private final MongoTemplate mongo;
    private final ObjectMapper mapper;

    public FlashcardController(CourseRepository courses, MongoTemplate mongo, ObjectMapper mapper) {
        this.courses = courses;
        this.mongo = mongo;
        this.mapper = mapper;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Card[] cards;
        try (var input = new ClassPathResource("flashcards.json").getInputStream()) {
            cards = mapper.readValue(input, Card[].class);
        }
        var ids = new HashSet<String>();
        var batch = mongo.bulkOps(org.springframework.data.mongodb.core.BulkOperations.BulkMode.UNORDERED, COLLECTION);
        for (Card card : cards) {
            if (!ids.add(card.code()) || card.question().isBlank() || card.answer().isBlank()) {
                throw new IllegalStateException("Invalid flashcard " + card.code());
            }
            batch.upsert(Query.query(Criteria.where("_id").is(card.code())),
                    new Update().setOnInsert("question", card.question()).setOnInsert("answer", card.answer()));
        }
        batch.execute();
        long count = mongo.count(Query.query(Criteria.where("_id").in(ids)), COLLECTION);
        if (count != cards.length) throw new IllegalStateException("Incomplete flashcard import");
        org.slf4j.LoggerFactory.getLogger(getClass()).info("Verified {} course flashcards in MongoDB", count);
    }

    @GetMapping("/api/courses/{id}/flashcard")
    public ResponseEntity<?> flashcard(@PathVariable String id) {
        var course = courses.findById(id).orElse(null);
        if (course == null) return ResponseEntity.status(404).body(Map.of("error", "Course not found."));
        var card = mongo.findById(course.getId(), Card.class, COLLECTION);
        if (card == null) {
            card = new Card(course.getId(), "What will you study in " + course.getTitle() + "?",
                    course.getDescription());
        }
        return ResponseEntity.ok(card);
    }
}
