package com.SocialPairly_Workflow_Manager.util;

import com.SocialPairly_Workflow_Manager.config.AsyncConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskDecorator;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailLinkOriginTest {

    private static final String ALLOWED = EmailLinkOrigin.DEFAULT_ALLOWED_HOSTS;

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static void bind(MockHttpServletRequest request) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    void acceptsLocalhostIpAndDomainOrigins() {
        assertEquals("http://localhost:3001", EmailLinkOrigin.normalize("http://localhost:3001", ALLOWED));
        assertEquals("http://localhost:3000", EmailLinkOrigin.normalize("http://localhost:3000/some/path?x=1", ALLOWED));
        assertEquals("http://127.0.0.1:3000", EmailLinkOrigin.normalize("http://127.0.0.1:3000", ALLOWED));
        assertEquals("http://3.151.77.90", EmailLinkOrigin.normalize("http://3.151.77.90/", ALLOWED));
        assertEquals("http://3.151.77.90.nip.io", EmailLinkOrigin.normalize("http://3.151.77.90.nip.io", ALLOWED));
        assertEquals("https://www.socialpairly.com", EmailLinkOrigin.normalize("https://WWW.SocialPairly.com/events/4", ALLOWED));
        assertEquals("https://socialpairly.com", EmailLinkOrigin.normalize("https://socialpairly.com", ALLOWED));
        assertEquals("https://staging.socialpairly.com", EmailLinkOrigin.normalize("https://staging.socialpairly.com", ALLOWED));
    }

    @Test
    void rejectsUntrustedOrMalformedValues() {
        assertNull(EmailLinkOrigin.normalize(null, ALLOWED));
        assertNull(EmailLinkOrigin.normalize("", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("   ", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("null", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("https://evil.example.com", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("https://socialpairly.com.evil.example.com", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("https://evilsocialpairly.com", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("https://www.socialpairly.com@evil.example.com", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("https://user:pw@www.socialpairly.com", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("javascript:alert(1)", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("ftp://www.socialpairly.com", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("not a url", ALLOWED));
        assertNull(EmailLinkOrigin.normalize("http://10.0.0.5", ALLOWED));
    }

    @Test
    void customAllowlistAndBlankFallsBackToDefault() {
        assertEquals("https://app.example.org", EmailLinkOrigin.normalize("https://app.example.org", "app.example.org"));
        assertNull(EmailLinkOrigin.normalize("https://www.socialpairly.com", "app.example.org"));
        assertEquals("http://localhost:3000", EmailLinkOrigin.normalize("http://localhost:3000", null));
        assertEquals("http://localhost:3000", EmailLinkOrigin.normalize("http://localhost:3000", "  "));
        assertEquals("https://a.example.org", EmailLinkOrigin.normalize("https://a.example.org", " , .example.org "));
    }

    @Test
    void loopbackDetection() {
        assertTrue(EmailLinkOrigin.isLoopback("http://localhost:3000"));
        assertTrue(EmailLinkOrigin.isLoopback("http://127.0.0.1"));
        assertTrue(EmailLinkOrigin.isLoopback("http://[::1]:3000"));
        assertTrue(EmailLinkOrigin.isLoopback("http://0.0.0.0:3000"));
        assertFalse(EmailLinkOrigin.isLoopback("https://www.socialpairly.com"));
        assertFalse(EmailLinkOrigin.isLoopback(null));
    }

    @Test
    void requestHeadersAreReadInPriorityOrder() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Origin", "http://localhost:3001");
        request.addHeader("Referer", "https://www.socialpairly.com/admin/events");
        request.addHeader("X-Forwarded-Host", "3.151.77.90");
        assertEquals("http://localhost:3001", EmailLinkOrigin.fromRequest(request, ALLOWED));

        // Untrusted Origin is skipped, Referer wins next.
        request = new MockHttpServletRequest();
        request.addHeader("Origin", "https://evil.example.com");
        request.addHeader("Referer", "https://www.socialpairly.com/admin/events?x=1");
        request.addHeader("X-Forwarded-Host", "3.151.77.90");
        assertEquals("https://www.socialpairly.com", EmailLinkOrigin.fromRequest(request, ALLOWED));

        // Only forwarded headers (nginx): first value, proto taken from X-Forwarded-Proto.
        request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Host", "3.151.77.90, internal.local");
        request.addHeader("X-Forwarded-Proto", "http");
        assertEquals("http://3.151.77.90", EmailLinkOrigin.fromRequest(request, ALLOWED));

        // Forwarded host without proto falls back to the request scheme.
        request = new MockHttpServletRequest();
        request.setScheme("https");
        request.addHeader("X-Forwarded-Host", "www.socialpairly.com");
        assertEquals("https://www.socialpairly.com", EmailLinkOrigin.fromRequest(request, ALLOWED));

        // Host header is never trusted on its own (Vite rewrites it to the backend address).
        request = new MockHttpServletRequest();
        request.addHeader("Host", "www.socialpairly.com");
        assertNull(EmailLinkOrigin.fromRequest(request, ALLOWED));

        assertNull(EmailLinkOrigin.fromRequest(null, ALLOWED));
        request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Host", "evil.example.com");
        assertNull(EmailLinkOrigin.fromRequest(request, ALLOWED));
        request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Host", " , ");
        assertNull(EmailLinkOrigin.fromRequest(request, ALLOWED));
    }

    @Test
    void fromCurrentRequestUsesBoundRequestOnly() {
        assertNull(EmailLinkOrigin.fromCurrentRequest(ALLOWED));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Origin", "http://3.151.77.90");
        bind(request);
        assertEquals("http://3.151.77.90", EmailLinkOrigin.fromCurrentRequest(ALLOWED));
    }

    @Test
    void runWithScopesAndRestoresThePropagatedOrigin() {
        assertNull(EmailLinkOrigin.propagated());
        AtomicReference<String> seen = new AtomicReference<>();
        AtomicReference<String> nested = new AtomicReference<>();
        EmailLinkOrigin.runWith("https://www.socialpairly.com", () -> {
            seen.set(EmailLinkOrigin.propagated());
            EmailLinkOrigin.runWith(null, () -> nested.set(EmailLinkOrigin.propagated()));
            assertEquals("https://www.socialpairly.com", EmailLinkOrigin.propagated());
        });
        assertEquals("https://www.socialpairly.com", seen.get());
        assertNull(nested.get());
        assertNull(EmailLinkOrigin.propagated());

        // Cleared even when the task throws.
        try {
            EmailLinkOrigin.runWith("http://localhost:3000", () -> {
                throw new IllegalStateException("boom");
            });
        } catch (IllegalStateException expected) {
            // expected
        }
        assertNull(EmailLinkOrigin.propagated());
    }

    @Test
    void taskDecoratorCarriesTheRequestSiteToAnotherThread() throws Exception {
        TaskDecorator decorator = new AsyncConfig().emailLinkOriginTaskDecorator(ALLOWED);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader("Origin", "http://3.151.77.90");
            bind(request);

            AtomicReference<String> onWorker = new AtomicReference<>("unset");
            Runnable decorated = decorator.decorate(() -> onWorker.set(EmailLinkOrigin.propagated()));
            // The request is gone by the time the async task runs.
            RequestContextHolder.resetRequestAttributes();
            pool.submit(decorated).get(5, TimeUnit.SECONDS);
            assertEquals("http://3.151.77.90", onWorker.get());

            // No request bound at submit time (scheduler) -> nothing propagated, config fallback applies.
            AtomicReference<String> noRequest = new AtomicReference<>("unset");
            pool.submit(decorator.decorate(() -> noRequest.set(EmailLinkOrigin.propagated()))).get(5, TimeUnit.SECONDS);
            assertNull(noRequest.get());

            // Worker thread is clean afterwards.
            AtomicReference<String> after = new AtomicReference<>("unset");
            pool.submit(() -> after.set(EmailLinkOrigin.propagated())).get(5, TimeUnit.SECONDS);
            assertNull(after.get());
        } finally {
            pool.shutdownNow();
        }
    }
}
