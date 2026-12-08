package fr.siamois.ui.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class AsyncConfigTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anImportRunsAsThePersonWhoStartedIt() throws Exception {
        Authentication person = new TestingAuthenticationToken("someone", "x");
        SecurityContextHolder.getContext().setAuthentication(person);
        ThreadPoolTaskExecutor executor = new AsyncConfig().importTaskExecutor();
        try {
            Authentication seen = executor.submit(() -> SecurityContextHolder.getContext().getAuthentication())
                    .get(5, TimeUnit.SECONDS);
            assertThat(seen).isSameAs(person);
        } finally {
            executor.shutdown();
        }
    }
}
