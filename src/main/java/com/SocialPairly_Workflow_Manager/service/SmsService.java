package com.SocialPairly_Workflow_Manager.service;

/**
 * Abstraction for outbound SMS. Phone verification OTP is handled by
 * {@link PhoneVerificationService} (Twilio Verify when enabled).
 */
public interface SmsService {
    void sendOtp(String phoneNumber, String otp);
}
