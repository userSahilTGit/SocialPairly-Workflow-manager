package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.config.TwilioClientConfig;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.util.LogMasker;
import com.twilio.exception.ApiException;
import com.twilio.rest.verify.v2.service.Verification;
import com.twilio.rest.verify.v2.service.VerificationCheck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "twilio")
public class TwilioVerifyPhoneService implements PhoneVerificationService {

    private static final Logger log = LoggerFactory.getLogger(TwilioVerifyPhoneService.class);

    private final TwilioClientConfig twilioClientConfig;

    public TwilioVerifyPhoneService(TwilioClientConfig twilioClientConfig) {
        this.twilioClientConfig = twilioClientConfig;
    }

    @Override
    public void sendCode(String phoneE164) {
        String serviceSid = twilioClientConfig.getVerifyServiceSid();
        try {
            Verification verification = Verification.creator(serviceSid, phoneE164, "sms").create();
            log.info("Twilio Verify SMS started sid={} to={} status={}",
                    verification.getSid(), LogMasker.phone(phoneE164), verification.getStatus());
        } catch (ApiException ex) {
            log.warn("Twilio Verify send failed for {}: code={} {}",
                    LogMasker.phone(phoneE164), ex.getCode(), ex.getMessage());
            throw new BadRequestException(sendErrorMessage(ex));
        } catch (Exception ex) {
            log.error("Twilio Verify send failed for {}: {}", LogMasker.phone(phoneE164), ex.getMessage(), ex);
            throw new BadRequestException("Failed to send SMS verification code. Please try again.");
        }
    }

    @Override
    public void checkCode(String phoneE164, String code) {
        String serviceSid = twilioClientConfig.getVerifyServiceSid();
        try {
            VerificationCheck check = VerificationCheck.creator(serviceSid)
                    .setTo(phoneE164)
                    .setCode(code == null ? "" : code.trim())
                    .create();
            if (!"approved".equalsIgnoreCase(check.getStatus())) {
                throw new BadRequestException("Invalid verification code.");
            }
            log.info("Twilio Verify approved for {}", LogMasker.phone(phoneE164));
        } catch (BadRequestException ex) {
            throw ex;
        } catch (ApiException ex) {
            log.warn("Twilio Verify check failed for {}: code={} {}",
                    LogMasker.phone(phoneE164), ex.getCode(), ex.getMessage());
            throw new BadRequestException(checkErrorMessage(ex));
        } catch (Exception ex) {
            log.error("Twilio Verify check failed for {}: {}", LogMasker.phone(phoneE164), ex.getMessage(), ex);
            throw new BadRequestException("Unable to verify the SMS code. Please try again.");
        }
    }

    static String sendErrorMessage(ApiException ex) {
        Integer code = ex.getCode();
        if (code != null) {
            if (code == 60200) {
                return "Invalid phone number format.";
            }
            if (code == 60203) {
                return "Too many SMS attempts. Wait and try again.";
            }
            if (code == 21608 || code == 21211) {
                return "Twilio is connected, but this trial account can only send SMS to verified destination numbers. Add this mobile number in the Twilio console, then request the code again.";
            }
            if (code == 8001 || code == 20003) {
                return "Twilio rejected the SMS request. Check the API key permissions for Verify.";
            }
        }
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        if (message.toLowerCase().contains("unverified")) {
            return "Twilio is connected, but this trial account can only send SMS to verified destination numbers. Add this mobile number in the Twilio console, then request the code again.";
        }
        if (message.toLowerCase().contains("assertions") || message.toLowerCase().contains("authenticate")) {
            return "Twilio rejected the SMS request. Check the API key permissions for Verify.";
        }
        return "Failed to send SMS verification code. Please try again.";
    }

    static String checkErrorMessage(ApiException ex) {
        Integer code = ex.getCode();
        if (code != null) {
            if (code == 20404) {
                return "Code expired. Request a new one.";
            }
            if (code == 60202) {
                return "Too many invalid attempts. Request a new code.";
            }
            if (code == 60200) {
                return "Invalid verification code.";
            }
            if (code == 8001 || code == 20003) {
                return "Twilio rejected the SMS request. Check the API key permissions for Verify.";
            }
        }
        return "Invalid verification code.";
    }
}
