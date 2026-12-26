package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.entity.AuthOtpCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConsolePhoneVerificationServiceTest {

    @Mock
    private OtpService otpService;

    @Mock
    private SmsService smsService;

    @InjectMocks
    private ConsolePhoneVerificationService service;

    @Test
    void sendCodeStoresAndDispatchesOtp() {
        when(otpService.generateAndStore(AuthOtpCode.PURPOSE_PHONE_VERIFY, "+12025550123", 10, 6))
                .thenReturn("654321");

        service.sendCode("+12025550123");

        verify(smsService).sendOtp("+12025550123", "654321");
    }

    @Test
    void checkCodeVerifiesAndClears() {
        service.checkCode("+12025550123", "654321");

        verify(otpService).verify(AuthOtpCode.PURPOSE_PHONE_VERIFY, "+12025550123", "654321");
        verify(otpService).clear(AuthOtpCode.PURPOSE_PHONE_VERIFY, "+12025550123");
    }
}
