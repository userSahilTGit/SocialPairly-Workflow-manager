package com.SocialPairly_Workflow_Manager.config;

import com.twilio.Twilio;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Initializes the Twilio SDK when {@code app.sms.provider=twilio}.
 * Prefers API Key SID + secret; Auth Token remains supported as a fallback.
 */
@Component
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "twilio")
public class TwilioClientConfig {

    private static final Logger log = LoggerFactory.getLogger(TwilioClientConfig.class);

    @Value("${app.sms.twilio.account-sid:}")
    private String accountSid;

    @Value("${app.sms.twilio.api-key-sid:}")
    private String apiKeySid;

    @Value("${app.sms.twilio.api-key-secret:}")
    private String apiKeySecret;

    @Value("${app.sms.twilio.auth-token:}")
    private String authToken;

    @Value("${app.sms.twilio.verify-service-sid:}")
    private String verifyServiceSid;

    @PostConstruct
    public void init() {
        if (isBlank(accountSid)) {
            throw new IllegalStateException("Twilio account SID is missing (app.sms.twilio.account-sid)");
        }
        if (isBlank(verifyServiceSid)) {
            throw new IllegalStateException(
                    "Twilio Verify service SID is missing (app.sms.twilio.verify-service-sid)");
        }
        if (!isBlank(apiKeySid) && !isBlank(apiKeySecret)) {
            Twilio.init(apiKeySid.trim(), apiKeySecret.trim(), accountSid.trim());
            log.info("Twilio client initialized with API key");
            return;
        }
        if (!isBlank(authToken)) {
            Twilio.init(accountSid.trim(), authToken.trim());
            log.info("Twilio client initialized with auth token");
            return;
        }
        throw new IllegalStateException(
                "Twilio credentials are missing (app.sms.twilio.api-key-sid / api-key-secret or auth-token)");
    }

    public String getVerifyServiceSid() {
        return verifyServiceSid == null ? "" : verifyServiceSid.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
