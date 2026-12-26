package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.rest.api.v2010.account.MessageCreator;
import com.twilio.type.PhoneNumber;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TwilioSmsServiceTest {

    private TwilioSmsService service;
    private MockedStatic<Message> messageStatic;

    @BeforeEach
    void setUp() {
        service = new TwilioSmsService();
        ReflectionTestUtils.setField(service, "defaultCountryCode", "+91");
        messageStatic = mockStatic(Message.class);
    }

    @AfterEach
    void tearDown() {
        if (messageStatic != null) {
            messageStatic.close();
        }
    }

    @Test
    void sendOtpRejectsMissingFromNumber() {
        ReflectionTestUtils.setField(service, "fromNumber", "  ");
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.sendOtp("+919876543210", "1234"));
        assertTrue(ex.getMessage().contains("from-number"));
    }

    @Test
    void sendOtpRejectsInvalidPhone() {
        ReflectionTestUtils.setField(service, "fromNumber", "+15551212");
        assertThrows(BadRequestException.class, () -> service.sendOtp("bad", "1234"));
    }

    @Test
    void sendOtpSucceeds() {
        ReflectionTestUtils.setField(service, "fromNumber", " +15551212 ");
        MessageCreator creator = mock(MessageCreator.class);
        Message message = mock(Message.class);
        when(message.getSid()).thenReturn("SM1");
        when(message.getStatus()).thenReturn(Message.Status.SENT);
        when(creator.create()).thenReturn(message);
        messageStatic.when(() -> Message.creator(any(PhoneNumber.class), any(PhoneNumber.class), anyString()))
                .thenReturn(creator);

        assertDoesNotThrow(() -> service.sendOtp("+919876543210", "1234"));
    }

    @Test
    void sendOtpWrapsProviderFailures() {
        ReflectionTestUtils.setField(service, "fromNumber", "+15551212");
        MessageCreator creator = mock(MessageCreator.class);
        when(creator.create()).thenThrow(new RuntimeException("trial"));
        messageStatic.when(() -> Message.creator(any(PhoneNumber.class), any(PhoneNumber.class), anyString()))
                .thenReturn(creator);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.sendOtp("+919876543210", "1234"));
        assertTrue(ex.getMessage().contains("Failed to send SMS"));
    }
}
