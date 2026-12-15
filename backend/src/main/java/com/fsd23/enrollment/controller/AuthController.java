package com.fsd23.enrollment.controller;

import com.fsd23.enrollment.model.Role;
import com.fsd23.enrollment.model.User;
import com.fsd23.enrollment.repository.UserRepository;
import com.fsd23.enrollment.security.JwtService;
import io.jsonwebtoken.Claims;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody Map<String, String> body) {
        if (body.containsKey("role") && !"STUDENT".equalsIgnoreCase(body.get("role"))) {
            return ResponseEntity.badRequest().body(Map.of("error", "Only students can register publicly."));
        }
        return createAccount(body, Role.STUDENT);
    }

    @PostMapping("/instructors")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> addInstructor(@RequestBody Map<String, String> body, Authentication auth) {
        if (userRepository.findById(auth.getName()).filter(user -> user.getRole() == Role.ADMIN).isEmpty()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin access required."));
        }
        return createAccount(body, Role.INSTRUCTOR);
    }

    private ResponseEntity<?> createAccount(Map<String, String> body, Role role) {
        String name = body.get("name");
        String email = body.get("email");
        String password = body.get("password");

        if (name == null || email == null || password == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Name, email, and password are required."));
        }
        if (name.isBlank() || name.trim().length() > 100 || email.length() > 254
                || !email.trim().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Enter a name and valid email address."));
        }
        if (password.isBlank() || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            return ResponseEntity.badRequest().body(Map.of("error", "Use a nonblank password up to 72 bytes."));
        }
        if (password.length() < 6) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password must be at least 6 characters."));
        }

        String normalizedEmail = email.trim().toLowerCase(java.util.Locale.ROOT);
        if (userRepository.existsByEmail(normalizedEmail)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "Email is already registered."));
        }

        User user = new User(name.trim(), normalizedEmail, passwordEncoder.encode(password), role);
        user = userRepository.save(user);
        if (role == Role.INSTRUCTOR) {
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("user", Map.of(
                    "id", user.getId(), "name", user.getName(), "email", user.getEmail(), "role", role.name())));
        }

        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getName(), user.getRole().name());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "user", Map.of("id", user.getId(), "name", user.getName(), "email", user.getEmail(), "role", user.getRole().name()),
                "token", token
        ));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> body) {
        String email = body.get("email");
        String password = body.get("password");

        if (email == null || password == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Email and password are required."));
        }

        var userOpt = userRepository.findByEmail(email.trim().toLowerCase(java.util.Locale.ROOT));
        if (userOpt.isEmpty() || !passwordEncoder.matches(password, userOpt.get().getPasswordHash())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid email or password."));
        }

        User user = userOpt.get();
        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getName(), user.getRole().name());
        return ResponseEntity.ok(Map.of(
                "user", Map.of("id", user.getId(), "name", user.getName(), "email", user.getEmail(), "role", user.getRole().name()),
                "token", token
        ));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication auth) {
        Claims claims = (Claims) auth.getCredentials();
        return ResponseEntity.ok(Map.of(
                "user", Map.of(
                        "id", claims.getSubject(),
                        "name", claims.get("name", String.class),
                        "email", claims.get("email", String.class),
                        "role", claims.get("role", String.class)
                )
        ));
    }
}
