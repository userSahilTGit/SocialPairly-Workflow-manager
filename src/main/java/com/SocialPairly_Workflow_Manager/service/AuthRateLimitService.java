package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-node sliding-window rate limiter for auth endpoints.
 * Multi-instance deployments should replace this with Redis.
 */
@Service
public class AuthRateLimitService {

    public static final String ACTION_LOGIN = "login";
    public static final String ACTION_REGISTER = "register";
    public static final String ACTION_FORGOT_SEND = "forgot-send";
    public static final String ACTION_FORGOT_VERIFY = "forgot-verify";
    public static final String ACTION_VERIFY_EMAIL = "verify-email";
    public static final String ACTION_RESEND_VERIFICATION = "resend-verification";
    public static final String ACTION_DELETE_SEND_OTP = "delete-send-otp";
    public static final String ACTION_DELETE_VERIFY = "delete-verify";
    public static final String ACTION_PASSWORD_CHANGE_SEND_OTP = "password-change-send-otp";
    public static final String ACTION_PASSWORD_CHANGE_VERIFY_OTP = "password-change-verify-otp";
    public static final String ACTION_PHONE_CHANGE_SEND_OTP = "phone-change-send-otp";
    public static final String ACTION_PHONE_CHANGE_VERIFY = "phone-change-verify";
    public static final String ACTION_PHONE_VERIFY_SEND = "phone-verify-send";
    public static final String ACTION_PHONE_VERIFY_CHECK = "phone-verify-check";

    @Value("${app.rate-limit.password-change-send-otp-max:5}")
    private int passwordChangeSendOtpMax = 5;

    private final long windowMs;
    private final Map<String, Integer> limits;
    private final Map<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public AuthRateLimitService(
            @Value("${app.rate-limit.window-ms:900000}") long windowMs,
            @Value("${app.rate-limit.login-max:10}") int loginMax,
            @Value("${app.rate-limit.forgot-send-max:5}") int forgotSendMax,
            @Value("${app.rate-limit.forgot-verify-max:10}") int forgotVerifyMax,
            @Value("${app.rate-limit.verify-email-max:10}") int verifyEmailMax,
            @Value("${app.rate-limit.resend-verification-max:5}") int resendMax,
            @Value("${app.rate-limit.register-max:5}") int registerMax,
            @Value("${app.rate-limit.delete-send-otp-max:5}") int deleteSendOtpMax,
            @Value("${app.rate-limit.delete-verify-max:10}") int deleteVerifyMax
    ) {
        this.windowMs = windowMs;
        this.limits = Map.of(
                ACTION_LOGIN, loginMax,
                ACTION_REGISTER, registerMax,
                ACTION_FORGOT_SEND, forgotSendMax,
                ACTION_FORGOT_VERIFY, forgotVerifyMax,
                ACTION_VERIFY_EMAIL, verifyEmailMax,
                ACTION_RESEND_VERIFICATION, resendMax,
                ACTION_DELETE_SEND_OTP, deleteSendOtpMax,
                ACTION_DELETE_VERIFY, deleteVerifyMax
        );
    }

    public void check(String action, String clientIp, String identifier) {
        Integer max;
        if (ACTION_PASSWORD_CHANGE_SEND_OTP.equals(action)
                || ACTION_PASSWORD_CHANGE_VERIFY_OTP.equals(action)
                || ACTION_PHONE_CHANGE_SEND_OTP.equals(action)
                || ACTION_PHONE_VERIFY_SEND.equals(action)) {
            max = passwordChangeSendOtpMax;
        } else if (ACTION_PHONE_CHANGE_VERIFY.equals(action)
                || ACTION_PHONE_VERIFY_CHECK.equals(action)) {
            max = limits.get(ACTION_DELETE_VERIFY);
        } else {
            max = limits.get(action);
        }
        if (max == null || max <= 0) {
            return;
        }
        String key = action + "|" + normalize(clientIp) + "|" + normalize(identifier);
        long now = System.currentTimeMillis();
        Deque<Long> times = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > windowMs) {
                times.pollFirst();
            }
            if (times.size() >= max) {
                throw new TooManyRequestsException("Too many attempts. Try again later.");
            }
            times.addLast(now);
        }
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        return value.trim().toLowerCase();
    }
}
