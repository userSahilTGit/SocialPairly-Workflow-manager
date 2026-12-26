package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.entity.AuthOtpCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Local/dev phone verification: generates a 6-digit code, stores it, and "sends" it
 * through {@link SmsService} (console logs the destination; plaintext OTP may appear
 * in logs when {@code app.otp.log-plaintext=true}).
 */
@Service
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "console", matchIfMissing = true)
public class ConsolePhoneVerificationService implements PhoneVerificationService {

    private static final int PHONE_OTP_TTL_MINUTES = 10;
    private static final int PHONE_OTP_DIGITS = 6;

    private final OtpService otpService;
    private final SmsService smsService;

    public ConsolePhoneVerificationService(OtpService otpService, SmsService smsService) {
        this.otpService = otpService;
        this.smsService = smsService;
    }

    @Override
    public void sendCode(String phoneE164) {
        String otp = otpService.generateAndStore(
                AuthOtpCode.PURPOSE_PHONE_VERIFY,
                phoneE164,
                PHONE_OTP_TTL_MINUTES,
                PHONE_OTP_DIGITS);
        smsService.sendOtp(phoneE164, otp);
    }

    @Override
    public void checkCode(String phoneE164, String code) {
        otpService.verify(AuthOtpCode.PURPOSE_PHONE_VERIFY, phoneE164, code);
        otpService.clear(AuthOtpCode.PURPOSE_PHONE_VERIFY, phoneE164);
    }
}
