package com.SocialPairly_Workflow_Manager.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Returns the site that started Stripe Checkout, so success/cancel go back to the
 * same origin: {@code https://www.socialpairly.com} when payment began there, or
 * {@code http://localhost:<port>} when it began on the local UI.
 *
 * <p>The value is read from the checkout request. No frontend URL is configured for
 * this path. Headers the browser sends are trusted only when the host is allowlisted.
 *
 * <p>Order: {@code Origin}, {@code Referer}, {@code X-Forwarded-Host}, then a public
 * {@code Host}. Loopback {@code Host} is ignored because the Vite proxy rewrites it
 * to the backend address; local checkout still works from {@code Origin}/{@code Referer}.
 */
public final class CheckoutReturnUrl {

    private CheckoutReturnUrl() {
    }

    /** Allowlisted origin of the current checkout request, or {@code null}. */
    public static String fromCurrentRequest(String allowedHosts) {
        String requestOrigin = EmailLinkOrigin.fromCurrentRequest(allowedHosts);
        if (requestOrigin != null) {
            return stripTrailingSlashes(requestOrigin);
        }
        String publicHostOrigin = originFromPublicHost(allowedHosts);
        if (publicHostOrigin != null) {
            return stripTrailingSlashes(publicHostOrigin);
        }
        return null;
    }

    /**
     * Public {@code Host} / {@code X-Forwarded-Host} origin. Loopback hosts return
     * {@code null} so a rewritten Vite proxy Host cannot become the Stripe return site.
     */
    static String originFromPublicHost(String allowedHosts) {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return null;
        }
        String forwardedHost = firstHeaderValue(request.getHeader("X-Forwarded-Host"));
        String hostHeader = forwardedHost != null ? forwardedHost : request.getHeader("Host");
        if (hostHeader == null || hostHeader.isBlank()) {
            return null;
        }
        String proto = firstHeaderValue(request.getHeader("X-Forwarded-Proto"));
        if (proto == null || proto.isBlank()) {
            proto = request.getScheme();
        }
        if (proto == null || proto.isBlank()) {
            proto = "https";
        }
        String normalized = EmailLinkOrigin.normalize(proto + "://" + hostHeader.trim(), allowedHosts);
        if (normalized == null || EmailLinkOrigin.isLoopback(normalized)) {
            return null;
        }
        return normalized;
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            try {
                return servlet.getRequest();
            } catch (RuntimeException ex) {
                return null;
            }
        }
        return null;
    }

    private static String firstHeaderValue(String header) {
        if (header == null) {
            return null;
        }
        String first = header.split(",")[0].trim();
        return first.isEmpty() ? null : first;
    }

    static String stripTrailingSlashes(String url) {
        String u = url == null ? "" : url.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }
}
