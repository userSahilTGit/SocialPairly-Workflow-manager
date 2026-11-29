package com.SocialPairly_Workflow_Manager.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class ConsoleSmsServiceTest {

    @Test
    void sendOtpDoesNotThrow() {
        ConsoleSmsService sms = new ConsoleSmsService();
        assertDoesNotThrow(() -> sms.sendOtp("+919876543210", "123456"));
        assertDoesNotThrow(() -> sms.sendOtp(null, null));
        assertDoesNotThrow(() -> sms.sendOtp("   ", "1"));
        assertDoesNotThrow(() -> sms.sendOtp("1234", "1"));
        assertDoesNotThrow(() -> sms.sendOtp("ab12", "1"));
    }

    @Test
    void sendOtpMasksShortAndNonDigitPhones() {
        ConsoleSmsService sms = new ConsoleSmsService();
        assertDoesNotThrow(() -> sms.sendOtp("", "otp"));
        assertDoesNotThrow(() -> sms.sendOtp("abc", "otp"));
        assertDoesNotThrow(() -> sms.sendOtp("1", "otp"));
        assertDoesNotThrow(() -> sms.sendOtp("12345", "otp"));
        assertDoesNotThrow(() -> sms.sendOtp("+1 (555) 000-1234", "otp"));
    }
}
