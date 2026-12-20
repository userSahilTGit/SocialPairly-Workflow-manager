package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.IdentityBackgroundRequest;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.CivilJudgmentDto;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.NationalityDto;
import com.SocialPairly_Workflow_Manager.entity.Role;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserIdentityBackground;
import com.SocialPairly_Workflow_Manager.entity.UserIdentityCompliance;
import com.SocialPairly_Workflow_Manager.entity.UserIdentityComplianceBlob;
import com.SocialPairly_Workflow_Manager.entity.UserLifeProfile;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.RefCountryRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityBackgroundRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityComplianceBlobRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityComplianceRepository;
import com.SocialPairly_Workflow_Manager.repository.UserLifeProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdentityRemainingBranchCoverageTest {

    @Mock UserRepository userRepository;
    @Mock UserProfileRepository profileRepository;
    @Mock RefCountryRepository refCountryRepository;
    @Mock UserIdentityBackgroundRepository backgroundRepository;
    @Mock UserLifeProfileRepository lifeProfileRepository;
    @Mock UserIdentityComplianceRepository complianceRepository;
    @Mock UserIdentityComplianceBlobRepository blobRepository;

    IdentityOnboardingService service;
    User user;

    @BeforeEach
    void setUp() {
        service = new IdentityOnboardingService(
                userRepository, profileRepository, refCountryRepository,
                backgroundRepository, lifeProfileRepository, complianceRepository,
                blobRepository, new ObjectMapper(), "+91");
        user = new User();
        user.setId(1L);
        user.setFirstName("Ada");
        user.setLastName("Lovelace");
        user.setRole(Role.USER);
        lenient().when(complianceRepository.findByUserId(1L)).thenReturn(Optional.empty());
        lenient().when(complianceRepository.save(any(UserIdentityCompliance.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(lifeProfileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        lenient().when(lifeProfileRepository.save(any(UserLifeProfile.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(backgroundRepository.findByUserId(1L)).thenReturn(Optional.empty());
        lenient().when(backgroundRepository.save(any(UserIdentityBackground.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void adminDeleteIdentityDocumentCoversValidationAndPointerBranches() {
        User admin = new User();
        admin.setId(9L);
        assertThrows(BadRequestException.class, () -> service.adminDeleteIdentityDocument(null, "reason", admin));
        assertThrows(BadRequestException.class, () -> service.adminDeleteIdentityDocument(1L, "  ", admin));
        assertThrows(BadRequestException.class, () -> service.adminDeleteIdentityDocument(1L, "x".repeat(501), admin));

        when(blobRepository.findById(44L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.adminDeleteIdentityDocument(44L, "fake", admin));

        UserIdentityComplianceBlob selfie = blob(44L, "SELFIE", null);
        when(blobRepository.findById(44L)).thenReturn(Optional.of(selfie));
        assertThrows(BadRequestException.class, () -> service.adminDeleteIdentityDocument(44L, "fake", admin));

        UserIdentityComplianceBlob orphan = blob(45L, "DL_FRONT", null);
        when(blobRepository.findById(45L)).thenReturn(Optional.of(orphan));
        assertThrows(ResourceNotFoundException.class, () -> service.adminDeleteIdentityDocument(45L, "fake", admin));

        UserIdentityCompliance compliance = new UserIdentityCompliance();
        compliance.setUser(user);
        compliance.setIdFrontBlobId(50L);
        compliance.setIdBackBlobId(50L);
        compliance.setDocumentsMeta("[{\"id\":50},{\"id\":\"51\"},{\"id\":\"nope\"},{\"id\":null},{\"other\":1}]");
        UserIdentityComplianceBlob front = blob(50L, "DL_FRONT", compliance);
        when(blobRepository.findById(50L)).thenReturn(Optional.of(front));
        service.adminDeleteIdentityDocument(50L, "wrong photo", null);
        assertNull(compliance.getIdFrontBlobId());
        assertNull(compliance.getIdBackBlobId());

        UserIdentityCompliance backOnly = new UserIdentityCompliance();
        backOnly.setUser(user);
        backOnly.setIdFrontBlobId(1L);
        backOnly.setIdBackBlobId(60L);
        backOnly.setDocumentsMeta("[]");
        UserIdentityComplianceBlob back = blob(60L, "ID_BACK", backOnly);
        when(blobRepository.findById(60L)).thenReturn(Optional.of(back));
        service.adminDeleteIdentityDocument(60L, "retake", admin);
        assertEquals(1L, backOnly.getIdFrontBlobId());
        assertNull(backOnly.getIdBackBlobId());
    }

    @Test
    void dateOfBirthEducationAndApproxYearBranches() {
        assertNull(ReflectionTestUtils.invokeMethod(service, "dateOfBirthFor", new Object[]{null}));
        User noId = new User();
        assertNull(ReflectionTestUtils.invokeMethod(service, "dateOfBirthFor", noId));

        UserProfile attached = new UserProfile();
        attached.setDateOfBirth(LocalDate.of(1990, 5, 1));
        user.setProfile(attached);
        assertEquals(LocalDate.of(1990, 5, 1), ReflectionTestUtils.invokeMethod(service, "dateOfBirthFor", user));

        user.setProfile(new UserProfile());
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        assertNull(ReflectionTestUtils.invokeMethod(service, "dateOfBirthFor", user));

        UserProfile stored = new UserProfile();
        stored.setDateOfBirth(LocalDate.of(1988, 1, 2));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(stored));
        assertEquals(LocalDate.of(1988, 1, 2), ReflectionTestUtils.invokeMethod(service, "dateOfBirthFor", user));

        int year = Year.now().getValue();
        ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "startYear", null, year, 1990, true);
        assertThrows(BadRequestException.class, () ->
                ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "startYear", 1899, year, 1990, true));
        assertThrows(BadRequestException.class, () ->
                ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "startYear", year + 1, year, 1990, true));
        assertThrows(BadRequestException.class, () ->
                ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "startYear", 1992, year, 1990, true));
        ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "startYear", 1995, year, 1990, true);
        ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "startYear", 1995, year, null, true);
        assertThrows(BadRequestException.class, () ->
                ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "graduationYear", 1980, year, 1990, false));
        ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "graduationYear", 1990, year, 1990, false);
        ReflectionTestUtils.invokeMethod(service, "validateEducationYear", "graduationYear", 2000, year, null, false);

        ReflectionTestUtils.invokeMethod(service, "validateOptionalApproxYear", "y", null, LocalDate.of(1990, 1, 1));
        ReflectionTestUtils.invokeMethod(service, "validateOptionalApproxYear", "y", year, null);
        assertThrows(BadRequestException.class, () ->
                ReflectionTestUtils.invokeMethod(service, "validateOptionalApproxYear", "y", 1980, LocalDate.of(1990, 1, 1)));
        assertThrows(BadRequestException.class, () ->
                ReflectionTestUtils.invokeMethod(service, "validateOptionalApproxYear", "y", year + 1, null));
    }

    @Test
    void civilJudgmentNationalityAndNameChangeBranches() {
        user.setProfile(profileWithDob());
        ReflectionTestUtils.invokeMethod(service, "applyCivilJudgment", user,
                new CivilJudgmentDto("YES", "Fraud", "NY", 2010, true, "Settled"));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyCivilJudgment", user,
                new CivilJudgmentDto("YES", "x".repeat(256), "NY", 2010, true, "ok")));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyCivilJudgment", user,
                new CivilJudgmentDto("YES", "ok", "x".repeat(121), 2010, true, "ok")));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyCivilJudgment", user,
                new CivilJudgmentDto("YES", "ok", "NY", 2010, true, "x".repeat(2001))));
        ReflectionTestUtils.invokeMethod(service, "applyCivilJudgment", user,
                new CivilJudgmentDto(null, "  ", "  ", null, null, "  "));

        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyNationality", user,
                new NationalityDto("US", "US", "US", List.of("US"), List.of())));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyNationality", user,
                new NationalityDto("US", "US", "US", List.of("CA", "CA"), List.of())));
        ReflectionTestUtils.invokeMethod(service, "applyNationality", user,
                new NationalityDto("US", "US", "US", List.of("CA"), null));

        ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "applyLegalNameChange",
                user, "Ada", null, "Lovelace");
        ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "applyLegalNameChange",
                user, "Augusta", "M", "Byron");
        user.setLegalNameChangeUsed(true);
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(
                IdentityOnboardingService.class, "applyLegalNameChange", user, "Ann", "M", "Byron"));
    }

    @Test
    void addressHelpersAndDocumentMetaCoverRemainingBranches() {
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(
                IdentityOnboardingService.class, "addressHasIdentity", null, "  ", "", null));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(
                IdentityOnboardingService.class, "addressHasIdentity", "1 Main", null, null, null));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(
                IdentityOnboardingService.class, "addressHasIdentity", null, "Austin", null, null));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(
                IdentityOnboardingService.class, "addressHasIdentity", null, null, "TX", null));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(
                IdentityOnboardingService.class, "addressHasIdentity", null, null, null, "78701"));
        assertNull(ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "trimStatic", new Object[]{null}));
        assertNull(ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "trimStatic", "   "));
        assertEquals("Hi", ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "trimStatic", " Hi "));

        UserIdentityCompliance compliance = new UserIdentityCompliance();
        compliance.setDocumentsMeta(null);
        ReflectionTestUtils.invokeMethod(service, "removeDocumentMetaEntry", compliance, 1L);

        UserIdentityComplianceBlob blob = blob(7L, "DL_FRONT", compliance);
        blob.setContentType(null);
        blob.setCreatedAt(null);
        ReflectionTestUtils.invokeMethod(service, "appendDocumentMeta", compliance, blob);
        blob.setCreatedAt(java.time.LocalDateTime.of(2026, 1, 1, 0, 0));
        ReflectionTestUtils.invokeMethod(service, "appendDocumentMeta", compliance, blob);
    }

    @Test
    void applyHelpersCoverRemainingIdentityBranches() {
        user.setProfile(profileWithDob());

        ReflectionTestUtils.invokeMethod(service, "applyImmigration", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.ImmigrationDto(
                        "US", "CITIZEN", "YES", "NO", "PREFER_NOT_TO_SAY", List.of("CA")));
        ReflectionTestUtils.invokeMethod(service, "applyImmigration", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.ImmigrationDto(
                        null, "  ", null, null, null, null));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyImmigration", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.ImmigrationDto(
                        "US", "NOT_A_STATUS", null, null, null, null)));

        ReflectionTestUtils.invokeMethod(service, "applyRelationship", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.RelationshipDto(
                        "SINGLE", 0, 0, 0, false, false, null, "NO", null, "MONOGAMY"));
        ReflectionTestUtils.invokeMethod(service, "applyRelationship", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.RelationshipDto(
                        "  ", null, 1, null, null, null, null, null, null, "  "));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyRelationship", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.RelationshipDto(
                        "DIVORCED", 1, 2, 0, false, true, 2015, "NO", null, null)));
        UserLifeProfile withKids = new UserLifeProfile();
        withKids.setHasChildren("YES");
        withKids.setChildrenCount(2);
        when(lifeProfileRepository.findByUserId(1L)).thenReturn(Optional.of(withKids));
        ReflectionTestUtils.invokeMethod(service, "applyRelationship", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.RelationshipDto(
                        null, null, null, null, null, null, null, "YES", null, null));
        withKids.setChildrenCount(0);
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyRelationship", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.RelationshipDto(
                        null, null, null, null, null, null, null, "YES", null, null)));

        when(lifeProfileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        ReflectionTestUtils.invokeMethod(service, "applyFamily", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.FamilyDto(
                        "NO", 0, List.of("  ", "0_2"), null, null, "NO", "YES", 0, "NO", "NO", null, null, "1"));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyFamily", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.FamilyDto(
                        "YES", null, null, null, null, null, null, null, null, null, null, null, null)));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyFamily", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.FamilyDto(
                        "YES", 0, null, null, null, null, null, null, null, null, null, null, null)));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyFamily", user,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.FamilyDto(
                        "NO", 11, null, null, null, null, null, null, null, null, null, null, null)));

        UserProfile profile = profileWithDob();
        profile.setEducations(new java.util.ArrayList<>());
        int year = Year.now().getValue();
        var edu = new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.EducationDto(
                null, "BACHELOR", "BS", "CS", "MIT", "Cambridge", "US", 9, year - 8, 5, year - 4, false, null, true, null);
        ReflectionTestUtils.invokeMethod(service, "applyEducations", profile, List.of(
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.EducationDto(
                        null, null, null, null, "  ", null, null, null, null, null, null, null, null, null, null),
                edu
        ), LocalDate.of(1990, 1, 1));
        ReflectionTestUtils.invokeMethod(service, "applyEducations", profile, List.of(
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.EducationDto(
                        null, "BACHELOR", "BS", "CS", "Stanford", "Palo Alto", "US", 9, year - 3, null, null, true, null, true, null)
        ), LocalDate.of(1990, 1, 1));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyEducations", profile, List.of(edu, edu), LocalDate.of(1990, 1, 1)));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyEducations", profile, List.of(
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.EducationDto(
                        null, "BACHELOR", "BS", "CS", "MIT", "Cambridge", "US", 9, 2010, 5, 2010, false, null, true, null)
        ), LocalDate.of(1990, 1, 1)));

        ReflectionTestUtils.invokeMethod(service, "applyCareer", user, profile,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.CareerDto(
                        "EMPLOYEE", "Engineer", "Tech", null, null, null, null, null, 5, null, null, null, null, null, "Acme", true, null));
        ReflectionTestUtils.invokeMethod(service, "applyCareer", user, profile,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.CareerDto(
                        "  ", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyCareer", user, profile,
                new com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.CareerDto(
                        "EMPLOYEE", null, null, null, null, null, null, null, 99, null, null, null, null, null, null, null, null)));

        ReflectionTestUtils.invokeMethod(service, "applyIdDocument", user, null, null);
        ReflectionTestUtils.invokeMethod(service, "applyIdDocument", user, "PASSPORT", "X123");
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyIdDocument", user, "LIBRARY", "1"));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyIdDocument", user, "DRIVER_LICENSE", "bad"));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "applyIdDocument", user, "STATE_ID", "x".repeat(101)));

        assertEquals("123-45-6789", ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "normalizeSsn", "123456789"));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "normalizeSsn", "12"));

        ReflectionTestUtils.invokeMethod(service, "validatePronouns", new Object[]{null});
        ReflectionTestUtils.invokeMethod(service, "validatePronouns", "  ");
        ReflectionTestUtils.invokeMethod(service, "validatePronouns", "She/Her");
        ReflectionTestUtils.invokeMethod(service, "validatePronouns", "Xe");
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "validatePronouns", "!!!"));

        ReflectionTestUtils.invokeMethod(service, "validatePostalCode", null, "12345");
        ReflectionTestUtils.invokeMethod(service, "validatePostalCode", "US", null);
        ReflectionTestUtils.invokeMethod(service, "validatePostalCode", "US", "12345");
        ReflectionTestUtils.invokeMethod(service, "validatePostalCode", "US", "12345-6789");
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "validatePostalCode", "US", "12"));
        when(refCountryRepository.findById("ZZ")).thenReturn(Optional.empty());
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "validatePostalCode", "ZZ", "1"));

        assertNull(ReflectionTestUtils.invokeMethod(service, "optionalPhone", new Object[]{null}));
        assertNotNull(ReflectionTestUtils.invokeMethod(service, "optionalPhone", "+919876543210"));
        assertThrows(BadRequestException.class, () -> ReflectionTestUtils.invokeMethod(service, "optionalPhone", "not-a-phone"));

        @SuppressWarnings("unchecked")
        List<?> emptyLoc = (List<?>) ReflectionTestUtils.invokeMethod(service, "readPreferredFutureLocations", new Object[]{null});
        assertTrue(emptyLoc.isEmpty());
        assertTrue(((List<?>) ReflectionTestUtils.invokeMethod(service, "readPreferredFutureLocations", "  ")).isEmpty());
        assertTrue(((List<?>) ReflectionTestUtils.invokeMethod(service, "readPreferredFutureLocations", "{}")).isEmpty());
        assertFalse(((List<?>) ReflectionTestUtils.invokeMethod(service, "readPreferredFutureLocations",
                "[\"Austin\", {\"state\":\"TX\",\"cities\":[\"Dallas\",\" \"]}]")).isEmpty());

        assertEquals("image/jpeg", ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "resolveIdImageContentType",
                "a.jpg", "application/octet-stream", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}));
        assertEquals("image/png", ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "resolveIdImageContentType",
                "a.png", null, new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0, 0, 0, 0}));
        assertEquals("image/webp", ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "resolveIdImageContentType",
                "a.webp", "", new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'}));
        assertEquals("image/jpeg", ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "resolveIdImageContentType",
                null, null, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}));
        assertEquals("application/octet-stream", ReflectionTestUtils.invokeMethod(IdentityOnboardingService.class, "resolveIdImageContentType",
                null, null, new byte[]{1, 2}));
    }

    @Test
    void saveIdentityLogsNullUserAndUnexpectedRuntimeFailures() {
        IdentityBackgroundRequest invalid = new IdentityBackgroundRequest(
                "NOPE",
                null, "Ada", null, "Lovelace", null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null,                 null, null, null, null, null, null, null, null, null, null, null, null, null);
        assertThrows(BadRequestException.class, () -> service.saveIdentity(null, invalid));

        IdentityBackgroundRequest saveLater = new IdentityBackgroundRequest(
                IdentityOnboardingService.ACTION_SAVE_LATER,
                null, "Ada", null, "Lovelace", null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null,                 null, null, null, null, null, null, null, null, null, null, null, null, null);
        assertThrows(RuntimeException.class, () -> service.saveIdentity(null, saveLater));
        when(userRepository.save(any(User.class))).thenThrow(new IllegalStateException("db"));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(new UserProfile()));
        assertThrows(IllegalStateException.class, () -> service.saveIdentity(user, saveLater));
    }

    private UserProfile profileWithDob() {
        UserProfile profile = new UserProfile();
        profile.setDateOfBirth(LocalDate.of(1990, 1, 1));
        return profile;
    }

    private static UserIdentityComplianceBlob blob(Long id, String purpose, UserIdentityCompliance compliance) {
        UserIdentityComplianceBlob blob = new UserIdentityComplianceBlob();
        blob.setId(id);
        blob.setDocPurpose(purpose);
        blob.setCompliance(compliance);
        return blob;
    }
}
