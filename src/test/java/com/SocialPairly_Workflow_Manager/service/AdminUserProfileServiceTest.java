package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto;
import com.SocialPairly_Workflow_Manager.dto.MediaUploadResponseDto;
import com.SocialPairly_Workflow_Manager.entity.Education;
import com.SocialPairly_Workflow_Manager.entity.MediaStatus;
import com.SocialPairly_Workflow_Manager.entity.MediaType;
import com.SocialPairly_Workflow_Manager.entity.Plan;
import com.SocialPairly_Workflow_Manager.entity.Subscription;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserIdentityBackground;
import com.SocialPairly_Workflow_Manager.entity.UserLifeProfile;
import com.SocialPairly_Workflow_Manager.entity.UserPersonalityProfile;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.SubscriptionRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityBackgroundRepository;
import com.SocialPairly_Workflow_Manager.repository.UserLifeProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserPersonalityProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminUserProfileServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private UserLifeProfileRepository userLifeProfileRepository;
    @Mock private UserPersonalityProfileRepository userPersonalityProfileRepository;
    @Mock private UserIdentityBackgroundRepository userIdentityBackgroundRepository;
    @Mock private SubscriptionRepository subscriptionRepository;
    @Mock private UserMediaService userMediaService;

    @InjectMocks
    private AdminUserProfileService service;

    private User user;

    @BeforeEach
    void setUp() {
        user = new User();
        user.setId(42L);
        user.setFirstName("Ada");
        user.setMiddleName("M");
        user.setLastName("Lovelace");
        user.setEmail("ada@example.com");
        user.setPhoneNumber("+15551212");
        user.setUserTokens(120);
        user.setCreatedAt(LocalDateTime.of(2024, 1, 2, 3, 4));
        user.setVerified(true);
        user.setEmailVerified(true);
        user.setPhoneVerified(true);
    }

    @Test
    void missingUserThrows() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.getProfile(99L));
    }

    @Test
    void sparseProfileUsesFallbacksAndSkipsEmptySections() {
        user.setPreferredName("  ");
        user.setFirstName("Ada");
        user.setLastName("Lovelace");
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(userLifeProfileRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userPersonalityProfileRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userIdentityBackgroundRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userMediaService.getUserMedia(42L)).thenReturn(List.of(
                MediaUploadResponseDto.builder().id(1L).mediaUrl("  ").build(),
                MediaUploadResponseDto.builder().id(2L).mediaUrl(null).build()
        ));
        when(subscriptionRepository.findActiveSubscriptionsForUser(eq(42L), any())).thenReturn(List.of());

        AdminUserProfileDto dto = service.getProfile(42L);

        assertEquals("Ada Lovelace", dto.displayName());
        assertNull(dto.age());
        assertNull(dto.profilePhotoUrl());
        assertFalse(dto.subscription().subscribed());
        assertTrue(dto.photos().isEmpty());
        assertFalse(dto.sections().isEmpty());
        assertTrue(dto.sections().stream().anyMatch(s -> s.title().equals("Personal details")));
        assertTrue(dto.sections().stream().noneMatch(s -> s.title().equals("Education")));
        assertTrue(dto.sections().stream().noneMatch(s -> s.title().equals("Career")));
    }

    @Test
    void fullProfileMapsPhotosPlanEducationAndSections() {
        user.setPreferredName("  Ada  ");
        user.setSecondaryEmail("ada.alt@example.com");
        user.setSecondaryPhone("+15559876");
        user.setAccountDisabled(false);

        UserProfile profile = new UserProfile();
        profile.setDateOfBirth(LocalDate.now().minusYears(36));
        profile.setGender("Woman");
        profile.setPronouns("she/her");
        profile.setReligion("None");
        profile.setOccupation("Engineer");
        profile.setLifestyle("Active");
        profile.setAboutMe("Builds engines");
        profile.setPreferredReligion("Any");
        profile.setLocationCity("London");
        profile.setLocationCountry("UK");
        profile.setProfilePhotoUrl("/api/media/9");
        HashSet<String> interests = new HashSet<>();
        interests.add("Math");
        interests.add(" ");
        interests.add("Poetry");
        interests.add(null);
        profile.setInterests(interests);

        Education bachelor = new Education();
        bachelor.setEducationLevel("Bachelor");
        bachelor.setDegree("BSc");
        bachelor.setFieldOfStudy("Mathematics");
        bachelor.setInstitution("Cambridge");
        bachelor.setStartYear(2010);
        bachelor.setEndYear(2014);

        Education current = new Education();
        current.setEducationLevel("  ");
        current.setDegree("MSc");
        current.setStartYear(2015);

        Education undated = new Education();
        undated.setInstitution("Self-taught");

        profile.setEducations(List.of(bachelor, current, undated));
        user.setProfile(profile);

        UserIdentityBackground identity = new UserIdentityBackground();
        identity.setCity("Cambridge");
        identity.setStateRegion("Cambridgeshire");
        identity.setCountryCode("GB");
        identity.setCountryOfBirth("GB");
        identity.setPrimaryNationality("British");
        identity.setAdditionalNationalities("Irish");
        identity.setLanguages("English");
        identity.setWillingToRelocate("Yes");
        identity.setEventTravelRadiusMiles(50);

        UserLifeProfile life = new UserLifeProfile();
        life.setMaritalStatus("Single");
        life.setHasChildren("No");
        life.setChildrenCount(0);
        life.setCoParenting("N/A");
        life.setFutureChildrenPref("Open");
        life.setOpenToPartnerWithChildren("Yes");
        life.setRelationshipModelPref("Monogamy");
        life.setPetsInfo("Cat");
        life.setEmploymentStatus("Employed");
        life.setIndustry("Tech");
        life.setJobFunction("Engineering");
        life.setYearsInProfession(12);
        life.setWorkArrangement("Hybrid");
        life.setIncomeRange("100k+");

        UserPersonalityProfile personality = new UserPersonalityProfile();
        personality.setHeadline("Curious");
        personality.setRelationshipGoals("Long term");
        personality.setIdealPartner("Kind");
        personality.setFirstDatePrefs("Coffee");
        HashSet<String> traits = new HashSet<>();
        traits.add("Calm");
        traits.add("");
        traits.add("Witty");
        traits.add(null);
        personality.setPersonalityTraits(traits);
        personality.setInterestsHobbies("Chess");
        personality.setLifePhilosophy("Learn");
        personality.setAboutStory("Story");

        Plan plan = new Plan();
        plan.setPlanName("Premium");
        plan.setTokensIncluded("500");
        Subscription subscription = new Subscription();
        subscription.setPlan(plan);
        subscription.setStatus("active");
        subscription.setCurrentPeriodStart(LocalDateTime.of(2026, 1, 1, 0, 0));
        subscription.setCurrentPeriodEnd(LocalDateTime.of(2026, 2, 1, 0, 0));

        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(userLifeProfileRepository.findByUserId(42L)).thenReturn(Optional.of(life));
        when(userPersonalityProfileRepository.findByUserId(42L)).thenReturn(Optional.of(personality));
        when(userIdentityBackgroundRepository.findByUserId(42L)).thenReturn(Optional.of(identity));
        when(subscriptionRepository.findActiveSubscriptionsForUser(eq(42L), any())).thenReturn(List.of(subscription));
        when(userMediaService.getUserMedia(42L)).thenReturn(List.of(
                MediaUploadResponseDto.builder()
                        .id(7L)
                        .mediaUrl("/api/media/7")
                        .mediaType(MediaType.PHOTO)
                        .status(MediaStatus.APPROVED)
                        .caption("Portrait")
                        .build(),
                MediaUploadResponseDto.builder()
                        .id(8L)
                        .mediaUrl("/api/media/8")
                        .build()
        ));

        AdminUserProfileDto dto = service.getProfile(42L);

        assertEquals("Ada", dto.displayName());
        assertEquals(36, dto.age());
        assertEquals("/api/media/9", dto.profilePhotoUrl());
        assertEquals("London, Cambridgeshire, UK", dto.location());
        assertEquals(2, dto.photos().size());
        assertEquals("PHOTO", dto.photos().get(0).mediaType());
        assertEquals("APPROVED", dto.photos().get(0).status());
        assertNull(dto.photos().get(1).mediaType());
        assertTrue(dto.subscription().subscribed());
        assertEquals("Premium", dto.subscription().planName());
        assertEquals("500", dto.subscription().tokensIncluded());
        assertEquals(6, dto.sections().size());
        assertTrue(sectionHas(dto, "Education", "BSc"));
        assertTrue(sectionHas(dto, "Education", "MSc"));
        assertTrue(dto.sections().stream()
                .filter(s -> "Education".equals(s.title()))
                .flatMap(s -> s.fields().stream())
                .anyMatch(f -> "Bachelor".equals(f.label()) || "Education".equals(f.label())));
        assertTrue(sectionHas(dto, "Personal details", "Math, Poetry"));
        assertTrue(sectionHas(dto, "Preferences & personality", "Calm, Witty"));
        assertTrue(sectionHas(dto, "Location & background", "50"));
        assertTrue(sectionHas(dto, "Career", "12"));
        assertTrue(sectionHas(dto, "Relationship & family", "Cat"));
    }

    @Test
    void identityCityFallsBackToProfileAndNullSubscriptionList() {
        UserProfile profile = new UserProfile();
        profile.setLocationCity("Paris");
        profile.setLocationCountry("FR");
        profile.setProfilePhotoUrl("/uploads/old.jpg");
        profile.setEducations(new ArrayList<>());
        user.setProfile(profile);
        user.setPreferredName(null);

        UserIdentityBackground identity = new UserIdentityBackground();
        identity.setCity("  ");
        identity.setCountryCode(null);
        identity.setStateRegion("IDF");

        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(userLifeProfileRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userPersonalityProfileRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userIdentityBackgroundRepository.findByUserId(42L)).thenReturn(Optional.of(identity));
        when(userMediaService.getUserMedia(42L)).thenReturn(List.of());
        when(subscriptionRepository.findActiveSubscriptionsForUser(eq(42L), any())).thenReturn(null);

        AdminUserProfileDto dto = service.getProfile(42L);

        assertEquals("Ada Lovelace", dto.displayName());
        assertNull(dto.profilePhotoUrl());
        assertEquals("Paris, IDF, FR", dto.location());
        assertFalse(dto.subscription().subscribed());
        assertTrue(sectionHas(dto, "Location & background", "Paris"));
        assertTrue(sectionHas(dto, "Location & background", "FR"));
    }

    @Test
    void educationYearsAndEmptyCollectionsCoverRemainingBranches() {
        UserProfile profile = new UserProfile();
        profile.setInterests(new HashSet<>());
        Education endOnly = new Education();
        endOnly.setEndYear(2018);
        Education startOnly = new Education();
        startOnly.setStartYear(2012);
        profile.setEducations(List.of(endOnly, startOnly));
        user.setProfile(profile);
        user.setPreferredName("");
        user.setFirstName("Ada");
        user.setLastName("Lovelace");

        UserPersonalityProfile personality = new UserPersonalityProfile();
        personality.setPersonalityTraits(new HashSet<>());

        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(userLifeProfileRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userPersonalityProfileRepository.findByUserId(42L)).thenReturn(Optional.of(personality));
        when(userIdentityBackgroundRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userMediaService.getUserMedia(42L)).thenReturn(List.of());
        when(subscriptionRepository.findActiveSubscriptionsForUser(eq(42L), any())).thenReturn(List.of());

        AdminUserProfileDto dto = service.getProfile(42L);
        assertEquals("Ada Lovelace", dto.displayName());
        assertTrue(sectionHas(dto, "Education", "present"));
        assertTrue(sectionHas(dto, "Education", "?"));
    }

    @Test
    void subscriptionWithoutPlanStillMarksSubscribed() {
        Subscription subscription = new Subscription();
        subscription.setStatus("trialing");
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(userLifeProfileRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userPersonalityProfileRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userIdentityBackgroundRepository.findByUserId(42L)).thenReturn(Optional.empty());
        when(userMediaService.getUserMedia(42L)).thenReturn(List.of());
        when(subscriptionRepository.findActiveSubscriptionsForUser(eq(42L), any())).thenReturn(List.of(subscription));

        AdminUserProfileDto dto = service.getProfile(42L);
        assertTrue(dto.subscription().subscribed());
        assertNull(dto.subscription().planName());
        assertEquals("trialing", dto.subscription().status());
    }

    private static boolean sectionHas(AdminUserProfileDto dto, String title, String valuePart) {
        return dto.sections().stream()
                .filter(s -> title.equals(s.title()))
                .flatMap(s -> s.fields().stream())
                .anyMatch(f -> f.value() != null && f.value().contains(valuePart));
    }
}
