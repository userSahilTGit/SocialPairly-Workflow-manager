package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.*;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserIdentityBackground;
import com.SocialPairly_Workflow_Manager.entity.UserLifeProfile;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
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
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Coverage for identity validation added for defects 1624 / 1625 / 1627 / 1628.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class IdentityDefectValidationTest {

    @Mock private UserRepository userRepository;
    @Mock private UserProfileRepository profileRepository;
    @Mock private RefCountryRepository countryRepository;
    @Mock private UserIdentityBackgroundRepository backgroundRepository;
    @Mock private UserLifeProfileRepository lifeProfileRepository;
    @Mock private UserIdentityComplianceRepository complianceRepository;
    @Mock private UserIdentityComplianceBlobRepository blobRepository;

    private IdentityOnboardingService service;
    private User user;
    private UserProfile profile;
    private UserIdentityBackground background;
    private UserLifeProfile life;

    @BeforeEach
    void setUp() {
        service = new IdentityOnboardingService(
                userRepository, profileRepository, countryRepository,
                backgroundRepository, lifeProfileRepository, complianceRepository, blobRepository,
                new ObjectMapper(), "+1");

        user = new User();
        user.setId(42L);
        user.setEmail("member@example.com");
        profile = new UserProfile();
        profile.setUser(user);
        profile.setDateOfBirth(LocalDate.of(1990, 1, 1));
        background = new UserIdentityBackground();
        background.setUser(user);
        life = new UserLifeProfile();
        life.setUser(user);

        when(backgroundRepository.findByUserId(42L)).thenReturn(Optional.of(background));
        when(backgroundRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(lifeProfileRepository.findByUserId(42L)).thenReturn(Optional.of(life));
        when(lifeProfileRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void relocateNoClearsPreferredFutureLocations() {
        ReflectionTestUtils.invokeMethod(service, "applyCurrentResidence", user, profile,
                new CurrentResidenceDto(
                        "1 Main", null, null, "Austin", "TX", "78701", "US",
                        "OWN", 1, 2020, null, "NO", 10,
                        List.of(new PreferredFutureLocationDto("Texas", List.of("Austin")))));

        assertEquals("NO", background.getWillingToRelocate());
        String json = background.getPreferredRelocateLocations();
        assertNotNull(json);
        assertTrue(json.replaceAll("\\s", "").contains("[]") || "[]".equals(json.trim()));
    }

    @Test
    void previousAddressMatchingCurrentIsRejected() {
        background.setLine1("1 Main");
        background.setCity("Austin");
        background.setStateRegion("TX");
        background.setPostalCode("78701");
        background.setCountryCode("US");

        PreviousAddressDto same = new PreviousAddressDto(
                null, "1 Main", null, null, "Austin", "TX", "US", "78701",
                "RENT", 1, 2015, 12, 2018, null);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "applyPreviousAddresses", user, List.of(same)));
        assertTrue(ex.getMessage().toLowerCase().contains("current residence"));
    }

    @Test
    void duplicatePreviousAddressesAreRejected() {
        background.setLine1("9 Oak");
        background.setCity("Dallas");
        background.setStateRegion("TX");
        background.setPostalCode("75201");
        background.setCountryCode("US");

        PreviousAddressDto row = new PreviousAddressDto(
                null, "2 Pine", null, null, "Houston", "TX", "US", "77001",
                "RENT", 1, 2015, 12, 2018, null);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "applyPreviousAddresses", user, List.of(row, row)));
        assertTrue(ex.getMessage().toLowerCase().contains("duplicate"));
    }

    @Test
    void moreThanSevenEducationsAreRejected() {
        String[] names = {"Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta", "Eta", "Theta"};
        List<EducationDto> rows = new ArrayList<>();
        for (String name : names) {
            rows.add(new EducationDto(
                    null, "BACHELOR", "BS", "Math", "College " + name, "Austin", "US",
                    1, 2010, 5, 2014, false, null, false, null));
        }
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "applyEducations", profile, rows, profile.getDateOfBirth()));
        assertTrue(ex.getMessage().contains("maximum of 7") || ex.getMessage().contains("7 education"),
                () -> "Unexpected message: " + ex.getMessage());
    }

    @Test
    void identicalEducationsAreRejected() {
        EducationDto row = new EducationDto(
                null, "BACHELOR", "BS", "Math", "Oxford", "London", "US",
                1, 2010, 5, 2014, false, null, false, null);
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "applyEducations", profile, List.of(row, row), profile.getDateOfBirth()));
        assertTrue(ex.getMessage().toLowerCase().contains("identical"));
    }

    @Test
    void yearsInProfessionRejectsValuesAboveFifteenPlus() {
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "applyCareer", user, profile,
                        new CareerDto("EMPLOYEE", "Engineer", "Tech", null, null, null, null, null,
                                80, null, null, null, null, null, null, false, null)));
        assertTrue(ex.getMessage().contains("yearsInProfession"));
    }

    @Test
    void yearsInProfessionAcceptsFifteenPlusSentinel() {
        ReflectionTestUtils.invokeMethod(service, "applyCareer", user, profile,
                new CareerDto("EMPLOYEE", "Engineer", "Tech", null, null, null, null, null,
                        16, null, null, null, null, null, null, false, null));
        assertEquals(16, life.getYearsInProfession());
    }

    @Test
    void yearsInProfessionAcceptsZeroToFifteen() {
        ReflectionTestUtils.invokeMethod(service, "applyCareer", user, profile,
                new CareerDto("EMPLOYEE", "Engineer", "Tech", null, null, null, null, null,
                        15, null, null, null, null, null, null, false, null));
        assertEquals(15, life.getYearsInProfession());
    }
}
