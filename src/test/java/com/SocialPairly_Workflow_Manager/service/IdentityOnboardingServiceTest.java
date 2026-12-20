package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.constants.OnboardingSteps;
import com.SocialPairly_Workflow_Manager.dto.IdentityBackgroundRequest;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.CivilJudgmentDto;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.CurrentResidenceDto;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.EducationDto;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.RelationshipDto;
import com.SocialPairly_Workflow_Manager.entity.*;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.exception.UnprocessableEntityException;
import com.SocialPairly_Workflow_Manager.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IdentityOnboardingServiceTest {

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
                userRepository,
                profileRepository,
                refCountryRepository,
                backgroundRepository,
                lifeProfileRepository,
                complianceRepository,
                blobRepository,
                objectMapper,
                "+91"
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
        lenient().when(complianceRepository.save(any(UserIdentityCompliance.class))).thenAnswer(inv -> {
            UserIdentityCompliance c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(10L);
            }
            lenient().when(complianceRepository.findByUserId(1L)).thenReturn(Optional.of(c));
            return c;
        });
    }

    @Test
    void continueRejectsUnderage() {
        IdentityBackgroundRequest req = baseRequest(
                IdentityOnboardingService.ACTION_CONTINUE,
                LocalDate.now().minusYears(16)
        );
        assertThrows(UnprocessableEntityException.class, () -> service.saveIdentity(user, req));
    }

    @Test
    void continueRejectsDobBeyondMaxAge() {
        IdentityBackgroundRequest req = baseRequest(
                IdentityOnboardingService.ACTION_CONTINUE,
                LocalDate.now().minusYears(IdentityOnboardingService.MAX_AGE + 1)
        );
        BadRequestException ex = assertThrows(BadRequestException.class, () -> service.saveIdentity(user, req));
        assertTrue(ex.getMessage().contains(String.valueOf(IdentityOnboardingService.MAX_AGE)));
    }

    @Test
    void continueRejectsDobThreeHundredYearsAgo() {
        IdentityBackgroundRequest req = baseRequest(
                IdentityOnboardingService.ACTION_CONTINUE,
                LocalDate.now().minusYears(300)
        );
        BadRequestException ex = assertThrows(BadRequestException.class, () -> service.saveIdentity(user, req));
        assertEquals(
                "Date of birth cannot be more than " + IdentityOnboardingService.MAX_AGE + " years ago",
                ex.getMessage());
    }

    @Test
    void continueAcceptsExactMaxAgeDob() {
        LocalDate dob = LocalDate.now().minusYears(IdentityOnboardingService.MAX_AGE);
        IdentityBackgroundRequest req = baseRequest(IdentityOnboardingService.ACTION_CONTINUE, dob);
        var res = service.saveIdentity(user, req);
        assertTrue(res.identityPage1Complete());
        assertTrue(user.is18OrOlder());
        assertEquals(dob, profile.getDateOfBirth());
    }

    @Test
    void continueAcceptsExactMinAgeDob() {
        LocalDate dob = LocalDate.now().minusYears(IdentityOnboardingService.MIN_AGE);
        IdentityBackgroundRequest req = baseRequest(IdentityOnboardingService.ACTION_CONTINUE, dob);
        var res = service.saveIdentity(user, req);
        assertTrue(res.identityPage1Complete());
        assertTrue(user.is18OrOlder());
    }

    @Test
    void continueAcceptsLeapYearDobAndMarksComplete() {
        IdentityBackgroundRequest req = baseRequest(
                IdentityOnboardingService.ACTION_CONTINUE,
                LocalDate.of(2000, 2, 29)
        );
        var res = service.saveIdentity(user, req);
        assertTrue(res.identityPage1Complete());
        assertEquals(OnboardingSteps.PERSONALITY_IN_PROGRESS, profile.getOnboardingStep());
        assertNotNull(profile.getIdentityPage1CompletedAt());
        assertTrue(user.is18OrOlder());
    }

    @Test
    void saveLaterDoesNotRequireDob() {
        IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                "Ms.", "Ada", null, "Lovelace", null, "Addie",
                null, "She/Her", "Woman", "MATCHES",
                null, null, null, null, "EMAIL", "MORNING",
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        var res = service.saveIdentity(user, req);
        assertFalse(res.identityPage1Complete());
        assertEquals(OnboardingSteps.IDENTITY_IN_PROGRESS, profile.getOnboardingStep());
        assertEquals("Addie", user.getPreferredName());
        assertEquals("Ada", user.getFirstName());
    }

    @Test
    void rejectsInvalidNameCharacters() {
        IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_CONTINUE,
                null, "Ada123", null, "Lovelace", null, null,
                LocalDate.of(1990, 1, 1), null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        assertThrows(BadRequestException.class, () -> service.saveIdentity(user, req));
    }

    @Test
    void preferredNameDoesNotOverwriteLegalFirst() {
        user.setFirstName("Ada");
        IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, "Addie",
                null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        service.saveIdentity(user, req);
        assertEquals("Ada", user.getFirstName());
        assertEquals("Addie", user.getPreferredName());
    }

    private static IdentityBackgroundRequest nameOnlyRequest(String first, String middle, String last) {
        return new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, first, middle, last, null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static IdentityBackgroundRequest educationRequest(EducationDto education) {
        return new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, List.of(education), null, null, null, null, null, null, null, null);
    }

    @Test
    void civilJudgmentApproxYear1900IsRejected() {
        profile.setDateOfBirth(LocalDate.of(1990, 1, 1));
        CivilJudgmentDto civil = new CivilJudgmentDto("YES", "Fraud", "TX", 1900, false, "old");
        IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, civil, null, null, null, null);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, req));
        assertTrue(ex.getMessage().contains("civilJudgment.approxYear"));
        assertTrue(ex.getMessage().contains("between"));
    }

    @Test
    void civilJudgmentOversizedCategoriesRejected() {
        profile.setDateOfBirth(LocalDate.of(1990, 1, 1));
        CivilJudgmentDto civil = new CivilJudgmentDto(
                "YES", "x".repeat(256), "TX", 2015, false, null);
        IdentityBackgroundRequest req = new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, civil, null, null, null, null);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, req));
        assertTrue(ex.getMessage().contains("categories"));
    }

    @Test
    void educationStartInBirthYearIsRejected() {
        profile.setDateOfBirth(LocalDate.of(2000, 1, 15));
        EducationDto edu = new EducationDto(
                null, "HIGH_SCHOOL", null, null, "Test School",
                null, null, null, 2000, null, 2005, false, null, null, null);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, educationRequest(edu)));

        assertTrue(ex.getMessage().contains("at least "
                + IdentityOnboardingService.MIN_EDUCATION_START_AGE_YEARS
                + " years after date of birth"));
    }

    @Test
    void educationGraduationEqualToStartIsRejected() {
        profile.setDateOfBirth(LocalDate.of(1990, 6, 1));
        EducationDto sameYear = new EducationDto(
                null, "BACHELOR", "BS", "CS", "MIT",
                null, "US", null, 2010, null, 2010, false, null, null, null);

        BadRequestException yearEx = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, educationRequest(sameYear)));
        assertTrue(yearEx.getMessage().contains("after start year"));

        EducationDto sameMonth = new EducationDto(
                null, "BACHELOR", "BS", "CS", "MIT",
                null, "US", 6, 2010, 6, 2010, false, null, null, null);

        BadRequestException monthEx = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, educationRequest(sameMonth)));
        assertTrue(monthEx.getMessage().contains("after start date"));
    }

    @Test
    void legalNameFirstChangeIsAllowedAndRecorded() {
        user.setFirstName("Ada");
        user.setMiddleName(null);
        user.setLastName("Lovelace");

        var res = service.saveIdentity(user, nameOnlyRequest("Augusta", "Ada", "King"));

        assertEquals("Augusta", user.getFirstName());
        assertEquals("Ada", user.getMiddleName());
        assertEquals("King", user.getLastName());
        assertTrue(user.isLegalNameChangeUsed());
        assertNotNull(user.getLegalNameChangedAt());
        assertTrue(res.legalNameChangeUsed());
    }

    @Test
    void legalNameSecondChangeIsRejected() {
        user.setFirstName("Augusta");
        user.setMiddleName("Ada");
        user.setLastName("King");
        user.setLegalNameChangeUsed(true);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, nameOnlyRequest("Augusta", null, "King")));

        assertEquals(IdentityOnboardingService.LEGAL_NAME_LOCKED_MESSAGE, ex.getMessage());
        assertEquals("Ada", user.getMiddleName());
    }

    @Test
    void legalNameUnchangedResaveAllowedAfterLock() {
        user.setFirstName("Augusta");
        user.setMiddleName("Ada");
        user.setLastName("King");
        user.setLegalNameChangeUsed(true);

        assertDoesNotThrow(() -> service.saveIdentity(user, nameOnlyRequest(" Augusta ", "Ada", "King")));
        assertEquals("Augusta", user.getFirstName());
    }

    private static IdentityBackgroundRequest primaryPhoneRequest(String primaryPhone) {
        return phoneRequest(primaryPhone, null);
    }

    private static IdentityBackgroundRequest phoneRequest(String primaryPhone, String secondaryPhone) {
        return new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, null,
                null, null, null, null,
                null, primaryPhone, secondaryPhone, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static IdentityBackgroundRequest pronounsRequest(String pronouns) {
        return new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, null,
                null, pronouns, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void pronounsAcceptPresetAndCustomSelfDescribeText() {
        service.saveIdentity(user, pronounsRequest("They/Them"));
        assertEquals("They/Them", profile.getPronouns());

        service.saveIdentity(user, pronounsRequest("Xe/Xem"));
        assertEquals("Xe/Xem", profile.getPronouns());

        // Legacy rows that stored the sentinel itself remain valid.
        service.saveIdentity(user, pronounsRequest("Self-describe"));
        assertEquals("Self-describe", profile.getPronouns());
    }

    @Test
    void pronounsRejectInvalidCustomText() {
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, pronounsRequest("!!!")));
        assertTrue(ex.getMessage().toLowerCase().contains("pronouns"), ex.getMessage());

        assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, pronounsRequest("x".repeat(41))));
    }

    @Test
    void secondaryPhoneAcceptsUsNumbers() {
        service.saveIdentity(user, phoneRequest(null, "+1-4155550123"));
        assertEquals("+1-4155550123", user.getSecondaryPhone());

        service.saveIdentity(user, phoneRequest(null, "(415) 555-0199"));
        assertEquals("+1-4155550199", user.getSecondaryPhone());

        service.saveIdentity(user, phoneRequest(null, "+14155550177"));
        assertEquals("+1-4155550177", user.getSecondaryPhone());
    }

    @Test
    void secondaryPhoneRejectsNonUsNumbers() {
        for (String bad : new String[] {"+91-9876543210", "+44-7911123456", "+919876543210", "12345"}) {
            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.saveIdentity(user, phoneRequest(null, bad)),
                    "expected rejection for " + bad);
            assertTrue(ex.getMessage().contains("US phone number"), ex.getMessage());
        }
    }

    @Test
    void primaryPhoneRejectsNewNonUsNumber() {
        user.setPhoneNumber("oauth:1a2b3c");

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, primaryPhoneRequest("+91-9123456789")));

        assertTrue(ex.getMessage().contains("US phone number"));
        assertEquals("oauth:1a2b3c", user.getPhoneNumber());
    }

    @Test
    void primaryPhoneAcceptsNewUsNumber() {
        user.setPhoneNumber("oauth:1a2b3c");

        service.saveIdentity(user, primaryPhoneRequest("+1-4155550123"));

        assertEquals("+1-4155550123", user.getPhoneNumber());
    }

    @Test
    void primaryPhoneCannotReplaceEstablishedNumberFromIdentityForm() {
        user.setPhoneVerified(true);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.saveIdentity(user, primaryPhoneRequest("9123456789")));

        assertEquals(IdentityOnboardingService.PRIMARY_PHONE_LOCKED_MESSAGE, ex.getMessage());
        assertEquals("+919876543210", user.getPhoneNumber());
        assertTrue(user.isPhoneVerified());
    }

    @Test
    void primaryPhoneSameNumberInOtherFormatKeepsVerification() {
        user.setPhoneVerified(true);

        assertDoesNotThrow(() -> service.saveIdentity(user, primaryPhoneRequest("+91-9876543210")));

        assertEquals("+919876543210", user.getPhoneNumber());
        assertTrue(user.isPhoneVerified());
    }

    @Test
    void primaryPhoneCanBeAddedWhenOnlyPlaceholderExists() {
        user.setPhoneNumber("oauth:1a2b3c");

        service.saveIdentity(user, primaryPhoneRequest("9123456789"));

        assertEquals("+1-9123456789", user.getPhoneNumber());
        assertFalse(user.isPhoneVerified());
    }

    @Test
    void citizenResidencyRequiresMatchingNationality() {
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> IdentityOnboardingService.validateNationalityImmigrationConsistency(
                        "US", "CITIZEN", null, Set.of("IN")));
        assertTrue(ex.getMessage().contains("Citizen"));
        assertDoesNotThrow(() -> IdentityOnboardingService.validateNationalityImmigrationConsistency(
                "US", "CITIZEN", "NO", Set.of("IN", "US")));
    }

    @Test
    void nonCitizenResidencyRejectedWhenHoldingResidenceNationality() {
        assertThrows(BadRequestException.class,
                () -> IdentityOnboardingService.validateNationalityImmigrationConsistency(
                        "IN", "WORK_AUTHORIZED", null, Set.of("IN")));
        assertDoesNotThrow(() -> IdentityOnboardingService.validateNationalityImmigrationConsistency(
                "US", "WORK_AUTHORIZED", "YES", Set.of("IN")));
    }

    @Test
    void citizenCannotRequireSponsorship() {
        assertThrows(BadRequestException.class,
                () -> IdentityOnboardingService.validateNationalityImmigrationConsistency(
                        null, "CITIZEN", "YES", Set.of()));
    }

    @Test
    void consistencySkippedWhenNoNationalityOrPreferNotToSay() {
        assertDoesNotThrow(() -> IdentityOnboardingService.validateNationalityImmigrationConsistency(
                "US", "CITIZEN", null, Set.of()));
        assertDoesNotThrow(() -> IdentityOnboardingService.validateNationalityImmigrationConsistency(
                "US", "PREFER_NOT_TO_SAY", "YES", Set.of("US")));
    }

    @Test
    void saveWithoutConsentAllowedInPhase1() {
        lenient().when(complianceRepository.findByUserId(1L)).thenReturn(Optional.empty());
        IdentityBackgroundRequest req = baseRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null
        );
        var res = assertDoesNotThrow(() -> service.saveIdentity(user, req));
        assertNotNull(res);
        assertEquals(OnboardingSteps.IDENTITY_IN_PROGRESS, profile.getOnboardingStep());
    }

    @Test
    void continueWithoutConsentAllowedInPhase1() {
        lenient().when(complianceRepository.findByUserId(1L)).thenReturn(Optional.empty());
        IdentityBackgroundRequest req = baseRequest(
                IdentityOnboardingService.ACTION_CONTINUE,
                LocalDate.of(1990, 1, 1)
        );
        var res = service.saveIdentity(user, req);
        assertTrue(res.identityPage1Complete());
    }

    @Test
    void invalidSsnRejected() {
        IdentityBackgroundRequest req = baseRequestWithSsn(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null,
                "12-34-5678"
        );
        assertThrows(BadRequestException.class, () -> service.saveIdentity(user, req));
    }

    @Test
    void validSsnPersistedAndMaskedOnRead() {
        IdentityBackgroundRequest req = baseRequestWithSsn(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null,
                "123456789"
        );
        var res = service.saveIdentity(user, req);
        ArgumentCaptor<UserIdentityCompliance> captor = ArgumentCaptor.forClass(UserIdentityCompliance.class);
        verify(complianceRepository, atLeastOnce()).save(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(c -> "123-45-6789".equals(c.getSsn())));
        assertNotNull(res.verificationSummary());
        assertEquals("***-**-6789", res.verificationSummary().ssn());
    }

    @Test
    void dlUploadSetsFrontDocumentFk() {
        when(blobRepository.save(any(UserIdentityComplianceBlob.class))).thenAnswer(inv -> {
            UserIdentityComplianceBlob d = inv.getArgument(0);
            d.setId(55L);
            if (d.getCreatedAt() == null) {
                d.setCreatedAt(LocalDateTime.now());
            }
            return d;
        });
        MockMultipartFile file = new MockMultipartFile(
                "file", "dl.jpg", "image/jpeg", new byte[]{1, 2, 3}
        );
        var result = service.uploadDocument(user, file, "DL_FRONT");
        assertEquals(55L, result.get("id"));
        assertEquals("DL_FRONT", result.get("docPurpose"));

        ArgumentCaptor<UserIdentityCompliance> captor = ArgumentCaptor.forClass(UserIdentityCompliance.class);
        verify(complianceRepository, atLeastOnce()).save(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(c -> Long.valueOf(55L).equals(c.getIdFrontBlobId())));
        assertEquals(Boolean.TRUE, result.get("storedAsDbBlob"));
        assertEquals(3, result.get("byteLength"));
    }

    @Test
    void uploadInfersJpegFromFilenameWhenContentTypeMissing() {
        when(blobRepository.save(any(UserIdentityComplianceBlob.class))).thenAnswer(inv -> {
            UserIdentityComplianceBlob d = inv.getArgument(0);
            d.setId(57L);
            if (d.getCreatedAt() == null) {
                d.setCreatedAt(LocalDateTime.now());
            }
            assertNotNull(d.getStorageBlob());
            assertEquals(3, d.getStorageBlob().length);
            assertEquals("image/jpeg", d.getContentType());
            return d;
        });
        MockMultipartFile file = new MockMultipartFile(
                "file", "license.jpg", "application/octet-stream", new byte[]{1, 2, 3}
        );
        var result = service.uploadDocument(user, file, "DL_FRONT");
        assertEquals("image/jpeg", result.get("contentType"));
        assertEquals(Boolean.TRUE, result.get("storedAsDbBlob"));
    }

    @Test
    void passportUploadSetsPrimaryIdFrontBlobFk() {
        when(blobRepository.save(any(UserIdentityComplianceBlob.class))).thenAnswer(inv -> {
            UserIdentityComplianceBlob d = inv.getArgument(0);
            d.setId(58L);
            if (d.getCreatedAt() == null) {
                d.setCreatedAt(LocalDateTime.now());
            }
            return d;
        });
        MockMultipartFile file = new MockMultipartFile(
                "file", "passport.png", "image/png", new byte[]{1, 2, 3}
        );
        var result = service.uploadDocument(user, file, "PASSPORT");
        assertEquals("PASSPORT", result.get("docPurpose"));
        ArgumentCaptor<UserIdentityCompliance> captor = ArgumentCaptor.forClass(UserIdentityCompliance.class);
        verify(complianceRepository, atLeastOnce()).save(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(c -> Long.valueOf(58L).equals(c.getIdFrontBlobId())));
    }

    @Test
    void legacyIdFrontKeepsPurposeAndSetsFrontDocumentFk() {
        when(blobRepository.save(any(UserIdentityComplianceBlob.class))).thenAnswer(inv -> {
            UserIdentityComplianceBlob d = inv.getArgument(0);
            d.setId(56L);
            if (d.getCreatedAt() == null) {
                d.setCreatedAt(LocalDateTime.now());
            }
            return d;
        });
        MockMultipartFile file = new MockMultipartFile(
                "file", "id.png", "image/png", new byte[]{1, 2, 3}
        );
        var result = service.uploadDocument(user, file, "ID_FRONT");
        assertEquals("ID_FRONT", result.get("docPurpose"));

        ArgumentCaptor<UserIdentityCompliance> captor = ArgumentCaptor.forClass(UserIdentityCompliance.class);
        verify(complianceRepository, atLeastOnce()).save(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(c -> Long.valueOf(56L).equals(c.getIdFrontBlobId())));
    }

    @Test
    void streamDocumentForbiddenForOtherUser() {
        User owner = new User();
        owner.setId(2L);
        owner.setRole(Role.USER);
        UserIdentityCompliance ownerCompliance = new UserIdentityCompliance();
        ownerCompliance.setId(77L);
        ownerCompliance.setUser(owner);
        UserIdentityComplianceBlob blob = new UserIdentityComplianceBlob();
        blob.setId(99L);
        blob.setCompliance(ownerCompliance);
        blob.setContentType("image/jpeg");
        blob.setStorageBlob(new byte[]{9});
        when(blobRepository.findById(99L)).thenReturn(Optional.of(blob));

        assertThrows(ResourceNotFoundException.class, () -> service.streamDocument(user, 99L));
    }

    @Test
    void listIdentityDocumentsForAdminGroupsByUser() {
        User owner = new User();
        owner.setId(38L);
        owner.setFirstName("Doc");
        owner.setLastName("Tester");
        owner.setEmail("doc@example.com");
        owner.setRole(Role.USER);
        UserIdentityCompliance compliance = new UserIdentityCompliance();
        compliance.setId(9L);
        compliance.setUser(owner);
        compliance.setIdDocumentType("DRIVER_LICENSE");
        compliance.setIdDocumentNumber("D1234567");
        UserIdentityComplianceBlob front = new UserIdentityComplianceBlob();
        front.setId(3L);
        front.setDocPurpose("DL_FRONT");
        front.setContentType("image/png");
        front.setFileSizeKb(81);
        front.setCreatedAt(LocalDateTime.now());
        front.setCompliance(compliance);
        UserIdentityComplianceBlob back = new UserIdentityComplianceBlob();
        back.setId(4L);
        back.setDocPurpose("DL_BACK");
        back.setContentType("image/png");
        back.setFileSizeKb(160);
        back.setCreatedAt(LocalDateTime.now());
        back.setCompliance(compliance);
        when(blobRepository.findAllForAdminByPurposes(any())).thenReturn(List.of(front, back));

        var grouped = service.listIdentityDocumentsForAdmin();
        assertEquals(1, grouped.size());
        assertEquals(38L, grouped.get(0).userId());
        assertEquals("Doc Tester", grouped.get(0).displayName());
        assertEquals("doc@example.com", grouped.get(0).email());
        assertEquals("DRIVER_LICENSE", grouped.get(0).idDocumentType());
        assertTrue(grouped.get(0).idDocumentNumberMasked().endsWith("4567"));
        assertEquals(2, grouped.get(0).documents().size());
        assertTrue(grouped.get(0).documents().get(0).streamUrl().contains("/documents/3/stream")
                || grouped.get(0).documents().get(1).streamUrl().contains("/documents/3/stream"));
    }

    @Test
    void adminDeleteIdentityDocumentClearsPointersAndDeletesBlob() {
        User owner = new User();
        owner.setId(40L);
        owner.setRole(Role.USER);
        User admin = new User();
        admin.setId(1L);
        admin.setRole(Role.ADMIN);

        UserIdentityCompliance compliance = new UserIdentityCompliance();
        compliance.setId(11L);
        compliance.setUser(owner);
        compliance.setIdFrontBlobId(3L);
        compliance.setDocumentsMeta("[{\"id\":3,\"docPurpose\":\"DL_FRONT\"}]");

        UserIdentityComplianceBlob front = new UserIdentityComplianceBlob();
        front.setId(3L);
        front.setDocPurpose("DL_FRONT");
        front.setCompliance(compliance);

        when(blobRepository.findById(3L)).thenReturn(Optional.of(front));
        when(complianceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.adminDeleteIdentityDocument(3L, "Mistaken upload", admin);

        verify(blobRepository).delete(front);
        assertNull(compliance.getIdFrontBlobId());
        verify(complianceRepository, atLeastOnce()).save(compliance);
    }

    @Test
    void resolveIdImageContentTypeInfersFromFilenameAndMagic() {
        assertEquals("image/jpeg",
                IdentityOnboardingService.resolveIdImageContentType("a.jpg", "application/octet-stream", new byte[]{1}));
        assertEquals("image/png",
                IdentityOnboardingService.resolveIdImageContentType(null, "application/octet-stream",
                        new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0, 0, 0, 0}));
        assertEquals("image/jpeg",
                IdentityOnboardingService.resolveIdImageContentType(null, "image/jpeg", new byte[]{1}));
    }

    @Test
    void normalizeSsnFormatsDigits() {
        assertEquals("123-45-6789", IdentityOnboardingService.normalizeSsn("123456789"));
        assertEquals("123-45-6789", IdentityOnboardingService.normalizeSsn("123-45-6789"));
    }

    private IdentityBackgroundRequest baseRequest(String action, LocalDate dob) {
        return baseRequestWithSsn(action, dob, null);
    }

    private IdentityBackgroundRequest baseRequestWithSsn(String action, LocalDate dob, String ssn) {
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
                ssn, null, null);
    }
}
