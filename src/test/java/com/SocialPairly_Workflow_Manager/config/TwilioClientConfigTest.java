package com.SocialPairly_Workflow_Manager.config;

import com.twilio.Twilio;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

class TwilioClientConfigTest {

    private MockedStatic<Twilio> twilioStatic;

    @BeforeEach
    void setUp() {
        twilioStatic = mockStatic(Twilio.class);
    }

    @AfterEach
    void tearDown() {
        twilioStatic.close();
    }

    @Test
    void initRejectsMissingAccountSid() {
        TwilioClientConfig config = configured(" ", "SK123", "secret", "token", "VA123");
        assertThrows(IllegalStateException.class, config::init);
    }

    @Test
    void initRejectsMissingVerifyServiceSid() {
        TwilioClientConfig config = configured("AC123", "SK123", "secret", "token", "");
        assertThrows(IllegalStateException.class, config::init);
    }

    @Test
    void initUsesApiKeyWhenPresent() {
        TwilioClientConfig config = configured("AC123", "SK123", "secret", "token", "VA123");
        assertDoesNotThrow(config::init);
        twilioStatic.verify(() -> Twilio.init("SK123", "secret", "AC123"));
        assertEquals("VA123", config.getVerifyServiceSid());
    }

    @Test
    void initFallsBackToAuthToken() {
        TwilioClientConfig config = configured("AC123", " ", "", "auth-token", "VA123");
        assertDoesNotThrow(config::init);
        twilioStatic.verify(() -> Twilio.init("AC123", "auth-token"));
    }

    @Test
    void initRejectsMissingCredentials() {
        TwilioClientConfig config = configured("AC123", "", "", " ", "VA123");
        assertThrows(IllegalStateException.class, config::init);
    }

    @Test
    void getVerifyServiceSidReturnsEmptyWhenNull() {
        TwilioClientConfig config = new TwilioClientConfig();
        ReflectionTestUtils.setField(config, "verifyServiceSid", null);
        assertEquals("", config.getVerifyServiceSid());
    }

    private static TwilioClientConfig configured(
            String accountSid, String apiKeySid, String apiKeySecret, String authToken, String verifySid) {
        TwilioClientConfig config = new TwilioClientConfig();
        ReflectionTestUtils.setField(config, "accountSid", accountSid);
        ReflectionTestUtils.setField(config, "apiKeySid", apiKeySid);
        ReflectionTestUtils.setField(config, "apiKeySecret", apiKeySecret);
        ReflectionTestUtils.setField(config, "authToken", authToken);
        ReflectionTestUtils.setField(config, "verifyServiceSid", verifySid);
        return config;
    }
}
