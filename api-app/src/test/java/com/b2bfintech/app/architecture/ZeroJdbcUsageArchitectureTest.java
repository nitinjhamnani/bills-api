package com.b2bfintech.app.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Enforces the 100% pure Spring Data JPA architecture standard across {@code bills-api}:
 * zero {@code JdbcTemplate}, {@code NamedParameterJdbcTemplate}, {@code JdbcClient},
 * {@code java.sql.*}, {@code EntityManager}, or {@code nativeQuery = true} usage.
 */
class ZeroJdbcUsageArchitectureTest {

    private static final List<String> FORBIDDEN_TOKENS = List.of(
            "org.springframework.jdbc",
            "JdbcTemplate",
            "NamedParameterJdbcTemplate",
            "JdbcClient",
            "java.sql.",
            "jakarta.persistence.EntityManager",
            "nativeQuery = true",
            "nativeQuery=true");

    @Test
    void codebaseContainsZeroJdbcSqlEntityManagerOrNativeQueryUsage() throws IOException {
        Path root = locateReactorRoot();
        List<String> violations = new ArrayList<>();

        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.toString().contains("/target/"))
                    .filter(p -> !p.getFileName().toString().equals("ZeroJdbcUsageArchitectureTest.java"))
                    .forEach(file -> checkFile(root, file, violations));
        }

        assertTrue(violations.isEmpty(),
                () -> "Forbidden JDBC/SQL/EntityManager/nativeQuery tokens found:\n" + String.join("\n", violations));
    }

    private static void checkFile(Path root, Path file, List<String> violations) {
        try {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                String trimmed = line.trim();
                if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                    continue;
                }
                for (String token : FORBIDDEN_TOKENS) {
                    if (line.contains(token)) {
                        violations.add(root.relativize(file) + ":" + (i + 1) + " contains '" + token + "'");
                    }
                }
                String compact = line.replace(" ", "");
                if (compact.matches("(?i).*set[a-z0-9_]+\\.(operatorParams|inputParamJson|fetchSnapshotJson)=.*")) {
                    violations.add(root.relativize(file) + ":" + (i + 1)
                            + " contains JPQL bulk update on jsonb column (bypasses @ColumnTransformer in Hibernate 6; use @DynamicUpdate entity save instead)");
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed reading " + file, ex);
        }
    }

    private static Path locateReactorRoot() {
        Path current = Paths.get("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("pom.xml"))
                    && Files.isDirectory(current.resolve("api-app"))
                    && Files.isDirectory(current.resolve("billing-core"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate bills-api reactor root");
    }
}
