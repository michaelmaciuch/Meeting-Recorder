package bbbbot.db;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flyway ersetzt "${name}" in Migrationen durch Platzhalter und bricht beim
 * Start ab, wenn keiner konfiguriert ist (so geschehen in 1.7.4 mit V38).
 * Die Tests legen das Schema per Hibernate an und merken das sonst nicht.
 */
class MigrationPlaceholderTest {

    @Test
    void keineMigrationEnthaeltFlywayPlatzhalter() throws IOException {
        Path dir = Path.of("src/main/resources/db/migration");
        List<String> offenders;
        try (Stream<Path> files = Files.list(dir)) {
            offenders = files
                    .filter(p -> p.toString().endsWith(".sql"))
                    .filter(p -> {
                        try {
                            return Files.readString(p, StandardCharsets.UTF_8).contains("${");
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    })
                    .map(p -> p.getFileName().toString())
                    .toList();
        }
        assertThat(offenders)
                .as("Migrationen mit ${...} - Dollarzeichen abtrennen, z.B. '$' || '{NAME}'")
                .isEmpty();
    }
}
