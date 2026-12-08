package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.constants.OnboardingSteps;
import com.SocialPairly_Workflow_Manager.dto.IdentityBackgroundRequest;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.CurrentResidenceDto;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.RelationshipDto;
import com.SocialPairly_Workflow_Manager.entity.RefCountry;
import com.SocialPairly_Workflow_Manager.entity.Role;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserIdentityBackground;
import com.SocialPairly_Workflow_Manager.entity.UserIdentityCompliance;
import com.SocialPairly_Workflow_Manager.entity.UserLifeProfile;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.UnprocessableEntityException;
import com.SocialPairly_Workflow_Manager.repository.RefCountryRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityBackgroundRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityComplianceBlobRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityComplianceRepository;
import com.SocialPairly_Workflow_Manager.repository.UserLifeProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

/**
 * Exhaustive DOB age branches for Identity onboarding:
 * null / past / future / underage / max-age / boundary ages.
 * Targets line + branch coverage for the dateOfBirth validation block.
 */
@ExtendWith(MockitoExtension.class)
class IdentityDobAgeValidationTest {

    @Mock UserRepository userRepository;
    @Mock UserProfileRepository profileRepository;
    @Mock RefCountryRepository refCountryRepository;
    @Mock UserIdentityBackgroundRepository backgroundRepository;
    @Mock UserLifeProfileRepository lifeProfileRepository;
    @Mock UserIdentityComplianceRepository complianceRepository;
    @Mock UserIdentityComplianceBlobRepository blobRepository;

    ObjectMapper objectMapper = new ObjectMapper();
    IdentityOnboardingService service;
    User user;
    UserProfile profile;

