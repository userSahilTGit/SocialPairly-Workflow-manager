package com.SocialPairly_Workflow_Manager.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CheckoutReturnUrlTest {

    private static final String ALLOWED = EmailLinkOrigin.DEFAULT_ALLOWED_HOSTS;

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void httpsPublicOriginReturnsToTheSameDeployedSite() {
        bind("https://www.socialpairly.com", null, null, null);
        assertEquals("https://www.socialpairly.com", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void httpPublicOriginReturnsToTheSameHttpSite() {
        bind("http://www.socialpairly.com", null, null, null);
        assertEquals("http://www.socialpairly.com", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void localOriginReturnsToTheSameLocalUiPort() {
        bind("http://localhost:3002", null, null, null);
        assertEquals("http://localhost:3002", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void loopbackIpOriginReturnsToTheSameLocalUi() {
        bind("http://127.0.0.1:3002", null, null, null);
        assertEquals("http://127.0.0.1:3002", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void ipOriginReturnsToTheIpSite() {
        bind("http://3.151.77.90", null, null, null);
        assertEquals("http://3.151.77.90", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void refererIsUsedWhenOriginIsMissing() {
        bind(null, "https://www.socialpairly.com/subscriptions", null, null);
        assertEquals("https://www.socialpairly.com", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void localRefererIsUsedWhenOriginIsMissing() {
        bind(null, "http://localhost:3002/subscriptions", null, null);
        assertEquals("http://localhost:3002", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void forwardedHostIsUsedWhenOriginAndRefererAreMissing() {
        bind(null, null, "www.socialpairly.com", "https");
        assertEquals("https://www.socialpairly.com", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void publicHostHeaderIsUsedWhenProxyHeadersAreMissing() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setScheme("https");
        request.addHeader("Host", "www.socialpairly.com");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertEquals("https://www.socialpairly.com", CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void loopbackHostHeaderIsIgnoredSoViteProxyDoesNotBecomeTheReturnSite() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setScheme("http");
        request.addHeader("Host", "localhost:9010");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertNull(CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
        assertNull(CheckoutReturnUrl.originFromPublicHost(ALLOWED));
    }

    @Test
    void missingRequestReturnsNull() {
        assertNull(CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    @Test
    void untrustedOriginReturnsNull() {
        bind("https://evil.example.com", null, null, null);
        assertNull(CheckoutReturnUrl.fromCurrentRequest(ALLOWED));
    }

    private static void bind(String origin, String referer, String forwardedHost, String forwardedProto) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        if (referer != null) {
            request.addHeader("Referer", referer);
        }
        if (forwardedHost != null) {
            request.addHeader("X-Forwarded-Host", forwardedHost);
            request.addHeader("X-Forwarded-Proto", forwardedProto);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
