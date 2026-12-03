package com.SocialPairly_Workflow_Manager.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.Locale;

/**
 * Works out which site (scheme://host[:port]) a member is using, so emails link back to the same
 * place: the local UI when the action came from localhost, the IP when it came from the IP and the
 * domain when it came from the domain.
 *
 * <p>The value comes from request headers the client controls, so it is only accepted when its host is on
 * the allowlist ({@code app.email.allowed-hosts}). Anything else is ignored and callers fall back to the
 * configured base URL. Headers are read in this order: {@code Origin}, {@code Referer},
 * {@code X-Forwarded-Host} (+ {@code X-Forwarded-Proto}, set by nginx). {@code Host} is deliberately not
 * used: the Vite dev proxy rewrites it to the backend address.
 */
public final class EmailLinkOrigin {

    /** nginx server_name entries plus local development. Subdomains need a leading dot. */
    public static final String DEFAULT_ALLOWED_HOSTS =
            "localhost,127.0.0.1,socialpairly.com,.socialpairly.com,3.151.77.90,3.151.77.90.nip.io";

    /** Origin captured on the submitting thread so {@code @Async} email methods can use it. */
    private static final ThreadLocal<String> PROPAGATED = new ThreadLocal<>();

    private EmailLinkOrigin() {
    }

    /** Allowlisted origin of the request bound to the current thread, or {@code null}. */
    public static String fromCurrentRequest(String allowedHosts) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            try {
                return fromRequest(servlet.getRequest(), allowedHosts);
            } catch (RuntimeException ex) {
                // A recycled or inaccessible request must never break sending mail.
                return null;
            }
        }
        return null;
    }

    public static String fromRequest(HttpServletRequest request, String allowedHosts) {
        if (request == null) {
            return null;
        }
        String origin = normalize(request.getHeader("Origin"), allowedHosts);
        if (origin != null) {
            return origin;
        }
        origin = normalize(request.getHeader("Referer"), allowedHosts);
        if (origin != null) {
            return origin;
        }
        String forwardedHost = firstValue(request.getHeader("X-Forwarded-Host"));
        if (forwardedHost != null) {
            String proto = firstValue(request.getHeader("X-Forwarded-Proto"));
            if (proto == null) {
                proto = request.getScheme();
            }
            return normalize(proto + "://" + forwardedHost, allowedHosts);
        }
        return null;
    }

    /**
     * Reduces a URL to {@code scheme://host[:port]} and returns it only when it is http(s), carries no
     * credentials and its host is allowlisted. Returns {@code null} otherwise.
     */
    public static String normalize(String candidate, String allowedHosts) {
        if (candidate == null || candidate.isBlank() || "null".equalsIgnoreCase(candidate.trim())) {
            return null;
        }
        try {
            URI uri = new URI(candidate.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost();
            if ((!scheme.equals("http") && !scheme.equals("https")) || host == null || uri.getUserInfo() != null) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (!isAllowed(host, allowedHosts)) {
                return null;
            }
            int port = uri.getPort();
            return scheme + "://" + host + (port > 0 ? ":" + port : "");
        } catch (Exception ex) {
            return null;
        }
    }

    public static boolean isLoopback(String origin) {
        if (origin == null) {
            return false;
        }
        String o = origin.toLowerCase(Locale.ROOT);
        return o.contains("://localhost") || o.contains("://127.0.0.1") || o.contains("://[::1]")
                || o.contains("://0.0.0.0");
    }

    static boolean isAllowed(String host, String allowedHosts) {
        String list = allowedHosts == null || allowedHosts.isBlank() ? DEFAULT_ALLOWED_HOSTS : allowedHosts;
        for (String entry : list.split(",")) {
            String allowed = entry.trim().toLowerCase(Locale.ROOT);
            if (allowed.isEmpty()) {
                continue;
            }
            if (allowed.startsWith(".")) {
                if (host.endsWith(allowed)) {
                    return true;
                }
            } else if (host.equals(allowed)) {
                return true;
            }
        }
        return false;
    }

    private static String firstValue(String header) {
        if (header == null) {
            return null;
        }
        String first = header.split(",")[0].trim();
        return first.isEmpty() ? null : first;
    }

    /** Origin handed to the current (async) thread by {@link #runWith}, or {@code null}. */
    public static String propagated() {
        return PROPAGATED.get();
    }

    /** Runs the task with the given origin visible through {@link #propagated()}, then clears it. */
    public static void runWith(String origin, Runnable task) {
        String previous = PROPAGATED.get();
        if (origin == null) {
            PROPAGATED.remove();
        } else {
            PROPAGATED.set(origin);
        }
        try {
            task.run();
        } finally {
            if (previous == null) {
                PROPAGATED.remove();
            } else {
                PROPAGATED.set(previous);
            }
        }
    }
}