    @BeforeEach
    void setUp() {
        service = new IdentityOnboardingService(
                userRepository, profileRepository, refCountryRepository,
                backgroundRepository, lifeProfileRepository, complianceRepository,
                blobRepository, objectMapper, "+91"
        );

        user = new User();
        user.setId(1L);
        user.setFirstName("Ada");
        user.setLastName("Lovelace");
        user.setEmail("ada@example.com");
        user.setPhoneNumber("+919876543210");
        user.setPassword("x");
        user.setRole(Role.USER);

        profile = new UserProfile();
        profile.setUser(user);
        profile.setOnboardingStep(OnboardingSteps.STEP_1_ACCOUNT);

        lenient().when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        lenient().when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(profileRepository.save(any(UserProfile.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(backgroundRepository.findByUserId(1L)).thenReturn(Optional.empty());
        lenient().when(lifeProfileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        lenient().when(complianceRepository.findByUserId(1L)).thenReturn(Optional.empty());
        lenient().when(complianceRepository.save(any(UserIdentityCompliance.class))).thenAnswer(inv -> {
            UserIdentityCompliance c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(10L);
            }
            lenient().when(complianceRepository.findByUserId(1L)).thenReturn(Optional.of(c));
            return c;
        });
        stubAcceptedConsent();
        lenient().when(backgroundRepository.save(any(UserIdentityBackground.class))).thenAnswer(inv -> {
            UserIdentityBackground bg = inv.getArgument(0);
            if (bg.getId() == null) {
                bg.setId(20L);
            }
            lenient().when(backgroundRepository.findByUserId(1L)).thenReturn(Optional.of(bg));
            return bg;
        });
        lenient().when(lifeProfileRepository.save(any(UserLifeProfile.class))).thenAnswer(inv -> {
            UserLifeProfile life = inv.getArgument(0);
            if (life.getId() == null) {
                life.setId(30L);
            }
            lenient().when(lifeProfileRepository.findByUserId(1L)).thenReturn(Optional.of(life));
            return life;
        });

        RefCountry us = new RefCountry();
        us.setCode("US");
        us.setName("United States");
        us.setPostalRegex("^[0-9]{5}(-[0-9]{4})?$");
        us.setActive(true);
        lenient().when(refCountryRepository.findById("US")).thenReturn(Optional.of(us));
    }

    private void stubAcceptedConsent() {
        UserIdentityCompliance compliance = new UserIdentityCompliance();
        compliance.setId(10L);
        compliance.setUser(user);
        compliance.setConsents("""
                [{"documentVersion":"%s","accepted":true,"acceptedAt":"%s","createdAt":"%s"}]
                """.formatted(
                OnboardingSteps.BACKGROUND_CONSENT_DOCUMENT_VERSION,
                LocalDateTime.now(),
                LocalDateTime.now()
        ).trim());
        lenient().when(complianceRepository.findByUserId(1L)).thenReturn(Optional.of(compliance));
    }

    private IdentityBackgroundRequest request(String action, LocalDate dob) {
        CurrentResidenceDto residence = new CurrentResidenceDto(
                "1 Main St", null, null, "Austin", "TX", "78701", "US",
                "RENT", 1, 2020, null, "MAYBE", null, List.of()
        );
        RelationshipDto relationship = new RelationshipDto(
                "NEVER_MARRIED", null, null, null, null, null, null, null, null, null
        );
        return new IdentityBackgroundRequest(
                action,
                "Ms.", "Ada", null, "Lovelace", null, null,
                dob, "She/Her", "Woman", "MATCHES",
                null, null, null, null, "EMAIL", "ANY",
                residence, null, null, null, relationship, null, null, null, null, null, null, null,
                null, null, null);
    }

    private IdentityBackgroundRequest saveLater(LocalDate dob) {
        return new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, null,
                dob, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Nested
    @DisplayName("Reject branches")
    class RejectBranches {

        @Test
        @DisplayName("future DOB rejected")
        void rejectsFutureDob() {
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, saveLater(LocalDate.now().plusDays(1))));
            assertTrue(ex.getMessage().toLowerCase().contains("past"));
        }

        @Test
        @DisplayName("today DOB rejected (not strictly before today)")
        void rejectsTodayDob() {
            assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, saveLater(LocalDate.now())));
        }

        @ParameterizedTest(name = "underage by {0} years from 18")
        @ValueSource(ints = {1, 2, 10, 17})
        void rejectsUnderage(int yearsUnderMin) {
            LocalDate dob = LocalDate.now().minusYears(IdentityOnboardingService.MIN_AGE - yearsUnderMin);
            UnprocessableEntityException ex = assertThrows(UnprocessableEntityException.class,
                    () -> service.saveIdentity(user, saveLater(dob)));
            assertTrue(ex.getMessage().contains(String.valueOf(IdentityOnboardingService.MIN_AGE)));
        }

        @ParameterizedTest(name = "over max age by {0} years")
        @ValueSource(ints = {1, 5, 50, 180})
        void rejectsBeyondMaxAge(int yearsOverMax) {
            LocalDate dob = LocalDate.now().minusYears(IdentityOnboardingService.MAX_AGE + yearsOverMax);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, saveLater(dob)));
            assertTrue(ex.getMessage().contains(String.valueOf(IdentityOnboardingService.MAX_AGE)));
            assertTrue(ex.getMessage().toLowerCase().contains("years ago"));
        }

        @Test
        @DisplayName("defect smoke: ~300 years in the past rejected")
        void rejectsCenturiesOldDobSmoke() {
            LocalDate threeHundredYearsAgo = LocalDate.now().minusYears(300);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, saveLater(threeHundredYearsAgo)));
            assertEquals(
                    "Date of birth cannot be more than " + IdentityOnboardingService.MAX_AGE + " years ago",
                    ex.getMessage());
        }

        @Test
        @DisplayName("CONTINUE with centuries-old DOB rejected before completion")
        void continueRejectsCenturiesOldDob() {
            assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user,
                            request(IdentityOnboardingService.ACTION_CONTINUE,
                                    LocalDate.now().minusYears(300))));
            assertFalse(user.is18OrOlder());
            assertNull(profile.getIdentityPage1CompletedAt());
        }
    }

    @Nested
    @DisplayName("Accept branches / boundaries")
    class AcceptBranches {

        @Test
        @DisplayName("exactly MIN_AGE accepted")
        void acceptsExactMinAge() {
            LocalDate dob = LocalDate.now().minusYears(IdentityOnboardingService.MIN_AGE);
            var res = service.saveIdentity(user,
                    request(IdentityOnboardingService.ACTION_CONTINUE, dob));
            assertTrue(res.identityPage1Complete());
            assertTrue(user.is18OrOlder());
            assertEquals(dob, profile.getDateOfBirth());
        }

        @Test
        @DisplayName("exactly MAX_AGE accepted")
        void acceptsExactMaxAge() {
            LocalDate dob = LocalDate.now().minusYears(IdentityOnboardingService.MAX_AGE);
            var res = service.saveIdentity(user,
                    request(IdentityOnboardingService.ACTION_CONTINUE, dob));
            assertTrue(res.identityPage1Complete());
            assertTrue(user.is18OrOlder());
            assertEquals(dob, profile.getDateOfBirth());
        }

        @Test
        @DisplayName("MAX_AGE - 1 accepted")
        void acceptsJustUnderMaxAge() {
            LocalDate dob = LocalDate.now().minusYears(IdentityOnboardingService.MAX_AGE - 1);
            assertDoesNotThrow(() -> service.saveIdentity(user, saveLater(dob)));
            assertTrue(user.is18OrOlder());
        }

        @Test
        @DisplayName("typical adult DOB accepted")
        void acceptsTypicalAdultDob() {
            LocalDate dob = LocalDate.of(1990, 6, 15);
            assertDoesNotThrow(() -> service.saveIdentity(user, saveLater(dob)));
            assertTrue(user.is18OrOlder());
            assertEquals(dob, profile.getDateOfBirth());
        }

        @Test
        @DisplayName("SAVE_LATER with null DOB skips age checks")
        void nullDobSkipsAgeValidationOnSaveLater() {
            assertDoesNotThrow(() -> service.saveIdentity(user, saveLater(null)));
            assertFalse(user.is18OrOlder());
        }
    }

    @Nested
    @DisplayName("Smoke: open DOB → extreme past → save")
    class DefectSmoke {

        @Test
        @DisplayName("300 years ago cannot complete identity CONTINUE")
        void smokeExtremePastCannotContinue() {
            IdentityBackgroundRequest extreme = request(
                    IdentityOnboardingService.ACTION_CONTINUE,
                    LocalDate.now().minusYears(300));

            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, extreme));

            assertTrue(ex.getMessage().contains(String.valueOf(IdentityOnboardingService.MAX_AGE)));
            assertNotEquals(OnboardingSteps.PERSONALITY_IN_PROGRESS, profile.getOnboardingStep());
        }

        @Test
        @DisplayName("reasonable elderly DOB can complete identity CONTINUE")
        void smokeReasonableElderlyCanContinue() {
            IdentityBackgroundRequest elderly = request(
                    IdentityOnboardingService.ACTION_CONTINUE,
                    LocalDate.now().minusYears(95));

            var res = service.saveIdentity(user, elderly);
            assertTrue(res.identityPage1Complete());
            assertEquals(OnboardingSteps.PERSONALITY_IN_PROGRESS, profile.getOnboardingStep());
        }
    }

    @Nested
    @DisplayName("validateAndApply remaining name/DOB branches (≥95%)")
    class ValidateAndApplyBranchGaps {

        @Test
        void continueRejectsMissingFirstNameOnly() {
            IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                    IdentityOnboardingService.ACTION_CONTINUE,
                    null, null, null, "Lovelace", null, null,
                    LocalDate.of(1990, 1, 1), null, null, null,
                    null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, req));
            assertTrue(ex.getMessage().toLowerCase().contains("firstname"));
        }

        @Test
        void continueRejectsMissingLastNameOnly() {
            IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                    IdentityOnboardingService.ACTION_CONTINUE,
                    null, "Ada", null, null, null, null,
                    LocalDate.of(1990, 1, 1), null, null, null,
                    null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, req));
            assertTrue(ex.getMessage().toLowerCase().contains("lastname"));
        }

        @Test
        void continueRejectsMissingDobWhenStrict() {
            CurrentResidenceDto residence = new CurrentResidenceDto(
                    "1 Main St", null, null, "Austin", "TX", "78701", "US",
                    "RENT", 1, 2020, null, "MAYBE", null, List.of()
            );
            RelationshipDto relationship = new RelationshipDto(
                    "NEVER_MARRIED", null, null, null, null, null, null, null, null, null
            );
            IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                    IdentityOnboardingService.ACTION_CONTINUE,
                    "Ms.", "Ada", null, "Lovelace", null, null,
                    null, "She/Her", "Woman", "MATCHES",
                    null, null, null, null, "EMAIL", "ANY",
                    residence, null, null, null, relationship, null, null, null, null, null, null, null,
                    null, null, null);
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, req));
            assertTrue(ex.getMessage().toLowerCase().contains("date of birth"));
        }

        @Test
        void saveLaterKeepsExistingDobWhenNullSent() {
            profile.setDateOfBirth(LocalDate.of(1991, 3, 3));
            profile.setGenderShownToMatches("PRIVATE");
            assertDoesNotThrow(() -> service.saveIdentity(user, saveLater(null)));
            assertEquals(LocalDate.of(1991, 3, 3), profile.getDateOfBirth());
            assertEquals("PRIVATE", profile.getGenderShownToMatches());
        }

        @Test
        void saveLaterDefaultsGenderVisibilityWhenUnset() {
            profile.setGenderShownToMatches(null);
            assertDoesNotThrow(() -> service.saveIdentity(user, saveLater(null)));
            assertEquals("MATCHES", profile.getGenderShownToMatches());
        }

        @Test
        void middleNameOnlyChangeLocksLegalName() {
            user.setFirstName("Ada");
            user.setLastName("Lovelace");
            user.setMiddleName(null);
            user.setLegalNameChangeUsed(false);
            IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                    IdentityOnboardingService.ACTION_SAVE_LATER,
                    null, "Ada", "Marie", "Lovelace", null, null,
                    null, null, null, null,
                    null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
            service.saveIdentity(user, req);
            assertEquals("Marie", user.getMiddleName());
            assertTrue(user.isLegalNameChangeUsed());
        }
    }
}
