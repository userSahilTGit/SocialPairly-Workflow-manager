package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.AuthResponse;
import com.SocialPairly_Workflow_Manager.dto.ForgotPasswordResetRequest;
import com.SocialPairly_Workflow_Manager.dto.ForgotPasswordSendOtpRequest;
import com.SocialPairly_Workflow_Manager.dto.ForgotPasswordVerifyOtpRequest;
import com.SocialPairly_Workflow_Manager.dto.LoginRequest;
import com.SocialPairly_Workflow_Manager.dto.RegisterRequest;
import com.SocialPairly_Workflow_Manager.dto.UserDto;
import com.SocialPairly_Workflow_Manager.dto.VerifyContactRequest;
import com.SocialPairly_Workflow_Manager.entity.RefCountry;
import com.SocialPairly_Workflow_Manager.entity.Role;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.RefCountryRepository;
import com.SocialPairly_Workflow_Manager.repository.UserProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserRepository;
import com.SocialPairly_Workflow_Manager.security.JwtUtil;
import com.SocialPairly_Workflow_Manager.util.ContactIdentifier;
import com.SocialPairly_Workflow_Manager.util.LogMasker;
import com.SocialPairly_Workflow_Manager.util.PhoneNumberNormalizer;
import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final UserProfileRepository userProfileRepository;
    private final RefCountryRepository refCountryRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final OtpService otpService;
    private final UserService userService;
    private final EmailService emailService;
    private final LoginAccountSecurityService loginAccountSecurityService;
    private final EmployeeAccessService employeeAccessService;
    private final PhoneVerificationService phoneVerificationService;

    @Value("${app.sms.default-country-code:+91}")
    private String defaultCountryCode;

    @Value("${app.sms.allow-shared-phone-numbers:false}")
    private boolean allowSharedPhoneNumbers;

    public AuthService(UserRepository userRepository,
                       UserProfileRepository userProfileRepository,
                       RefCountryRepository refCountryRepository,
                       PasswordEncoder passwordEncoder,
                       AuthenticationManager authenticationManager,
                       JwtUtil jwtUtil,
                       OtpService otpService,
                       UserService userService,
                       EmailService emailService,
                       LoginAccountSecurityService loginAccountSecurityService,
                       EmployeeAccessService employeeAccessService,
                       PhoneVerificationService phoneVerificationService) {
        this.userRepository = userRepository;
        this.userProfileRepository = userProfileRepository;
        this.refCountryRepository = refCountryRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtUtil = jwtUtil;
        this.otpService = otpService;
        this.userService = userService;
        this.emailService = emailService;
        this.loginAccountSecurityService = loginAccountSecurityService;
        this.employeeAccessService = employeeAccessService;
        this.phoneVerificationService = phoneVerificationService;
    }

    /** Worldwide ISO countries with dialing codes for signup/signin dropdowns (BUG-1570). */
    @Transactional(readOnly = true)
    public List<Map<String, String>> listPhoneCountryCodes() {
        List<RefCountry> rows = refCountryRepository.findByActiveTrueAndPhoneCodeIsNotNullOrderByNameAsc();
        List<Map<String, String>> out = new ArrayList<>(rows.size());
        for (RefCountry country : rows) {
            String dial = country.getPhoneCode();
            if (dial == null || dial.isBlank()) {
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            row.put("code", country.getCode());
            row.put("name", country.getName());
            String dialCode = dial.startsWith("+") ? dial : "+" + dial.replaceAll("\\D", "");
            row.put("dialCode", dialCode);
            Integer nationalLength = country.getPhoneNationalLength();
            if (nationalLength == null) {
                nationalLength = PhoneNumberNormalizer.nationalLengthFor(dialCode);
            }
            if (nationalLength != null) {
                row.put("nationalLength", String.valueOf(nationalLength));
            }
            out.add(row);
        }
        return out;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        log.info("Registering user email={} phone={}",
                LogMasker.email(request.email()), LogMasker.phone(request.phoneNumber()));
        String first = request.firstName() == null ? "" : request.firstName().trim();
        String last = request.lastName() == null ? "" : request.lastName().trim();
        String middle = request.middleName() == null ? null : request.middleName().trim();
        int combinedNameLen = first.length() + last.length() + (middle == null ? 0 : middle.length());
        if (first.isEmpty() || last.isEmpty()) {
            throw new BadRequestException("Username is required");
        }
        if (first.length() > 60 || last.length() > 60 || (middle != null && middle.length() > 60) || combinedNameLen > 120) {
            throw new BadRequestException("Username is too long (maximum 60 characters per name part, 120 characters total)");
        }
        String normalizedEmail = request.email() == null ? "" : request.email().trim().toLowerCase();
        if (normalizedEmail.isEmpty() || normalizedEmail.length() > 120 || !ContactIdentifier.isValidEmailOrPhone(normalizedEmail) || !normalizedEmail.contains("@")) {
            throw new BadRequestException("Please enter a valid email address (e.g. name@example.com)");
        }
        if (!request.password().equals(request.confirmPassword())) {
            throw new BadRequestException("Passwords do not match");
        }
        if (!request.is18OrOlder() || !request.termsAccepted()
                || !request.privacyAccepted() || !request.identityConsent()) {
            throw new BadRequestException("Required consents must be accepted");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new BadRequestException("This email address is already registered. Please sign in or use a different email.");
        }

        String phoneStorage;
        try {
            phoneStorage = PhoneNumberNormalizer.toStorageFormat(request.phoneNumber(), defaultCountryCode);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid phone number: " + ex.getMessage());
        }

        if (!allowSharedPhoneNumbers && phoneNumberExists(request.phoneNumber())) {
            throw new BadRequestException("This phone number is already registered to another account.");
        }

        User user = new User();
        user.setFirstName(first);
        user.setLastName(last);
        user.setMiddleName(middle == null || middle.isBlank() ? null : middle);
        user.setEmail(normalizedEmail);
        user.setPhoneNumber(phoneStorage);
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setAddress(request.address());
        user.setRole(Role.USER);
        user.setProfileCompleted(false);
        user.set18OrOlder(request.is18OrOlder());
        user.setTermsAccepted(request.termsAccepted());
        user.setPrivacyAccepted(request.privacyAccepted());
        user.setIdentityConsent(request.identityConsent());
        user.setMarketingConsent(request.marketingConsent());
        user.setEmailVerified(false);
        user.setPhoneVerified(false);
        user.setUserTokens(UserTokenService.DEFAULT_NEW_USER_TOKENS);

        UserProfile profile = new UserProfile();
        profile.setUser(user);
        profile.setOnboardingStep("STEP_1_ACCOUNT");
        user.setProfile(profile);

        User saved = userRepository.save(user);
        saved = employeeAccessService.applyEmployeeAccessOnAuth(saved);

        String emailOtp = otpService.generateAndStore(
                com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_EMAIL_VERIFY,
                saved.getEmail());
        try {
            emailService.sendEmailVerificationOtpEmail(saved, emailOtp);
        } catch (MessagingException e) {
            log.warn("Failed to send email verification OTP to {}: {}", LogMasker.email(saved.getEmail()), e.getMessage());
        }
        try {
            emailService.sendPlanPromotionEmail(saved);
        } catch (Exception mailEx) {
            log.warn("Plan promotion email failed for {}: {}", LogMasker.email(saved.getEmail()), mailEx.getMessage());
        }
        // Phone SMS verification is optional and completed after email OTP via Twilio Verify.

        String token = jwtUtil.generateToken(saved.getEmail(), false);
        return new AuthResponse(token, employeeAccessService.toEnrichedDto(saved));
    }

    @Transactional
    public Map<String, String> verifyEmail(VerifyContactRequest request) {
        String email = request.identifier().toLowerCase().trim();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("No account found for the given email"));
        otpService.verify(
                com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_EMAIL_VERIFY,
                email,
                request.otp());
        user.setEmailVerified(true);
        UserProfile profile = ensureProfile(user);
        // Phase 1: email verification completes contact verification; phone SMS is deferred.
        profile.setOnboardingStep("STEP_4_COMPLETED");
        userProfileRepository.save(profile);
        userRepository.save(user);
        otpService.clear(com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_EMAIL_VERIFY, email);
        return Map.of("message", "Email verified successfully");
    }

    @Transactional
    public Map<String, String> verifyPhone(VerifyContactRequest request) {
        throw new BadRequestException(
                "Use the authenticated phone verification endpoints to confirm your mobile number.");
    }

    /**
     * Sends an SMS verification code to the authenticated user's stored phone number.
     */
    public Map<String, String> sendPhoneVerification(User currentUser) {
        String phoneE164 = requireAccountPhoneE164(currentUser);
        if (!allowSharedPhoneNumbers && phoneNumberExistsForOtherUser(currentUser.getPhoneNumber(), currentUser.getId())) {
            throw new BadRequestException("This phone number is already registered to another account");
        }
        phoneVerificationService.sendCode(phoneE164);
        log.info("Phone verification SMS sent for userId={} phone={}",
                currentUser.getId(), LogMasker.phone(phoneE164));
        return Map.of("message", "Verification code sent");
    }

    /**
     * Checks the SMS code for the authenticated user's stored phone number,
     * then marks phone_verified=true.
     */
    @Transactional
    public Map<String, Object> checkPhoneVerification(User currentUser, String otp) {
        String phoneE164 = requireAccountPhoneE164(currentUser);
        String phoneStorage = PhoneNumberNormalizer.toStorageFormat(phoneE164, defaultCountryCode);

        if (!allowSharedPhoneNumbers && phoneNumberExistsForOtherUser(phoneStorage, currentUser.getId())) {
            throw new BadRequestException("This phone number is already registered to another account");
        }

        phoneVerificationService.checkCode(phoneE164, otp);

        currentUser.setPhoneNumber(phoneStorage);
        currentUser.setPhoneVerified(true);
        UserProfile profile = ensureProfile(currentUser);
        if (currentUser.isEmailVerified()) {
            profile.setOnboardingStep("STEP_4_COMPLETED");
        } else {
            profile.setOnboardingStep("STEP_3_VERIFY_PHONE");
        }
        userProfileRepository.save(profile);
        userRepository.save(currentUser);
        log.info("Phone verified for userId={} phone={}", currentUser.getId(), LogMasker.phone(phoneE164));
        return Map.of(
                "message", "Phone verified successfully",
                "user", employeeAccessService.toEnrichedDto(currentUser)
        );
    }

    private String requireAccountPhoneE164(User currentUser) {
        if (currentUser == null || !PhoneNumberNormalizer.isEstablished(currentUser.getPhoneNumber())) {
            throw new BadRequestException("Add a mobile number before requesting an SMS code.");
        }
        return normalizePhoneE164OrThrow(currentUser.getPhoneNumber());
    }

    public Map<String, String> resendVerificationOtp(String identifier) {
        User user = userService.findByIdentifier(identifier);
        boolean isEmail = identifier != null && identifier.contains("@");
        if (!isEmail) {
            throw new BadRequestException(
                    "Phone SMS codes are sent from the verification screen.");
        }
        String otp = otpService.generateAndStore(
                com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_EMAIL_VERIFY,
                user.getEmail());
        try {
            emailService.sendEmailVerificationOtpEmail(user, otp);
        } catch (MessagingException e) {
            throw new BadRequestException("Failed to send verification email: " + e.getMessage());
        }
        return Map.of("message", "Verification code sent");
    }

    private String normalizePhoneE164OrThrow(String raw) {
        try {
            return PhoneNumberNormalizer.toE164(raw, defaultCountryCode);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid phone number: " + ex.getMessage());
        }
    }

    private boolean phoneNumberExists(String raw) {
        return PhoneNumberNormalizer.lookupKeys(raw, defaultCountryCode).stream()
                .anyMatch(userRepository::existsByPhoneNumber);
    }

    private boolean phoneNumberExistsForOtherUser(String raw, Long userId) {
        return PhoneNumberNormalizer.lookupKeys(raw, defaultCountryCode).stream()
                .anyMatch(key -> userRepository.existsByPhoneNumberAndIdNot(key, userId));
    }

    private UserProfile ensureProfile(User user) {
        if (user.getProfile() != null) {
            return user.getProfile();
        }
        return userProfileRepository.findByUserId(user.getId()).orElseGet(() -> {
            UserProfile profile = new UserProfile();
            profile.setUser(user);
            profile.setOnboardingStep("STEP_1_ACCOUNT");
            user.setProfile(profile);
            return profile;
        });
    }

    public AuthResponse login(LoginRequest request) {
        return login(request, null);
    }

    public AuthResponse login(LoginRequest request, String clientIp) {
        String identifier = request.identifier().trim();
        log.info("Authenticating login request for identifier={}", LogMasker.identifier(identifier));
        User user = userRepository.findByEmail(identifier.toLowerCase())
                .or(() -> userService.findOptionalByPhoneIdentifier(identifier))
                .orElseThrow(() -> new BadCredentialsException(
                        LoginAccountSecurityService.GENERIC_CREDENTIALS_MESSAGE));

        loginAccountSecurityService.assertAccountAllowsLogin(user, identifier, clientIp);

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(user.getEmail(), request.password()));
        } catch (BadCredentialsException ex) {
            loginAccountSecurityService.recordFailedPasswordAttempt(user, identifier, clientIp);
            throw ex;
        }

        loginAccountSecurityService.recordSuccessfulLogin(user, identifier, clientIp);

        user = employeeAccessService.applyEmployeeAccessOnAuth(user);

        boolean rememberMe = Boolean.TRUE.equals(request.rememberMe());
        String token = jwtUtil.generateToken(user.getEmail(), rememberMe);
        return new AuthResponse(token, employeeAccessService.toEnrichedDto(user));
    }

    @Transactional
    public AuthResponse loginOrRegisterGoogleUser(String email, String firstName, String lastName) {
        return loginOrRegisterGoogleUser(email, firstName, lastName, false, true);
    }

    @Transactional
    public AuthResponse loginOrRegisterGoogleUser(
            String email,
            String firstName,
            String lastName,
            boolean rememberMe,
            boolean emailVerifiedClaim
    ) {
        if (email == null || email.isBlank()) {
            throw new BadRequestException("Google account did not provide an email address");
        }

        String normalizedEmail = email.toLowerCase().trim();
        String safeFirst = (firstName != null && !firstName.isBlank()) ? firstName.trim() : "User";
        String safeLast = (lastName != null && !lastName.isBlank()) ? lastName.trim() : "Account";

        // 1. Look up user by email via your UserRepository
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseGet(() -> {
                    // 2. Fallback: Implicit Sign-Up if registration record is empty
                    User newUser = new User();
                    newUser.setEmail(normalizedEmail);
                    newUser.setFirstName(safeFirst);
                    newUser.setLastName(safeLast);
                    newUser.setRole(Role.USER);
                    newUser.setProfileCompleted(false);
                    // phone_number is UNIQUE + NOT NULL — never reuse "" for OAuth users
                    newUser.setPhoneNumber(oauthPhonePlaceholder(normalizedEmail));
                    newUser.setPassword("");
                    newUser.setEmailVerified(emailVerifiedClaim);
                    newUser.setPhoneVerified(false);
                    newUser.setUserTokens(UserTokenService.DEFAULT_NEW_USER_TOKENS);
                    User saved = userRepository.save(newUser);
                    try {
                        emailService.sendWelcomeEmail(saved);
                    } catch (Exception mailEx) {
                        log.warn("Welcome email failed for google user {}: {}", LogMasker.email(normalizedEmail), mailEx.getMessage());
                    }
                    try {
                        emailService.sendPlanPromotionEmail(saved);
                    } catch (Exception mailEx) {
                        log.warn("Plan promotion email failed for google user {}: {}", LogMasker.email(normalizedEmail), mailEx.getMessage());
                    }
                    return employeeAccessService.applyEmployeeAccessOnAuth(saved);
                });

        loginAccountSecurityService.assertAccountAllowsLogin(user, normalizedEmail, null);

        if (emailVerifiedClaim && !user.isEmailVerified()) {
            user.setEmailVerified(true);
            userRepository.save(user);
        }

        user = employeeAccessService.applyEmployeeAccessOnAuth(user);

        // 3. Generate your local system's secure context token string
        String systemJwtToken = jwtUtil.generateToken(user.getEmail(), rememberMe);

        // 4. Return matching traditional AuthResponse block format using your Record/DTO structure
        return new AuthResponse(systemJwtToken, employeeAccessService.toEnrichedDto(user));
    }

    /** Unique placeholder so Google/Apple sign-ups do not collide on users_details.phone_number. */
    private static String oauthPhonePlaceholder(String email) {
        String compact = Integer.toHexString(email.hashCode());
        String value = "oauth:" + compact;
        return value.length() <= 20 ? value : value.substring(0, 20);
    }

    /**
     * Retained only for backwards compatibility if referenced externally;
     * register() now returns field-specific error messages (Bug 1598).
     */
    @Deprecated
    public static final String REGISTRATION_CONFLICT_MESSAGE =
            "This email address or phone number is already registered.";

    /**
     * Generic forgot-password acceptance — same response whether or not the account exists.
     */
    public static final String FORGOT_PASSWORD_DISPATCH_MESSAGE =
            "If an account exists for that email or phone, a reset code has been sent.";

    /**
     * Starts forgot-password OTP delivery when the identifier matches an account.
     * Unknown identifiers and mail failures are handled silently so responses do not
     * reveal whether an account exists (AC11).
     */
    public void sendForgotPasswordOtp(ForgotPasswordSendOtpRequest request) {
        log.info("Sending forgot password OTP for identifier={}", LogMasker.identifier(request.identifier()));
        var userOpt = userService.findOptionalByIdentifier(request.identifier());
        if (userOpt.isEmpty()) {
            log.info("Forgot-password requested for unknown identifier (no OTP sent)");
            return;
        }
        User user = userOpt.get();
        try {
            String otp = otpService.generateAndStore(
                    com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_PASSWORD_RESET,
                    request.identifier());
            emailService.sendForgotPasswordOtpEmail(user, otp);
            String destination = user.getEmail().contains("@")
                    ? user.getEmail()
                    : user.getPhoneNumber();
            log.info("Password reset OTP sent to {} for user {}", LogMasker.identifier(destination), user.getId());
        } catch (MessagingException e) {
            // Same client outcome as unknown identifier — do not leak account existence via 500.
            log.warn("Forgot-password OTP email failed for {}: {}", LogMasker.email(user.getEmail()), e.getMessage());
        }
    }

    public Map<String, String> verifyForgotPasswordOtp(ForgotPasswordVerifyOtpRequest request) {
        log.info("Verifying forgot password OTP for identifier={}", LogMasker.identifier(request.identifier()));
        if (userService.findOptionalByIdentifier(request.identifier()).isEmpty()) {
            // Same client-facing signal as a wrong OTP — do not reveal account existence.
            throw new BadRequestException("Invalid OTP");
        }
        otpService.verify(
                com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_PASSWORD_RESET,
                request.identifier(),
                request.otp());
        return Map.of("message", "OTP verified successfully");
    }

    @Transactional
    public Map<String, String> resetPassword(ForgotPasswordResetRequest request) {
        log.info("Resetting password for identifier={}", LogMasker.identifier(request.identifier()));
        if (!request.newPassword().equals(request.confirmPassword())) {
            throw new BadRequestException("Passwords do not match");
        }
        otpService.assertVerified(
                com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_PASSWORD_RESET,
                request.identifier(),
                request.otp());
        User user = userService.findOptionalByIdentifier(request.identifier())
                .orElseThrow(() -> new BadRequestException(
                        "Unable to reset password. Please request a new OTP and try again."));
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        otpService.clear(
                com.SocialPairly_Workflow_Manager.entity.AuthOtpCode.PURPOSE_PASSWORD_RESET,
                request.identifier());
        return Map.of("message", "Password reset successfully");
    }
}