package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.DeleteAccountRequest;
import com.SocialPairly_Workflow_Manager.entity.AuthOtpCode;
import com.SocialPairly_Workflow_Manager.entity.Role;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.BankDetailsRepository;
import com.SocialPairly_Workflow_Manager.repository.PaymentRepository;
import com.SocialPairly_Workflow_Manager.repository.RefundRepository;
import com.SocialPairly_Workflow_Manager.repository.SubscriptionRepository;
import com.SocialPairly_Workflow_Manager.repository.EventParticipantRepository;
import com.SocialPairly_Workflow_Manager.repository.PlanUpgradeRequestRepository;
import com.SocialPairly_Workflow_Manager.repository.UserPersonalityProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserAnswerRepository;
import com.SocialPairly_Workflow_Manager.repository.UserMediaRepository;
import com.SocialPairly_Workflow_Manager.repository.UserProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserRepository;
import com.SocialPairly_Workflow_Manager.repository.VideoAccessRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceAdditionalTests {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserProfileRepository profileRepository;

    @Mock
    private UserAnswerRepository answerRepository;

    @Mock
    private VideoAccessRequestRepository videoAccessRequestRepository;

    @Mock
    private UserMediaRepository userMediaRepository;

    @Mock
    private BankDetailsRepository bankDetailsRepository;

    @Mock
    private RefundRepository refundRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private EventParticipantRepository eventParticipantRepository;

    @Mock
    private PlanUpgradeRequestRepository planUpgradeRequestRepository;

    @Mock
    private UserPersonalityProfileRepository personalityProfileRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private OtpService otpService;

    @Mock
    private EmailService emailService;

    @InjectMocks
    private UserService userService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(userService, "defaultCountryCode", "+91");
    }

    @Test
    void findByIdentifierShouldThrowWhenMissing() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        when(userRepository.findFirstByPhoneNumberOrderByIdAsc(anyString())).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> userService.findByIdentifier("missing@example.com"));
    }

    @Test
    void findOptionalByIdentifierShouldReturnEmptyWhenMissing() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        when(userRepository.findFirstByPhoneNumberOrderByIdAsc(anyString())).thenReturn(Optional.empty());

        assertTrue(userService.findOptionalByIdentifier("missing@example.com").isEmpty());
    }

    @Test
    void findByIdentifierShouldReturnUserByEmail() {
        User user = new User();
        user.setId(5L);
        user.setEmail("ada@example.com");
        when(userRepository.findByEmail("ada@example.com")).thenReturn(Optional.of(user));

        assertSame(user, userService.findByIdentifier("  Ada@Example.com "));
    }

    @Test
    void findByIdentifierShouldFallBackToPhoneLookup() {
        User user = new User();
        user.setId(6L);
        user.setPhoneNumber("+91-9876543210");
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());
        when(userRepository.findFirstByPhoneNumberOrderByIdAsc(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            if ("+91-9876543210".equals(key) || "+919876543210".equals(key)) {
                return Optional.of(user);
            }
            return Optional.empty();
        });

        assertSame(user, userService.findByIdentifier("9876543210"));
    }

    @Test
    void findOptionalByPhoneIdentifierShouldReturnEmptyWhenNoMatch() {
        when(userRepository.findFirstByPhoneNumberOrderByIdAsc(anyString())).thenReturn(Optional.empty());

        assertTrue(userService.findOptionalByPhoneIdentifier("9876543210").isEmpty());
    }

    @Test
    void updatePhoneShouldNormalizeStoreAndClearVerified() {
        User user = new User();
        user.setId(7L);
        user.setPhoneVerified(true);
        when(userRepository.existsByPhoneNumberAndIdNot(anyString(), eq(7L))).thenReturn(false);
        when(userRepository.save(user)).thenReturn(user);

        Map<String, Object> result = userService.updatePhone(user, "9876543210", null);

        assertEquals("+91-9876543210", user.getPhoneNumber());
        assertFalse(user.isPhoneVerified());
        assertEquals("Phone number saved. Complete SMS verification to confirm it.", result.get("message"));
        verify(userRepository).save(user);
        verifyNoInteractions(otpService);
    }

    @Test
    void updatePhoneShouldAllowReplacingOAuthPlaceholderWithoutOtp() {
        User user = new User();
        user.setId(7L);
        user.setPhoneNumber("oauth:1a2b3c");
        when(userRepository.existsByPhoneNumberAndIdNot(anyString(), eq(7L))).thenReturn(false);

        userService.updatePhone(user, "9876543210", null);

        assertEquals("+91-9876543210", user.getPhoneNumber());
        verifyNoInteractions(otpService);
    }

    @Test
    void updatePhoneShouldRequireEmailOtpToReplaceExistingNumber() {
        User user = new User();
        user.setId(7L);
        user.setEmail("ada@example.com");
        user.setPhoneNumber("+91-9876543210");
        user.setPhoneVerified(true);
        when(userRepository.existsByPhoneNumberAndIdNot(anyString(), eq(7L))).thenReturn(false);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> userService.updatePhone(user, "9123456789", null));

        assertEquals(UserService.PHONE_CHANGE_VERIFICATION_REQUIRED, ex.getMessage());
        assertEquals("+91-9876543210", user.getPhoneNumber());
        assertTrue(user.isPhoneVerified());
        verify(userRepository, never()).save(any());
    }

    @Test
    void updatePhoneShouldKeepOldNumberWhenEmailOtpIsWrong() {
        User user = new User();
        user.setId(7L);
        user.setEmail("ada@example.com");
        user.setPhoneNumber("+91-9876543210");
        user.setPhoneVerified(true);
        when(userRepository.existsByPhoneNumberAndIdNot(anyString(), eq(7L))).thenReturn(false);
        doThrow(new BadRequestException("Invalid OTP"))
                .when(otpService).verify(AuthOtpCode.PURPOSE_PHONE_CHANGE, "ada@example.com", "0000");

        assertThrows(BadRequestException.class, () -> userService.updatePhone(user, "9123456789", "0000"));

        assertEquals("+91-9876543210", user.getPhoneNumber());
        verify(userRepository, never()).save(any());
    }

    @Test
    void updatePhoneShouldReplaceExistingNumberWithValidEmailOtp() {
        User user = new User();
        user.setId(7L);
        user.setEmail("ada@example.com");
        user.setPhoneNumber("+91-9876543210");
        user.setPhoneVerified(true);
        when(userRepository.existsByPhoneNumberAndIdNot(anyString(), eq(7L))).thenReturn(false);

        userService.updatePhone(user, "9123456789", " 1234 ");

        verify(otpService).verify(AuthOtpCode.PURPOSE_PHONE_CHANGE, "ada@example.com", "1234");
        verify(otpService).clear(AuthOtpCode.PURPOSE_PHONE_CHANGE, "ada@example.com");
        assertEquals("+91-9123456789", user.getPhoneNumber());
        assertFalse(user.isPhoneVerified());
        verify(userRepository).save(user);
    }

    @Test
    void updatePhoneShouldBeNoOpForSameNumberAndKeepVerified() {
        User user = new User();
        user.setId(7L);
        user.setPhoneNumber("+91-9876543210");
        user.setPhoneVerified(true);

        Map<String, Object> result = userService.updatePhone(user, "+919876543210", null);

        assertEquals("This is already your phone number.", result.get("message"));
        assertTrue(user.isPhoneVerified());
        verify(userRepository, never()).save(any());
        verifyNoInteractions(otpService);
    }

    @Test
    void sendPhoneChangeOtpShouldEmailCodeWhenPhoneIsSet() throws Exception {
        User user = new User();
        user.setId(7L);
        user.setEmail("ada@example.com");
        user.setPhoneNumber("+91-9876543210");
        when(otpService.generateAndStore(AuthOtpCode.PURPOSE_PHONE_CHANGE, "ada@example.com", 10)).thenReturn("4321");

        Map<String, String> result = userService.sendPhoneChangeOtp(user);

        assertEquals("10", result.get("expiresInMinutes"));
        verify(emailService).sendPhoneChangeOtpEmail(eq(user), eq("4321"), anyString());
    }

    @Test
    void sendPhoneChangeOtpShouldRejectWhenNoPhoneSet() {
        User user = new User();
        user.setId(7L);
        user.setEmail("ada@example.com");
        user.setPhoneNumber("oauth:abc");

        assertThrows(BadRequestException.class, () -> userService.sendPhoneChangeOtp(user));
        verifyNoInteractions(otpService);
    }

    @Test
    void sendPhoneChangeOtpShouldSurfaceMailFailure() throws Exception {
        User user = new User();
        user.setId(7L);
        user.setEmail("ada@example.com");
        user.setPhoneNumber("+91-9876543210");
        when(otpService.generateAndStore(anyString(), anyString(), anyInt())).thenReturn("4321");
        doThrow(new jakarta.mail.MessagingException("smtp down"))
                .when(emailService).sendPhoneChangeOtpEmail(any(), anyString(), anyString());

        assertThrows(BadRequestException.class, () -> userService.sendPhoneChangeOtp(user));
    }

    @Test
    void updatePhoneShouldRejectInvalidPhone() {
        User user = new User();
        user.setId(7L);

        assertThrows(BadRequestException.class, () -> userService.updatePhone(user, "123", null));
    }

    @Test
    void updatePhoneShouldRejectPhoneOwnedByOtherUser() {
        User user = new User();
        user.setId(7L);
        when(userRepository.existsByPhoneNumberAndIdNot(anyString(), eq(7L))).thenReturn(true);

        assertThrows(BadRequestException.class, () -> userService.updatePhone(user, "9876543210", null));
        verify(userRepository, never()).save(any());
    }

    @Test
    void updatePhoneShouldAllowSharedNumberWhenFlagEnabled() {
        User user = new User();
        user.setId(7L);
        ReflectionTestUtils.setField(userService, "allowSharedPhoneNumbers", true);
        when(userRepository.save(user)).thenReturn(user);

        userService.updatePhone(user, "9876543210", null);

        assertEquals("+91-9876543210", user.getPhoneNumber());
        verify(userRepository, never()).existsByPhoneNumberAndIdNot(anyString(), eq(7L));
        verify(userRepository).save(user);
    }

    @Test
    void deleteAccountShouldDeleteProfileAndAnswers() {
        User currentUser = new User();
        currentUser.setId(2L);
        currentUser.setRole(Role.USER);
        currentUser.setEmail("member@example.com");
        currentUser.setPassword("encoded");

        DeleteAccountRequest request = new DeleteAccountRequest("1234");

        when(answerRepository.findByUserId(2L)).thenReturn(java.util.List.of());
        when(profileRepository.findByUserId(2L)).thenReturn(Optional.of(new UserProfile()));

        userService.deleteAccount(currentUser, request);

        verify(otpService).verify(AuthOtpCode.PURPOSE_ACCOUNT_DELETE, "member@example.com", "1234");
        verify(answerRepository).deleteAll(anyList());
        verify(profileRepository).delete(any(UserProfile.class));
        verify(userRepository).delete(currentUser);
        verify(otpService).clear(AuthOtpCode.PURPOSE_ACCOUNT_DELETE, "member@example.com");
    }
}
