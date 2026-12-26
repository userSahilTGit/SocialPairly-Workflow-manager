package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.util.LogMasker;
import com.SocialPairly_Workflow_Manager.util.PhoneNumberNormalizer;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Optional outbound SMS for non-Verify messages. Phone OTP verification uses
 * {@link TwilioVerifyPhoneService} and does not require a from-number.
 */
@Service
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "twilio")
public class TwilioSmsService implements SmsService {

    private static final Logger log = LoggerFactory.getLogger(TwilioSmsService.class);

    @Value("${app.sms.twilio.from-number:}")
    private String fromNumber;

    @Value("${app.sms.default-country-code:+91}")
    private String defaultCountryCode;

    @Override
    public void sendOtp(String phoneNumber, String otp) {
        if (fromNumber == null || fromNumber.isBlank()) {
            throw new BadRequestException(
                    "Twilio from-number is not configured. Phone verification uses Twilio Verify.");
        }
        String to;
        try {
            to = PhoneNumberNormalizer.toE164(phoneNumber, defaultCountryCode);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid phone number: " + ex.getMessage());
        }
        String body = "Your SocialPairly verification code is: " + otp;
        try {
            Message message = Message.creator(
                    new PhoneNumber(to),
                    new PhoneNumber(fromNumber.trim()),
                    body
            ).create();
            log.info("Twilio SMS sent sid={} to={} status={}",
                    message.getSid(), LogMasker.phone(to), message.getStatus());
        } catch (Exception ex) {
            log.error("Twilio SMS failed for {}: {}", LogMasker.phone(to), ex.getMessage(), ex);
            throw new BadRequestException(
                    "Failed to send SMS. If this is a Twilio trial account, verify the destination number in the Twilio console.");
        }
    }
}
