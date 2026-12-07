package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto;
import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto.Field;
import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto.Photo;
import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto.Section;
import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto.SubscriptionInfo;
import com.SocialPairly_Workflow_Manager.entity.Education;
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
import com.SocialPairly_Workflow_Manager.util.MediaUrls;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/** Read-only full member profile for admins (personal details, preferences, photos, plan). */
@Service
public class AdminUserProfileService {

    private final UserRepository userRepository;
    private final UserLifeProfileRepository userLifeProfileRepository;
    private final UserPersonalityProfileRepository userPersonalityProfileRepository;
    private final UserIdentityBackgroundRepository userIdentityBackgroundRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final UserMediaService userMediaService;

    public AdminUserProfileService(UserRepository userRepository,
                                   UserLifeProfileRepository userLifeProfileRepository,
                                   UserPersonalityProfileRepository userPersonalityProfileRepository,
                                   UserIdentityBackgroundRepository userIdentityBackgroundRepository,
                                   SubscriptionRepository subscriptionRepository,
                                   UserMediaService userMediaService) {
        this.userRepository = userRepository;
        this.userLifeProfileRepository = userLifeProfileRepository;
        this.userPersonalityProfileRepository = userPersonalityProfileRepository;
        this.userIdentityBackgroundRepository = userIdentityBackgroundRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.userMediaService = userMediaService;
    }

    @Transactional(readOnly = true)
    public AdminUserProfileDto getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        UserProfile profile = user.getProfile();
        UserLifeProfile life = userLifeProfileRepository.findByUserId(userId).orElse(null);
        UserPersonalityProfile personality = userPersonalityProfileRepository.findByUserId(userId).orElse(null);
        UserIdentityBackground identity = userIdentityBackgroundRepository.findByUserId(userId).orElse(null);

        Integer age = profile != null && profile.getDateOfBirth() != null
                ? Period.between(profile.getDateOfBirth(), LocalDate.now()).getYears()
                : null;

        List<Photo> photos = userMediaService.getUserMedia(userId).stream()
                .filter(m -> m.getMediaUrl() != null && !m.getMediaUrl().isBlank())
                .map(m -> new Photo(
                        m.getId(),
                        m.getMediaUrl(),
                        m.getMediaType() != null ? m.getMediaType().name() : null,
                        m.getStatus() != null ? m.getStatus().name() : null,
                        m.getCaption()))
                .toList();

        return new AdminUserProfileDto(
                user.getId(),
                displayName(user),
                user.getEmail(),
                user.getPhoneNumber(),
                MediaUrls.usableProfilePhotoUrl(profile != null ? profile.getProfilePhotoUrl() : null),
                age,
                profile != null ? profile.getGender() : null,
                joinNonBlank(", ",
                        profile != null ? profile.getLocationCity() : null,
                        identity != null ? identity.getStateRegion() : null,
                        profile != null ? profile.getLocationCountry() : null),
                user.isVerified(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.isAccountDisabled(),
                user.getUserTokens(),
                user.getCreatedAt(),
                subscriptionInfo(userId),
                photos,
                buildSections(user, profile, life, personality, identity, age)
        );
    }

    private SubscriptionInfo subscriptionInfo(Long userId) {
        List<Subscription> active = subscriptionRepository.findActiveSubscriptionsForUser(userId, LocalDateTime.now());
        if (active == null || active.isEmpty()) {
            return new SubscriptionInfo(false, null, null, null, null, null);
        }
        Subscription subscription = active.get(0);
        Plan plan = subscription.getPlan();
        return new SubscriptionInfo(
                true,
                plan != null ? plan.getPlanName() : null,
                subscription.getStatus(),
                subscription.getCurrentPeriodStart(),
                subscription.getCurrentPeriodEnd(),
                plan != null ? plan.getTokensIncluded() : null
        );
    }

