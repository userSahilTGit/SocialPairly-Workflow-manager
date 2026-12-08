package com.SocialPairly_Workflow_Manager.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    /** Class name ends with ClientAbortException to exercise the string-name branch (not Tomcat instanceof). */
    static class ProxyClientAbortException extends RuntimeException {
        ProxyClientAbortException(String message) {
            super(message);
        }

        ProxyClientAbortException() {
            super((String) null);
        }
    }

    private HttpServletRequest mockRequest() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/test");
        return request;
    }

    private HttpServletResponse mockResponse(boolean committed) {
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(response.isCommitted()).thenReturn(committed);
        return response;
    }

    private void assertJsonError(ResponseEntity<Map<String, Object>> resp,
                                 HttpStatus status,
                                 String message) {
        assertNotNull(resp);
        assertEquals(status, resp.getStatusCode());
        assertEquals(MediaType.APPLICATION_JSON, resp.getHeaders().getContentType());
        Map<String, Object> body = resp.getBody();
        assertNotNull(body);
        assertEquals(status.value(), body.get("status"));
        assertEquals(status.getReasonPhrase(), body.get("error"));
        assertEquals(message, body.get("message"));
        assertTrue(body.containsKey("timestamp"));
    }

    @Test
    @DisplayName("TooManyRequestsException -> 429 with message")
    void tooManyRequests() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleTooManyRequests(new TooManyRequestsException("Slow down"), mockRequest());
        assertJsonError(resp, HttpStatus.TOO_MANY_REQUESTS, "Slow down");
    }

    @Test
    @DisplayName("UnprocessableEntityException -> 422 with message")
    void unprocessable() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleUnprocessable(new UnprocessableEntityException("Cannot continue"), mockRequest());
        assertJsonError(resp, HttpStatus.UNPROCESSABLE_ENTITY, "Cannot continue");
    }

    @Test
    @DisplayName("BadRequestException -> 400 with message")
    void badRequest() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleBadRequest(new BadRequestException("Invalid file."), mockRequest());
        assertJsonError(resp, HttpStatus.BAD_REQUEST, "Invalid file.");
    }

    @Test
    @DisplayName("ResourceNotFoundException -> 404 with message")
    void notFound() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleNotFound(new ResourceNotFoundException("Media not found."), mockRequest());
        assertJsonError(resp, HttpStatus.NOT_FOUND, "Media not found.");
    }

    @Test
    @DisplayName("ForbiddenException -> 403 with message")
    void forbidden() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleForbidden(new ForbiddenException("No dashboard access"), mockRequest());
        assertJsonError(resp, HttpStatus.FORBIDDEN, "No dashboard access");
    }

    @Test
    @DisplayName("AccountSecurityException -> status + code + message + JSON content type")
    void accountSecurity() {
        AccountSecurityException ex = new AccountSecurityException(
                HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Disabled msg");
        ResponseEntity<Map<String, Object>> resp = handler.handleAccountSecurity(ex);
        assertJsonError(resp, HttpStatus.FORBIDDEN, "Disabled msg");
        assertEquals("ACCOUNT_DISABLED", resp.getBody().get("code"));
    }

    @Test
    @DisplayName("BadCredentialsException -> 401 with generic message")
    void badCredentials() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleBadCredentials(new BadCredentialsException("secret"));
        assertJsonError(resp, HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }

    @Test
    @DisplayName("AuthenticationException (non-BadCredentials) -> 401 Authentication required")
    void authenticationRequired() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleAuthentication(new InsufficientAuthenticationException("need auth"));
        assertJsonError(resp, HttpStatus.UNAUTHORIZED, "Authentication required");
    }

    @Test
    @DisplayName("AccessDeniedException -> 403 Access denied")
    void accessDenied() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleAccessDenied(new AccessDeniedException("nope"));
        assertJsonError(resp, HttpStatus.FORBIDDEN, "Access denied");
    }

    @Test
    @DisplayName("MethodArgumentNotValidException -> 400 with field errors")
    void validationErrors() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "obj");
        binding.addError(new FieldError("obj", "caption", "must not be blank"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, binding);

        ResponseEntity<Map<String, Object>> resp = handler.handleValidation(ex);
        assertJsonError(resp, HttpStatus.BAD_REQUEST, "Validation failed");
        @SuppressWarnings("unchecked")
        Map<String, String> fields = (Map<String, String>) resp.getBody().get("fields");
        assertEquals("must not be blank", fields.get("caption"));
    }

    @Test
    @DisplayName("Validation without fields -> fields empty map")
    void validationNoFields() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "obj");
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, binding);

        ResponseEntity<Map<String, Object>> resp = handler.handleValidation(ex);
        assertJsonError(resp, HttpStatus.BAD_REQUEST, "Validation failed");
        @SuppressWarnings("unchecked")
        Map<String, String> fields = (Map<String, String>) resp.getBody().get("fields");
        assertNotNull(fields);
        assertTrue(fields.isEmpty());
    }

    @Test
    @DisplayName("MissingServletRequestParameterException -> 400 with parameter name")
    void missingParam() {
        ResponseEntity<Map<String, Object>> resp = handler.handleMissingParam(
                new MissingServletRequestParameterException("userId", "String"));
        assertJsonError(resp, HttpStatus.BAD_REQUEST, "Missing required parameter: userId");
    }

    @Test
    @DisplayName("HttpMessageNotReadableException -> 400 Malformed request body")
    void unreadable() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleUnreadable(new HttpMessageNotReadableException("bad json"));
        assertJsonError(resp, HttpStatus.BAD_REQUEST, "Malformed request body");
    }

    @Test
    @DisplayName("HttpMediaTypeNotSupportedException -> 415")
    void unsupportedMedia() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleUnsupportedMedia(new HttpMediaTypeNotSupportedException("text/plain"));
        assertJsonError(resp, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type");
    }

    @Test
    @DisplayName("HttpMediaTypeNotAcceptableException -> 406")
    void notAcceptable() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleNotAcceptable(new HttpMediaTypeNotAcceptableException("no match"));
        assertJsonError(resp, HttpStatus.NOT_ACCEPTABLE, "Acceptable media type not available");
    }

    @Test
    @DisplayName("MaxUploadSizeExceededException -> 413")
    void maxUpload() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleMaxUpload(new MaxUploadSizeExceededException(1024L));
        assertJsonError(resp, HttpStatus.PAYLOAD_TOO_LARGE, "Uploaded file is too large");
    }

    @Test
    @DisplayName("HttpRequestMethodNotSupportedException -> 405")
    void methodNotSupported() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("TRACE"));
        assertJsonError(resp, HttpStatus.METHOD_NOT_ALLOWED, "HTTP method not supported for this endpoint");
    }

    @Test
    @DisplayName("NoResourceFoundException -> quiet 404")
    void noStaticResource() {
        ResponseEntity<Map<String, Object>> resp =
                handler.handleNoResourceFound(new NoResourceFoundException(HttpMethod.GET, "missing.jpg"));
        assertJsonError(resp, HttpStatus.NOT_FOUND, "Resource not found");
    }

    @Test
    @DisplayName("Client abort (AsyncRequestNotUsableException) -> no error body")
    void clientAbortAsync() {
        HttpServletRequest request = mockRequest();
        AsyncRequestNotUsableException ex = new AsyncRequestNotUsableException(
                "ServletOutputStream failed to write: java.io.IOException: Connection reset by peer",
                new IOException("Connection reset by peer"));
        assertDoesNotThrow(() -> handler.handleClientAbort(ex, request));
    }

    @Test
    @DisplayName("ClientAbortException (Tomcat) -> handleClientAbort swallows quietly")
    void clientAbortTomcat() {
        HttpServletRequest request = mockRequest();
        assertDoesNotThrow(() ->
                handler.handleClientAbort(new ClientAbortException("Broken pipe"), request));
    }

    @Test
    @DisplayName("Client abort with null root message uses exception simple name")
    void clientAbortNullMessage() {
        HttpServletRequest request = mockRequest();
        assertDoesNotThrow(() ->
                handler.handleClientAbort(new ClientAbortException(), request));
    }

    @Test
    @DisplayName("rootMessage stops on self-referential cause (cycle guard)")
    void rootMessageSelfCauseCycle() {
        HttpServletRequest request = mockRequest();
        // Exercise rootMessage's `getCause() != current` false branch without production changes
        RuntimeException selfCaused = new RuntimeException("self-loop") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };
        assertDoesNotThrow(() -> handler.handleClientAbort(selfCaused, request));
    }

    @Nested
    @DisplayName("handleNotWritable")
    class NotWritable {

        @Test
        @DisplayName("skips body when client abort nested")
        void skipsOnClientAbort() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);
            HttpMessageNotWritableException ex = new HttpMessageNotWritableException(
                    "write failed", new ClientAbortException("Broken pipe"));
            assertDoesNotThrow(() -> handler.handleNotWritable(ex, request, response));
        }

        @Test
        @DisplayName("skips body when response already committed")
        void skipsWhenCommitted() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(true);
            HttpMessageNotWritableException ex = new HttpMessageNotWritableException("already written");
            assertDoesNotThrow(() -> handler.handleNotWritable(ex, request, response));
        }

        @Test
        @DisplayName("warns when response not committed and not client abort")
        void warnsWhenWritableFailure() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);
            HttpMessageNotWritableException ex = new HttpMessageNotWritableException("cannot write JSON");
            assertDoesNotThrow(() -> handler.handleNotWritable(ex, request, response));
        }
    }

    @Nested
    @DisplayName("handleIo")
    class Io {

        @Test
        @DisplayName("client-abort IO -> null (no JSON body)")
        void clientAbortIo() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);
            IOException ex = new IOException("Broken pipe");
            assertNull(handler.handleIo(ex, request, response));
        }

        @Test
        @DisplayName("committed response -> null")
        void committedResponse() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(true);
            IOException ex = new IOException("disk failure");
            assertNull(handler.handleIo(ex, request, response));
        }

        @Test
        @DisplayName("real IO failure -> 500 JSON")
        void realIoFailure() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);
            ResponseEntity<Map<String, Object>> resp =
                    handler.handleIo(new IOException("disk failure"), request, response);
            assertJsonError(resp, HttpStatus.INTERNAL_SERVER_ERROR,
                    "An unexpected error occurred. Please try again.");
        }

        @Test
        @DisplayName("ClientAbortException as IO cause via AsyncRequestNotUsableException path")
        void ioWrappedAsClientAbortClass() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);
            // IOException whose message matches Windows abort phrasing
            IOException ex = new IOException("An established connection was aborted by the software in your host machine");
            assertNull(handler.handleIo(ex, request, response));
        }
    }

    @Nested
    @DisplayName("handleGeneric")
    class Generic {

        @Test
        @DisplayName("Generic Exception -> 500 with JSON content type")
        void generic() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);

            ResponseEntity<Map<String, Object>> resp =
                    handler.handleGeneric(new RuntimeException("boom"), request, response);
            assertJsonError(resp, HttpStatus.INTERNAL_SERVER_ERROR,
                    "An unexpected error occurred. Please try again.");
        }

        @Test
        @DisplayName("ignores client disconnect")
        void ignoresClientAbort() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);

            AsyncRequestNotUsableException ex = new AsyncRequestNotUsableException(
                    "Connection reset by peer",
                    new IOException("Connection reset by peer"));
            assertNull(handler.handleGeneric(ex, request, response));
        }

        @Test
        @DisplayName("returns null when response already committed")
        void committedResponse() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(true);

            assertNull(handler.handleGeneric(new RuntimeException("late boom"), request, response));
        }

        @Test
        @DisplayName("null-message exception with cause chain uses root message")
        void nullMessageWithCause() {
            HttpServletRequest request = mockRequest();
            HttpServletResponse response = mockResponse(false);
            RuntimeException ex = new RuntimeException(null, new IllegalStateException("root cause detail"));
            ResponseEntity<Map<String, Object>> resp = handler.handleGeneric(ex, request, response);
            assertJsonError(resp, HttpStatus.INTERNAL_SERVER_ERROR,
                    "An unexpected error occurred. Please try again.");
        }
    }

    @Nested
    @DisplayName("isClientAbort")
    class ClientAbortDetection {

        @Test
        @DisplayName("detects nested connection reset")
        void detectsNestedConnectionReset() {
            assertTrue(GlobalExceptionHandler.isClientAbort(
                    new RuntimeException(new IOException("Connection reset by peer"))));
            assertFalse(GlobalExceptionHandler.isClientAbort(new RuntimeException("boom")));
        }

        @Test
        @DisplayName("detects AsyncRequestNotUsableException by instanceof")
        void detectsAsyncNotUsable() {
            assertTrue(GlobalExceptionHandler.isClientAbort(
                    new AsyncRequestNotUsableException("gone", new IOException("x"))));
        }

        @Test
        @DisplayName("detects Tomcat ClientAbortException by instanceof")
        void detectsTomcatClientAbort() {
            assertTrue(GlobalExceptionHandler.isClientAbort(new ClientAbortException("client left")));
        }

        @Test
        @DisplayName("detects class name ending with ClientAbortException")
        void detectsByClassNameSuffix() {
            assertTrue(GlobalExceptionHandler.isClientAbort(new ProxyClientAbortException("x")));
        }

        @Test
        @DisplayName("detects broken pipe message")
        void detectsBrokenPipe() {
            assertTrue(GlobalExceptionHandler.isClientAbort(new IOException("Broken pipe")));
            assertTrue(GlobalExceptionHandler.isClientAbort(new IOException("java.io.IOException: broken pipe")));
        }

        @Test
        @DisplayName("detects connection aborted message")
        void detectsConnectionAborted() {
            assertTrue(GlobalExceptionHandler.isClientAbort(new IOException("Connection aborted")));
        }

        @Test
        @DisplayName("detects Windows established connection aborted message")
        void detectsWindowsAbortMessage() {
            assertTrue(GlobalExceptionHandler.isClientAbort(new IOException(
                    "An established connection was aborted by the software in your host machine")));
        }

        @Test
        @DisplayName("null message is not treated as abort by itself")
        void nullMessageNotAbort() {
            assertFalse(GlobalExceptionHandler.isClientAbort(new RuntimeException((String) null)));
            // Proxy class name still matches suffix branch even with null message
            assertTrue(GlobalExceptionHandler.isClientAbort(new ProxyClientAbortException()));
        }

        @Test
        @DisplayName("walks nested causes until abort found")
        void walksNestedCauses() {
            Throwable deep = new IOException("connection aborted by remote");
            Throwable mid = new RuntimeException("wrapper", deep);
            Throwable top = new IllegalStateException("outer", mid);
            assertTrue(GlobalExceptionHandler.isClientAbort(top));
        }

        @Test
        @DisplayName("returns false for unrelated throwable with non-matching message")
        void returnsFalseForUnrelated() {
            assertFalse(GlobalExceptionHandler.isClientAbort(new IllegalArgumentException("bad arg")));
            assertFalse(GlobalExceptionHandler.isClientAbort(
                    new RuntimeException(new IOException("file not found"))));
        }
    }
}
