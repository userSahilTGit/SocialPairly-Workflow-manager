package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.config.TwilioClientConfig;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.twilio.exception.ApiException;
import com.twilio.rest.verify.v2.service.Verification;
import com.twilio.rest.verify.v2.service.VerificationCheck;
import com.twilio.rest.verify.v2.service.VerificationCheckCreator;
import com.twilio.rest.verify.v2.service.VerificationCreator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TwilioVerifyPhoneServiceTest {

    @Mock
    private TwilioClientConfig twilioClientConfig;

    private TwilioVerifyPhoneService service;

    @BeforeEach
    void setUp() {
        service = new TwilioVerifyPhoneService(twilioClientConfig);
        lenient().when(twilioClientConfig.getVerifyServiceSid()).thenReturn("VA123");
    }

    @Test
    void sendCodeSucceeds() {
        VerificationCreator creator = mock(VerificationCreator.class);
        Verification verification = mock(Verification.class);
        when(verification.getSid()).thenReturn("VE1");
        when(verification.getStatus()).thenReturn("pending");
        when(creator.create()).thenReturn(verification);

        try (MockedStatic<Verification> mocked = mockStatic(Verification.class)) {
            mocked.when(() -> Verification.creator("VA123", "+12025550123", "sms")).thenReturn(creator);
            assertDoesNotThrow(() -> service.sendCode("+12025550123"));
        }
    }

    @Test
    void sendCodeMapsApiException() {
        VerificationCreator creator = mock(VerificationCreator.class);
        when(creator.create()).thenThrow(api(60200, "Invalid parameter"));

        try (MockedStatic<Verification> mocked = mockStatic(Verification.class)) {
            mocked.when(() -> Verification.creator("VA123", "+12025550123", "sms")).thenReturn(creator);
            BadRequestException ex = assertThrows(BadRequestException.class, () -> service.sendCode("+12025550123"));
            assertEquals("Invalid phone number format.", ex.getMessage());
        }
    }

    @Test
    void sendCodeMapsGenericFailure() {
        VerificationCreator creator = mock(VerificationCreator.class);
        when(creator.create()).thenThrow(new RuntimeException("network"));

        try (MockedStatic<Verification> mocked = mockStatic(Verification.class)) {
            mocked.when(() -> Verification.creator("VA123", "+12025550123", "sms")).thenReturn(creator);
            BadRequestException ex = assertThrows(BadRequestException.class, () -> service.sendCode("+12025550123"));
            assertTrue(ex.getMessage().contains("Failed to send SMS"));
        }
    }

    @Test
    void checkCodeApproves() {
        VerificationCheckCreator creator = mock(VerificationCheckCreator.class);
        VerificationCheck check = mock(VerificationCheck.class);
        when(check.getStatus()).thenReturn("approved");
        when(creator.setTo("+12025550123")).thenReturn(creator);
        when(creator.setCode("123456")).thenReturn(creator);
        when(creator.create()).thenReturn(check);

        try (MockedStatic<VerificationCheck> mocked = mockStatic(VerificationCheck.class)) {
            mocked.when(() -> VerificationCheck.creator("VA123")).thenReturn(creator);
            assertDoesNotThrow(() -> service.checkCode("+12025550123", "123456"));
        }
    }

    @Test
    void checkCodeRejectsPendingStatus() {
        VerificationCheckCreator creator = mock(VerificationCheckCreator.class);
        VerificationCheck check = mock(VerificationCheck.class);
        when(check.getStatus()).thenReturn("pending");
        when(creator.setTo("+12025550123")).thenReturn(creator);
        when(creator.setCode("000000")).thenReturn(creator);
        when(creator.create()).thenReturn(check);

        try (MockedStatic<VerificationCheck> mocked = mockStatic(VerificationCheck.class)) {
            mocked.when(() -> VerificationCheck.creator("VA123")).thenReturn(creator);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.checkCode("+12025550123", "000000"));
            assertTrue(ex.getMessage().contains("Invalid verification code"));
        }
    }

    @Test
    void checkCodeMapsExpiredApiException() {
        VerificationCheckCreator creator = mock(VerificationCheckCreator.class);
        when(creator.setTo("+12025550123")).thenReturn(creator);
        when(creator.setCode("123456")).thenReturn(creator);
        when(creator.create()).thenThrow(api(20404, "Not Found"));

        try (MockedStatic<VerificationCheck> mocked = mockStatic(VerificationCheck.class)) {
            mocked.when(() -> VerificationCheck.creator("VA123")).thenReturn(creator);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.checkCode("+12025550123", "123456"));
            assertTrue(ex.getMessage().contains("expired"));
        }
    }

    @Test
    void checkCodeTreatsNullOtpAsEmpty() {
        VerificationCheckCreator creator = mock(VerificationCheckCreator.class);
        when(creator.setTo("+12025550123")).thenReturn(creator);
        when(creator.setCode("")).thenReturn(creator);
        when(creator.create()).thenThrow(api(60200, "bad"));

        try (MockedStatic<VerificationCheck> mocked = mockStatic(VerificationCheck.class)) {
            mocked.when(() -> VerificationCheck.creator("VA123")).thenReturn(creator);
            assertThrows(BadRequestException.class, () -> service.checkCode("+12025550123", null));
        }
    }

    @Test
    void sendErrorMessageCoversProviderCodes() {
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(60203, "max")).contains("Too many SMS"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(21608, "trial")).contains("trial"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(21211, "invalid")).contains("trial"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(1, "unverified number")).contains("trial"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(1, "other")).contains("Failed to send SMS"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(8001, "actor doesn't have any assertions")).contains("API key"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(20003, "authentication failed")).contains("API key"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(api(1, "actor doesn't have any assertions")).contains("API key"));
        assertTrue(TwilioVerifyPhoneService.sendErrorMessage(new ApiException("plain")).contains("Failed to send SMS"));
    }

    @Test
    void checkErrorMessageCoversProviderCodes() {
        assertTrue(TwilioVerifyPhoneService.checkErrorMessage(api(60202, "max")).contains("Too many invalid"));
        assertTrue(TwilioVerifyPhoneService.checkErrorMessage(api(60200, "bad")).contains("Invalid verification"));
        assertTrue(TwilioVerifyPhoneService.checkErrorMessage(api(1, "other")).contains("Invalid verification"));
        assertTrue(TwilioVerifyPhoneService.checkErrorMessage(api(8001, "actor doesn't have any assertions")).contains("API key"));
    }

    @Test
    void checkCodeMapsGenericFailure() {
        VerificationCheckCreator creator = mock(VerificationCheckCreator.class);
        when(creator.setTo("+12025550123")).thenReturn(creator);
        when(creator.setCode("123456")).thenReturn(creator);
        when(creator.create()).thenThrow(new RuntimeException("network"));

        try (MockedStatic<VerificationCheck> mocked = mockStatic(VerificationCheck.class)) {
            mocked.when(() -> VerificationCheck.creator("VA123")).thenReturn(creator);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.checkCode("+12025550123", "123456"));
            assertTrue(ex.getMessage().contains("Unable to verify"));
        }
    }

    private static ApiException api(int code, String message) {
        return new ApiException(message, code, null, 400, null);
    }
}