    private static List<Section> buildSections(User user,
                                               UserProfile profile,
                                               UserLifeProfile life,
                                               UserPersonalityProfile personality,
                                               UserIdentityBackground identity,
                                               Integer age) {
        List<Section> sections = new ArrayList<>();

        sections.add(section("Personal details",
                field("Full name", joinNonBlank(" ", user.getFirstName(), user.getMiddleName(), user.getLastName())),
                field("Preferred name", user.getPreferredName()),
                field("Email", user.getEmail()),
                field("Secondary email", user.getSecondaryEmail()),
                field("Phone", user.getPhoneNumber()),
                field("Secondary phone", user.getSecondaryPhone()),
                field("Date of birth", profile != null && profile.getDateOfBirth() != null ? profile.getDateOfBirth().toString() : null),
                field("Age", age != null ? String.valueOf(age) : null),
                field("Gender", profile != null ? profile.getGender() : null),
                field("Pronouns", profile != null ? profile.getPronouns() : null),
                field("Religion", profile != null ? profile.getReligion() : null),
                field("Occupation", profile != null ? profile.getOccupation() : null),
                field("Lifestyle", profile != null ? profile.getLifestyle() : null),
                field("About me", profile != null ? profile.getAboutMe() : null),
                field("Interests", profile != null ? joinCollection(profile.getInterests()) : null)
        ));

        sections.add(section("Location & background",
                field("City", firstNonBlank(identity != null ? identity.getCity() : null, profile != null ? profile.getLocationCity() : null)),
                field("State / region", identity != null ? identity.getStateRegion() : null),
                field("Country", firstNonBlank(identity != null ? identity.getCountryCode() : null, profile != null ? profile.getLocationCountry() : null)),
                field("Country of birth", identity != null ? identity.getCountryOfBirth() : null),
                field("Primary nationality", identity != null ? identity.getPrimaryNationality() : null),
                field("Additional nationalities", identity != null ? identity.getAdditionalNationalities() : null),
                field("Languages", identity != null ? identity.getLanguages() : null),
                field("Willing to relocate", identity != null ? identity.getWillingToRelocate() : null),
                field("Event travel radius (miles)", identity != null && identity.getEventTravelRadiusMiles() != null
                        ? String.valueOf(identity.getEventTravelRadiusMiles()) : null)
        ));

        sections.add(section("Education",
                profile != null && profile.getEducations() != null
                        ? profile.getEducations().stream().map(AdminUserProfileService::educationField).toArray(Field[]::new)
                        : new Field[0]
        ));

        sections.add(section("Relationship & family",
                field("Marital status", life != null ? life.getMaritalStatus() : null),
                field("Has children", life != null ? life.getHasChildren() : null),
                field("Number of children", life != null && life.getChildrenCount() != null ? String.valueOf(life.getChildrenCount()) : null),
                field("Co-parenting", life != null ? life.getCoParenting() : null),
                field("Future children", life != null ? life.getFutureChildrenPref() : null),
                field("Open to partner with children", life != null ? life.getOpenToPartnerWithChildren() : null),
                field("Relationship model", life != null ? life.getRelationshipModelPref() : null),
                field("Pets", life != null ? life.getPetsInfo() : null)
        ));

        sections.add(section("Career",
                field("Employment status", life != null ? life.getEmploymentStatus() : null),
                field("Industry", life != null ? life.getIndustry() : null),
                field("Job function", life != null ? life.getJobFunction() : null),
                field("Years in profession", life != null && life.getYearsInProfession() != null ? String.valueOf(life.getYearsInProfession()) : null),
                field("Work arrangement", life != null ? life.getWorkArrangement() : null),
                field("Income range", life != null ? life.getIncomeRange() : null)
        ));

        sections.add(section("Preferences & personality",
                field("Headline", personality != null ? personality.getHeadline() : null),
                field("Relationship goals", personality != null ? personality.getRelationshipGoals() : null),
                field("Ideal partner", personality != null ? personality.getIdealPartner() : null),
                field("First date preferences", personality != null ? personality.getFirstDatePrefs() : null),
                field("Preferred partner religion", profile != null ? profile.getPreferredReligion() : null),
                field("Personality traits", personality != null ? joinCollection(personality.getPersonalityTraits()) : null),
                field("Interests & hobbies", personality != null ? personality.getInterestsHobbies() : null),
                field("Life philosophy", personality != null ? personality.getLifePhilosophy() : null),
                field("About story", personality != null ? personality.getAboutStory() : null)
        ));

        return sections.stream().filter(s -> !s.fields().isEmpty()).toList();
    }

    private static Field educationField(Education education) {
        String label = firstNonBlank(education.getEducationLevel(), "Education");
        String years = education.getStartYear() != null || education.getEndYear() != null
                ? (education.getStartYear() != null ? education.getStartYear() : "?") + " – "
                        + (education.getEndYear() != null ? education.getEndYear() : "present")
                : null;
        return new Field(label, joinNonBlank(" • ",
                education.getDegree(), education.getFieldOfStudy(), education.getInstitution(), years));
    }

    private static Section section(String title, Field... fields) {
        List<Field> filled = new ArrayList<>();
        for (Field field : fields) {
            if (field != null && field.value() != null && !field.value().isBlank()) {
                filled.add(field);
            }
        }
        return new Section(title, filled);
    }

    private static Field field(String label, String value) {
        return new Field(label, value != null ? value.trim() : null);
    }

    private static String displayName(User user) {
        if (user.getPreferredName() != null && !user.getPreferredName().isBlank()) {
            return user.getPreferredName().trim();
        }
        return joinNonBlank(" ", user.getFirstName(), user.getLastName());
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private static String joinCollection(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.stream().filter(v -> v != null && !v.isBlank()).sorted().collect(Collectors.joining(", "));
    }

    private static String joinNonBlank(String separator, Object... parts) {
        List<String> kept = new ArrayList<>();
        for (Object part : parts) {
            if (part != null && !String.valueOf(part).isBlank()) {
                kept.add(String.valueOf(part).trim());
            }
        }
        return kept.isEmpty() ? null : String.join(separator, kept);
    }
}
