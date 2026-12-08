package fr.siamois.infrastructure.database.initializer.seeder;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentSeederTruncationTest {

    @Test
    void aTextTooLongForItsColumnIsCut() {
        assertThat(DocumentSeeder.truncated("abcdef", 4)).isEqualTo("abcd");
        assertThat(DocumentSeeder.truncated("abc", 4)).isEqualTo("abc");
        assertThat(DocumentSeeder.truncated(null, 4)).isNull();
    }
}
