package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.ChangePasswordRequest;
import com.SocialPairly_Workflow_Manager.dto.DeleteAccountRequest;
import com.SocialPairly_Workflow_Manager.dto.UserDto;
import com.SocialPairly_Workflow_Manager.entity.AuthOtpCode;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.BankDetailsRepository;
import com.SocialPairly_Workflow_Manager.repository.EventParticipantRepository;
import com.SocialPairly_Workflow_Manager.repository.PaymentRepository;
import com.SocialPairly_Workflow_Manager.repository.PlanUpgradeRequestRepository;
import com.SocialPairly_Workflow_Manager.repository.RefundRepository;
import com.SocialPairly_Workflow_Manager.repository.SubscriptionRepository;
import com.SocialPairly_Workflow_Manager.repository.UserAnswerRepository;
import com.SocialPairly_Workflow_Manager.repository.UserMediaRepository;
import com.SocialPairly_Workflow_Manager.repository.UserPersonalityProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserRepository;
import com.SocialPairly_Workflow_Manager.repository.VideoAccessRequestRepository;
import com.SocialPairly_Workflow_Manager.util.LogMasker;
import com.SocialPairly_Workflow_Manager.util.PhoneNumberNormalizer;
import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final UserAnswerRepository answerRepository;
    private final VideoAccessRequestRepository videoAccessRequestRepository;
    private final UserMediaRepository userMediaRepository;
    private final BankDetailsRepository bankDetailsRepository;
    private final RefundRepository refundRepository;
    private final PaymentRepository paymentRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final EventParticipantRepository eventParticipantRepository;
    private final PlanUpgradeRequestRepository planUpgradeRequestRepository;
    private final UserPersonalityProfileRepository personalityProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final OtpService otpService;
    private final EmailService emailService;

    private static final int ACCOUNT_DELETE_OTP_TTL_MINUTES = 5;
    private static final int PASSWORD_CHANGE_OTP_TTL_MINUTES = 10;
    private static final int PHONE_CHANGE_OTP_TTL_MINUTES = 10;
    public static final String PHONE_CHANGE_VERIFICATION_REQUIRED =
            "Changing your phone number requires approval. Enter the 4-digit code sent to your email.";

    @Value("${app.sms.default-country-code:+91}")
    private String defaultCountryCode;

    @Value("${app.sms.allow-shared-phone-numbers:false}")
    private boolean allowSharedPhoneNumbers;

    public UserService(UserRepository userRepository,
                       UserProfileRepository profileRepository,
                       UserAnswerRepository answerRepository,
                       VideoAccessRequestRepository videoAccessRequestRepository,
                       UserMediaRepository userMediaRepository,
                       BankDetailsRepository bankDetailsRepository,
                       RefundRepository refundRepository,
                       PaymentRepository paymentRepository,
                       SubscriptionRepository subscriptionRepository,
                       EventParticipantRepository eventParticipantRepository,
                       PlanUpgradeRequestRepository planUpgradeRequestRepository,
                       UserPersonalityProfileRepository personalityProfileRepository,
                       PasswordEncoder passwordEncoder,
                       OtpService otpService,
                       EmailService emailService) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.answerRepository = answerRepository;
        this.videoAccessRequestRepository = videoAccessRequestRepository;
        this.userMediaRepository = userMediaRepository;
        this.bankDetailsRepository = bankDetailsRepository;
        this.refundRepository = refundRepository;
        this.paymentRepository = paymentRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.eventParticipantRepository = eventParticipantRepository;
        this.planUpgradeRequestRepository = planUpgradeRequestRepository;
        this.personalityProfileRepository = personalityProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.otpService = otpService;
        this.emailService = emailService;
    }

    @Transactional
    public Map<String, String> sendAccountDeleteOtp(User currentUser) {
        if (currentUser.getRole().name().equals("ADMIN")) {
            throw new BadRequestException("Admin accounts cannot be deleted");
        }
        if (currentUser.getEmail() == null || currentUser.getEmail().isBlank()) {
            throw new BadRequestException("No email on your account to send a deletion code");
        }
        String otp = otpService.generateAndStore(
                AuthOtpCode.PURPOSE_ACCOUNT_DELETE,
                currentUser.getEmail(),
                ACCOUNT_DELETE_OTP_TTL_MINUTES);
        try {
            emailService.sendAccountDeleteOtpEmail(currentUser, otp);
        } catch (MessagingException | MailException ex) {
            log.warn("Failed to send account-delete OTP to {}: {}",
                    LogMasker.identifier(currentUser.getEmail()), ex.getMessage());
            throw new BadRequestException("Failed to send deletion code. Please try again later.");
        }
        log.info("Account-delete OTP sent userId={}", currentUser.getId());
        return Map.of(
                "message", "Deletion code sent to your email. It is valid for 5 minutes.",
                "expiresInMinutes", "5"
        );
    }

    @Transactional
    public void deleteAccount(User currentUser, DeleteAccountRequest request) {
        log.info("Deleting account for currentUserId={}", currentUser.getId());

        if (currentUser.getRole().name().equals("ADMIN")) {
            throw new BadRequestException("Admin accounts cannot be deleted");
        }
        if (currentUser.getEmail() == null || currentUser.getEmail().isBlank()) {
            throw new BadRequestException("No email on your account to verify deletion");
        }

        String email = currentUser.getEmail();
        otpService.verify(AuthOtpCode.PURPOSE_ACCOUNT_DELETE, email, request.otp());

        Long userId = currentUser.getId();

        // Delete dependent rows first to avoid FK constraint failures
        videoAccessRequestRepository.deleteByRequesterId(userId);
        videoAccessRequestRepository.deleteByOwnerId(userId);
        userMediaRepository.deleteByUserId(userId);
        eventParticipantRepository.deleteByUser_Id(userId);
        personalityProfileRepository.deleteByUser_Id(userId);
        bankDetailsRepository.deleteByUserId(userId);
        planUpgradeRequestRepository.deleteByUser_Id(userId);
        refundRepository.deleteByUser_Id(userId);
        paymentRepository.deleteByUser_Id(userId);
        subscriptionRepository.deleteByUser_Id(userId);
        answerRepository.deleteAll(answerRepository.findByUserId(userId));
        profileRepository.findByUserId(userId).ifPresent(profile -> {
            currentUser.setProfile(null);
            profileRepository.delete(profile);
        });
        userRepository.delete(currentUser);
        otpService.clear(AuthOtpCode.PURPOSE_ACCOUNT_DELETE, email);
    }

    @Transactional
    public Map<String, String> sendPasswordChangeOtp(User currentUser) {
        if (currentUser.getEmail() == null || currentUser.getEmail().isBlank()) {
            throw new BadRequestException("No email on your account to send a verification code");
        }
        String otp = otpService.generateAndStore(
                AuthOtpCode.PURPOSE_PASSWORD_CHANGE,
                currentUser.getEmail(),
                PASSWORD_CHANGE_OTP_TTL_MINUTES);
        try {
            emailService.sendPasswordChangeOtpEmail(currentUser, otp);
        } catch (MessagingException | MailException ex) {
            log.warn("Failed to send password-change OTP to {}: {}",
                    LogMasker.identifier(currentUser.getEmail()), ex.getMessage());
            throw new BadRequestException("Failed to send verification code. Please try again later.");
        }
        log.info("Password-change OTP sent userId={}", currentUser.getId());
        return Map.of(
                "message", "Verification code sent to your email. It is valid for 10 minutes.",
                "expiresInMinutes", "10"
        );
    }

    @Transactional
    public Map<String, String> verifyPasswordChangeOtp(User currentUser, String otp) {
        if (currentUser.getEmail() == null || currentUser.getEmail().isBlank()) {
            throw new BadRequestException("No email on your account to verify this change");
        }
        String code = otp == null ? "" : otp.trim();
        if (!code.matches("\\d{4}")) {
            throw new BadRequestException("Enter the 4-digit verification code from your email");
        }
        otpService.verify(AuthOtpCode.PURPOSE_PASSWORD_CHANGE, currentUser.getEmail(), code);
        log.info("Password-change OTP verified userId={}", currentUser.getId());
        return Map.of("message", "Verification code matched. You can now choose a new password.");
    }

    @Transactional
    public Map<String, String> changePassword(User currentUser, ChangePasswordRequest request) {
        log.info("Changing password for userId={}", currentUser.getId());
        if (!request.newPassword().equals(request.confirmPassword())) {
            throw new BadRequestException("Passwords do not match");
        }

        String otp = request.otp() == null ? "" : request.otp().trim();
        boolean viaOtp = !otp.isBlank();
        boolean hasPassword = currentUser.getPassword() != null && !currentUser.getPassword().isBlank();

        if (viaOtp) {
            if (currentUser.getEmail() == null || currentUser.getEmail().isBlank()) {
                throw new BadRequestException("No email on your account to verify this change");
            }
            if (!otp.matches("\\d{4}")) {
                throw new BadRequestException("Enter the 4-digit verification code from your email");
            }
            otpService.verify(AuthOtpCode.PURPOSE_PASSWORD_CHANGE, currentUser.getEmail(), otp);
        } else {
            if (request.currentPassword() == null || request.currentPassword().isBlank()) {
                throw new BadRequestException("Current password is required");
            }
            if (!hasPassword) {
                throw new BadRequestException("This account does not have a password to change.");
            }
            if (!passwordEncoder.matches(request.currentPassword(), currentUser.getPassword())) {
                throw new BadRequestException("Current password is incorrect");
            }
        }

        if (hasPassword && passwordEncoder.matches(request.newPassword(), currentUser.getPassword())) {
            throw new BadRequestException("New password must be different from your current password");
        }

        currentUser.setPassword(passwordEncoder.encode(request.newPassword()));
        userRepository.save(currentUser);
        if (viaOtp) {
            otpService.clear(AuthOtpCode.PURPOSE_PASSWORD_CHANGE, currentUser.getEmail());
        }
        return Map.of("message", "Password updated successfully");
    }

    /** Email code that approves replacing an already-set phone number. */
    @Transactional
    public Map<String, String> sendPhoneChangeOtp(User currentUser) {
        if (!PhoneNumberNormalizer.isEstablished(currentUser.getPhoneNumber())) {
            throw new BadRequestException("No phone number is set yet. Add one directly; no approval code is needed.");
        }
        if (currentUser.getEmail() == null || currentUser.getEmail().isBlank()) {
            throw new BadRequestException("No email on your account to send a verification code. Contact support to change your number.");
        }
        String otp = otpService.generateAndStore(
                AuthOtpCode.PURPOSE_PHONE_CHANGE,
                currentUser.getEmail(),
                PHONE_CHANGE_OTP_TTL_MINUTES);
        try {
            emailService.sendPhoneChangeOtpEmail(currentUser, otp, LogMasker.phone(currentUser.getPhoneNumber()));
        } catch (MessagingException | MailException ex) {
            log.warn("Failed to send phone-change OTP to {}: {}",
                    LogMasker.identifier(currentUser.getEmail()), ex.getMessage());
            throw new BadRequestException("Failed to send verification code. Please try again later.");
        }
        log.info("Phone-change OTP sent userId={}", currentUser.getId());
        return Map.of(
                "message", "Verification code sent to your email. It is valid for 10 minutes.",
                "expiresInMinutes", "10"
        );
    }

    /**
     * Save/change the authenticated user's phone number and mark it unverified.
     * The first number can be added freely; replacing an existing number requires the
     * {@link AuthOtpCode#PURPOSE_PHONE_CHANGE} email code. SMS OTP is sent after save via Twilio Verify.
     */
    @Transactional
    public Map<String, Object> updatePhone(User currentUser, String rawPhone, String otp) {
        String phoneStorage = normalizePhoneStorageOrThrow(rawPhone);
        String current = currentUser.getPhoneNumber();

        if (PhoneNumberNormalizer.sameNumber(current, phoneStorage, defaultCountryCode)) {
            return Map.of(
                    "message", "This is already your phone number.",
                    "user", UserDto.from(currentUser)
            );
        }

        if (!allowSharedPhoneNumbers && phoneNumberExistsForOtherUser(rawPhone, currentUser.getId())) {
            throw new BadRequestException("This phone number is already registered to another account");
        }

        boolean replacing = PhoneNumberNormalizer.isEstablished(current);
        if (replacing) {
            String code = otp == null ? "" : otp.trim();
            if (!code.matches("\\d{4}")) {
                throw new BadRequestException(PHONE_CHANGE_VERIFICATION_REQUIRED);
            }
            if (currentUser.getEmail() == null || currentUser.getEmail().isBlank()) {
                throw new BadRequestException("No email on your account to verify this change. Contact support to change your number.");
            }
            otpService.verify(AuthOtpCode.PURPOSE_PHONE_CHANGE, currentUser.getEmail(), code);
        }

        log.info("Updating phone for userId={} from {} to {}", currentUser.getId(),
                LogMasker.phone(current), LogMasker.phone(phoneStorage));
        currentUser.setPhoneNumber(phoneStorage);
        currentUser.setPhoneVerified(false);
        userRepository.save(currentUser);
        if (replacing) {
            otpService.clear(AuthOtpCode.PURPOSE_PHONE_CHANGE, currentUser.getEmail());
        }

        return Map.of(
                "message", "Phone number saved. Complete SMS verification to confirm it.",
                "user", UserDto.from(currentUser)
        );
    }

    private String normalizePhoneStorageOrThrow(String raw) {
        try {
            return PhoneNumberNormalizer.toStorageFormat(raw, defaultCountryCode);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid phone number: " + ex.getMessage());
        }
    }

    public User findByIdentifier(String identifier) {
        return findOptionalByIdentifier(identifier)
                .orElseThrow(() -> new ResourceNotFoundException("No account found for the given identifier"));
    }

    /** Soft lookup for flows that must not reveal whether an account exists. */
    public java.util.Optional<User> findOptionalByIdentifier(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return java.util.Optional.empty();
        }
        String trimmed = identifier.trim();
        log.debug("Finding user by identifier={}", LogMasker.identifier(trimmed));
        return userRepository.findByEmail(trimmed.toLowerCase())
                .or(() -> findOptionalByPhoneIdentifier(trimmed));
    }

    /** Resolve a phone login / forgot-password identifier to a user (storage + legacy E.164). */
    public java.util.Optional<User> findOptionalByPhoneIdentifier(String identifier) {
        for (String key : PhoneNumberNormalizer.lookupKeys(identifier, defaultCountryCode)) {
            java.util.Optional<User> found = userRepository.findFirstByPhoneNumberOrderByIdAsc(key);
            if (found.isPresent()) {
                return found;
            }
        }
        return java.util.Optional.empty();
    }

    private boolean phoneNumberExistsForOtherUser(String raw, Long userId) {
        return PhoneNumberNormalizer.lookupKeys(raw, defaultCountryCode).stream()
                .anyMatch(key -> userRepository.existsByPhoneNumberAndIdNot(key, userId));
    }
}
