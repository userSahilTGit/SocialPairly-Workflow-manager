package com.SocialPairly_Workflow_Manager.service;

/**
 * Sends and checks SMS one-time codes for mobile number verification.
 */
public interface PhoneVerificationService {

    void sendCode(String phoneE164);

    void checkCode(String phoneE164, String code);
}
