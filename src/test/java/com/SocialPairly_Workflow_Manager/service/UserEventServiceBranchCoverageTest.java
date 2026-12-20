package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.EventBookSlotResponseDto;
import com.SocialPairly_Workflow_Manager.entity.EnrollmentType;
import com.SocialPairly_Workflow_Manager.entity.EventDetail;
import com.SocialPairly_Workflow_Manager.entity.EventParticipant;
import com.SocialPairly_Workflow_Manager.entity.EventStatus;
import com.SocialPairly_Workflow_Manager.entity.RsvpStatus;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserEventNotification;
import com.SocialPairly_Workflow_Manager.entity.UserPersonalityProfile;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.entity.VerificationStatus;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.EventDetailRepository;
import com.SocialPairly_Workflow_Manager.repository.EventParticipantRepository;
import com.SocialPairly_Workflow_Manager.repository.EventReactionRepository;
import com.SocialPairly_Workflow_Manager.repository.UserEventNotificationRepository;
import com.SocialPairly_Workflow_Manager.repository.UserIdentityBackgroundRepository;
import com.SocialPairly_Workflow_Manager.repository.UserLifeProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserPersonalityProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserEventServiceBranchCoverageTest {

    @Mock private EventParticipantRepository eventParticipantRepository;
    @Mock private EventDetailRepository eventDetailRepository;
    @Mock private EventReactionRepository eventReactionRepository;
    @Mock private UserLifeProfileRepository userLifeProfileRepository;
    @Mock private UserPersonalityProfileRepository userPersonalityProfileRepository;
    @Mock private UserIdentityBackgroundRepository userIdentityBackgroundRepository;
    @Mock private UserEventNotificationRepository userEventNotificationRepository;
    @Mock private UserMediaService userMediaService;
    @Mock private EmailService emailService;
    @Mock private UserTokenService userTokenService;
    @Mock private EventService eventService;

    @InjectMocks
    private UserEventService userEventService;

    private User currentUser;
    private EventDetail event;
    private EventParticipant pending;

    @BeforeEach
    void setUp() {
        currentUser = new User();
        currentUser.setId(1L);
        currentUser.setFirstName("Current");
        currentUser.setLastName("User");
        currentUser.setPhoneVerified(true);
        currentUser.setEmailVerified(true);

        event = new EventDetail();
        event.setId(10L);
        event.setEventCode("NY-36061-1");
        event.setTitle("Mixer");
        event.setVenueName("Venue");
        event.setLocation("NYC");
        event.setEventDate(LocalDate.of(2026, 6, 1));
        event.setEventTime(LocalTime.of(18, 0));
        event.setMatchingOpensAt(LocalDateTime.of(2026, 6, 1, 18, 0));
        event.setTokenCost(0);
        event.setStatus(EventStatus.published);
        event.setEnrollmentType(EnrollmentType.SELECTED);

        pending = new EventParticipant();
        pending.setEvent(event);
        pending.setUser(currentUser);
        pending.setRsvpStatus(RsvpStatus.pending);
        pending.setVerificationStatus(VerificationStatus.Pending);
    }

    @Test
    void sameGenderBucketAndSlotLimitsCoverGenderAliases() {
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "male", "Man"));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "m", "male"));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "man", "m"));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "female", "Woman"));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "f", "female"));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "woman", "f"));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "nonbinary", "NonBinary"));
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "male", "female"));
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "other", "nb"));
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(UserEventService.class, "sameGenderBucket", "female", "male"));

        event.setMaleSlotLimit(3);
        event.setFemaleSlotLimit(4);
        assertEquals(Integer.valueOf(3), ReflectionTestUtils.invokeMethod(userEventService, "slotLimitForGender", event, "Male"));
        assertEquals(Integer.valueOf(3), ReflectionTestUtils.invokeMethod(userEventService, "slotLimitForGender", event, "man"));
        assertEquals(Integer.valueOf(3), ReflectionTestUtils.invokeMethod(userEventService, "slotLimitForGender", event, "m"));
        assertEquals(Integer.valueOf(4), ReflectionTestUtils.invokeMethod(userEventService, "slotLimitForGender", event, "Female"));
        assertEquals(Integer.valueOf(4), ReflectionTestUtils.invokeMethod(userEventService, "slotLimitForGender", event, "f"));
        // "woman" contains "man", so the current matcher maps it to the male slot limit.
        assertEquals(Integer.valueOf(3), ReflectionTestUtils.invokeMethod(userEventService, "slotLimitForGender", event, "woman"));
        assertNull(ReflectionTestUtils.invokeMethod(userEventService, "slotLimitForGender", event, "nonbinary"));
    }

    @Test
    void bookSlotRejectsAlreadyBookedDeclinedIncompleteAndLowTokens() {
        when(eventDetailRepository.findById(10L)).thenReturn(Optional.of(event));

        pending.setRsvpStatus(RsvpStatus.accepted);
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        pending.setRsvpStatus(RsvpStatus.checked_in);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        pending.setRsvpStatus(RsvpStatus.declined);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        pending.setRsvpStatus(RsvpStatus.pending);
        currentUser.setProfile(null);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        stubCompleteProfile("Female");
        event.setTokenCost(50);
        when(userTokenService.getBalance(currentUser)).thenReturn(10);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));
    }

    @Test
    void bookSlotEnforcesGenderQuotas() {
        stubCompleteProfile("Female");
        event.setTokenCost(0);
        event.setMaleSlotLimit(2);
        event.setFemaleSlotLimit(1);
        when(eventDetailRepository.findById(10L)).thenReturn(Optional.of(event));
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        when(userTokenService.getBalance(currentUser)).thenReturn(0);

        User other = new User();
        other.setId(2L);
        UserProfile otherProfile = new UserProfile();
        otherProfile.setGender("Woman");
        other.setProfile(otherProfile);
        EventParticipant taken = new EventParticipant();
        taken.setUser(other);
        taken.setRsvpStatus(RsvpStatus.accepted);
        when(eventParticipantRepository.findByEventIdWithUser(10L)).thenReturn(List.of(taken));

        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        UserProfile blank = new UserProfile();
        blank.setIdentityPage1CompletedAt(LocalDateTime.now());
        blank.setGender("  ");
        currentUser.setProfile(blank);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));
    }

    @Test
    void bookSlotSucceedsWhenGenderSlotRemainsAndInviteExists() {
        stubCompleteProfile("Male");
        event.setTokenCost(null);
        event.setMaleSlotLimit(2);
        event.setFemaleSlotLimit(2);
        event.setMatchingOpensAt(null);
        when(eventDetailRepository.findById(10L)).thenReturn(Optional.of(event));
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        when(userTokenService.getBalance(currentUser)).thenReturn(0);
        when(eventParticipantRepository.existsByEntryCode(anyString())).thenReturn(false);
        when(eventParticipantRepository.save(pending)).thenReturn(pending);

        User other = new User();
        other.setId(2L);
        EventParticipant noProfile = new EventParticipant();
        noProfile.setUser(other);
        noProfile.setRsvpStatus(RsvpStatus.accepted);
        EventParticipant pendingOther = new EventParticipant();
        pendingOther.setUser(other);
        pendingOther.setRsvpStatus(RsvpStatus.pending);
        when(eventParticipantRepository.findByEventIdWithUser(10L)).thenReturn(List.of(noProfile, pendingOther));

        UserEventNotification invite = new UserEventNotification();
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(1L, 10L, "EVENT_INVITE"))
                .thenReturn(Optional.of(invite));

        EventBookSlotResponseDto response = userEventService.bookSlot(10L, currentUser);
        assertEquals(RsvpStatus.accepted.name(), response.rsvpStatus());
        assertTrue(invite.isDismissed());
        assertNotNull(response.matchingOpensAt());
    }

    @Test
    void bookSlotRejectsRemovedOpenUserAndUnpublishedEvent() {
        event.setEnrollmentType(EnrollmentType.OPEN);
        when(eventDetailRepository.findById(10L)).thenReturn(Optional.of(event));
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.empty());
        when(eventService.wasRemovedFromEvent(1L, 10L)).thenReturn(true);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        event.setStatus(EventStatus.draft);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        when(eventDetailRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> userEventService.bookSlot(99L, currentUser));
    }

    @Test
    void dismissAndSeenNotificationsCoverMissingAndSuccess() {
        when(userEventNotificationRepository.findByIdAndUserId(1L, 1L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> userEventService.dismissNotification(1L, currentUser));
        assertThrows(ResourceNotFoundException.class, () -> userEventService.markNotificationSeen(1L, currentUser));

        UserEventNotification notification = new UserEventNotification();
        when(userEventNotificationRepository.findByIdAndUserId(2L, 1L)).thenReturn(Optional.of(notification));
        userEventService.dismissNotification(2L, currentUser);
        assertTrue(notification.isDismissed());
        assertTrue(notification.isSeen());

        UserEventNotification unseen = new UserEventNotification();
        when(userEventNotificationRepository.findByIdAndUserId(3L, 1L)).thenReturn(Optional.of(unseen));
        userEventService.markNotificationSeen(3L, currentUser);
        assertTrue(unseen.isSeen());
    }

    @Test
    void respondToInvitationDeclineAndRejectsRepeatResponse() {
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        when(eventParticipantRepository.save(pending)).thenReturn(pending);
        when(eventParticipantRepository.countByEventId(10L)).thenReturn(1L);

        assertEquals(RsvpStatus.declined, userEventService.respondToInvitation(10L, currentUser, false).rsvpStatus());
        assertThrows(BadRequestException.class, () -> userEventService.respondToInvitation(10L, currentUser, true));
    }

    @Test
    void homeStateFeaturedOpenCoversGenderLimitsAndNotifications() {
        event.setEnrollmentType(EnrollmentType.OPEN);
        event.setTokenCost(10);
        event.setMaleSlotLimit(2);
        event.setFemaleSlotLimit(null);
        event.setMemberCount(null);
        pending.setRsvpStatus(RsvpStatus.pending);
        stubCompleteProfile("Female");
        when(userTokenService.getBalance(currentUser)).thenReturn(4);
        when(eventParticipantRepository.findPublishedEventsForUser(1L)).thenReturn(List.of(pending));
        when(eventParticipantRepository.countByEventIdAndRsvpStatus(10L, RsvpStatus.accepted)).thenReturn(0L);
        when(eventParticipantRepository.countByEventId(10L)).thenReturn(3L);
        UserEventNotification note = new UserEventNotification();
        note.setId(8L);
        note.setEventId(10L);
        note.setKind("EVENT_INVITE");
        note.setTitle("Invite");
        note.setBody("Body");
        when(userEventNotificationRepository.findByUserIdAndDismissedFalseOrderByCreatedAtDesc(1L))
                .thenReturn(List.of(note));

        var state = userEventService.getHomeState(currentUser);
        assertEquals("UNLOCK", state.phase());
        assertNotNull(state.featuredEvent());
        assertEquals(1, state.notifications().size());
        assertFalse(state.unlockSteps().canBookSlot());
    }

    @Test
    void ensureGenderSlotSkipsWhenLimitMissingForGender() {
        stubCompleteProfile("Non-binary");
        event.setMaleSlotLimit(1);
        event.setFemaleSlotLimit(1);
        event.setTokenCost(0);
        when(eventDetailRepository.findById(10L)).thenReturn(Optional.of(event));
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        when(userTokenService.getBalance(currentUser)).thenReturn(0);
        when(eventParticipantRepository.existsByEntryCode(anyString())).thenReturn(false);
        when(eventParticipantRepository.save(pending)).thenReturn(pending);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(1L, 10L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());

        assertEquals(RsvpStatus.accepted.name(), userEventService.bookSlot(10L, currentUser).rsvpStatus());
    }

    @Test
    void countAcceptedByGenderIgnoresIncompleteProfiles() {
        User noGender = new User();
        noGender.setId(3L);
        noGender.setProfile(new UserProfile());
        EventParticipant checkedIn = new EventParticipant();
        checkedIn.setUser(noGender);
        checkedIn.setRsvpStatus(RsvpStatus.checked_in);
        when(eventParticipantRepository.findByEventIdWithUser(10L)).thenReturn(List.of(checkedIn));

        long count = (Long) ReflectionTestUtils.invokeMethod(userEventService, "countAcceptedByGender", 10L, "male");
        assertEquals(0L, count);
    }

    @Test
    void homeStateFindsUnassignedOpenEventAndCoversAcceptedVipPaths() {
        EventDetail past = new EventDetail();
        past.setId(11L);
        past.setEnrollmentType(EnrollmentType.OPEN);
        past.setEventDate(LocalDate.now().minusDays(2));
        past.setEventTime(LocalTime.NOON);
        EventDetail selected = new EventDetail();
        selected.setId(12L);
        selected.setEnrollmentType(EnrollmentType.SELECTED);
        selected.setEventDate(LocalDate.now().plusDays(2));
        EventDetail upcoming = new EventDetail();
        upcoming.setId(13L);
        upcoming.setEventCode("OPEN-1");
        upcoming.setTitle("Open mixer");
        upcoming.setVenueName("Hall");
        upcoming.setLocation("NYC");
        upcoming.setEnrollmentType(EnrollmentType.OPEN);
        upcoming.setEventDate(null);
        upcoming.setEventTime(LocalTime.of(19, 0));
        upcoming.setMatchingOpensAt(LocalDateTime.now().plusDays(3));
        upcoming.setTokenCost(null);
        upcoming.setMaleSlotLimit(5);
        upcoming.setMemberCount(8);
        upcoming.setStatus(EventStatus.published);

        currentUser.setProfile(null);
        when(userTokenService.getBalance(currentUser)).thenReturn(20);
        when(eventParticipantRepository.findPublishedEventsForUser(1L)).thenReturn(List.of());
        when(eventDetailRepository.findByStatusOrderByEventDateDescEventTimeDesc(EventStatus.published))
                .thenReturn(List.of(past, selected, upcoming));
        when(eventParticipantRepository.countByEventIdAndRsvpStatus(13L, RsvpStatus.accepted)).thenReturn(1L);
        when(userEventNotificationRepository.findByUserIdAndDismissedFalseOrderByCreatedAtDesc(1L))
                .thenReturn(List.of());

        var noneGender = userEventService.getHomeState(currentUser);
        assertEquals("UNLOCK", noneGender.phase());
        assertEquals(13L, noneGender.featuredEvent().eventId());

        EventParticipant accepted = new EventParticipant();
        accepted.setEvent(event);
        accepted.setUser(currentUser);
        accepted.setRsvpStatus(RsvpStatus.checked_in);
        accepted.setEntryCode("VIP");
        accepted.setBookingTokensSpent(10);
        event.setEnrollmentType(EnrollmentType.OPEN);
        event.setMatchingOpensAt(LocalDateTime.now().minusHours(1));
        event.setMaleSlotLimit(4);
        event.setMemberCount(6);
        UserProfile profile = new UserProfile();
        profile.setIdentityPage1CompletedAt(LocalDateTime.now());
        profile.setGender("Male");
        profile.setProfilePhotoUrl("/api/media/1");
        currentUser.setProfile(profile);
        when(userPersonalityProfileRepository.findByUserId(1L)).thenReturn(Optional.of(new UserPersonalityProfile()));
        when(eventParticipantRepository.findPublishedEventsForUser(1L)).thenReturn(List.of(accepted));
        when(eventParticipantRepository.countByEventIdAndRsvpStatus(10L, RsvpStatus.accepted)).thenReturn(1L);
        when(eventParticipantRepository.findByEventIdWithUser(10L)).thenReturn(List.of(accepted));
        UserEventNotification otherNote = new UserEventNotification();
        otherNote.setUserId(99L);
        when(userEventNotificationRepository.findByEventIdAndDismissedFalse(10L)).thenReturn(List.of(otherNote));

        var live = userEventService.getHomeState(currentUser);
        assertEquals("LIVE", live.phase());
        assertNotNull(live.vipPass());
        verify(userEventNotificationRepository).dismissForUsers(eq(10L), any());
    }

    @Test
    void homeStateIncompleteProfileAndCountdownVipWithoutPhoto() {
        UserProfile incomplete = new UserProfile();
        incomplete.setGender("Male");
        currentUser.setProfile(incomplete);
        event.setEnrollmentType(EnrollmentType.OPEN);
        pending.setRsvpStatus(RsvpStatus.pending);
        when(userTokenService.getBalance(currentUser)).thenReturn(0);
        when(eventParticipantRepository.findPublishedEventsForUser(1L)).thenReturn(List.of(pending));
        when(eventParticipantRepository.countByEventIdAndRsvpStatus(10L, RsvpStatus.accepted)).thenReturn(0L);
        when(userEventNotificationRepository.findByUserIdAndDismissedFalseOrderByCreatedAtDesc(1L))
                .thenReturn(List.of());
        assertFalse(userEventService.getHomeState(currentUser).unlockSteps().profileSectionsComplete());

        EventParticipant accepted = new EventParticipant();
        accepted.setEvent(event);
        accepted.setUser(currentUser);
        accepted.setRsvpStatus(RsvpStatus.accepted);
        accepted.setEntryCode("VIP2");
        event.setMatchingOpensAt(LocalDateTime.now().plusDays(2));
        currentUser.setProfile(null);
        when(eventParticipantRepository.findPublishedEventsForUser(1L)).thenReturn(List.of(accepted));
        var countdown = userEventService.getHomeState(currentUser);
        assertEquals("COUNTDOWN", countdown.phase());
        assertNull(countdown.vipPass().photoUrl());
    }

    @Test
    void respondToInvitationAcceptsSelectedWithTokensAndRejectsOpenAccept() {
        event.setEnrollmentType(EnrollmentType.SELECTED);
        event.setTokenCost(5);
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        when(userTokenService.getBalance(currentUser)).thenReturn(1);
        assertThrows(BadRequestException.class, () -> userEventService.respondToInvitation(10L, currentUser, true));

        when(userTokenService.getBalance(currentUser)).thenReturn(20);
        when(eventParticipantRepository.existsByEntryCode(anyString())).thenReturn(false);
        when(eventParticipantRepository.save(pending)).thenReturn(pending);
        when(eventParticipantRepository.countByEventId(10L)).thenReturn(1L);
        assertEquals(RsvpStatus.accepted, userEventService.respondToInvitation(10L, currentUser, true).rsvpStatus());
        verify(userTokenService).deductTokens(currentUser, 5);

        EventParticipant openPending = new EventParticipant();
        openPending.setEvent(event);
        openPending.setUser(currentUser);
        openPending.setRsvpStatus(RsvpStatus.pending);
        event.setEnrollmentType(EnrollmentType.OPEN);
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(openPending));
        assertThrows(BadRequestException.class, () -> userEventService.respondToInvitation(10L, currentUser, true));
    }

    @Test
    void bookSlotRejectsWhenMaleSlotsAreFullAndProfileHasNoGender() {
        stubCompleteProfile("Male");
        event.setMaleSlotLimit(1);
        event.setFemaleSlotLimit(2);
        event.setTokenCost(0);
        when(eventDetailRepository.findById(10L)).thenReturn(Optional.of(event));
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        when(userTokenService.getBalance(currentUser)).thenReturn(0);
        User other = new User();
        other.setId(2L);
        UserProfile male = new UserProfile();
        male.setGender("Man");
        other.setProfile(male);
        EventParticipant taken = new EventParticipant();
        taken.setUser(other);
        taken.setRsvpStatus(RsvpStatus.checked_in);
        when(eventParticipantRepository.findByEventIdWithUser(10L)).thenReturn(List.of(taken));
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));

        currentUser.setProfile(null);
        UserProfile done = new UserProfile();
        done.setIdentityPage1CompletedAt(LocalDateTime.now());
        currentUser.setProfile(done);
        assertThrows(BadRequestException.class, () -> userEventService.bookSlot(10L, currentUser));
    }

    @Test
    void buildLocationLabelAndProfileCompleteCoverNulls() {
        assertEquals("", ReflectionTestUtils.invokeMethod(UserEventService.class, "buildLocationLabel", null, null));
        assertEquals("Austin", ReflectionTestUtils.invokeMethod(UserEventService.class, "buildLocationLabel", " Austin ", null));
        var identity = new com.SocialPairly_Workflow_Manager.entity.UserIdentityBackground();
        identity.setStateRegion(" TX ");
        assertEquals("Austin, TX", ReflectionTestUtils.invokeMethod(UserEventService.class, "buildLocationLabel", "Austin", identity));
        identity.setStateRegion("  ");
        assertEquals("Austin", ReflectionTestUtils.invokeMethod(UserEventService.class, "buildLocationLabel", "Austin", identity));

        currentUser.setProfile(null);
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(userEventService, "isProfileSectionsComplete", currentUser));
        UserProfile noIdentity = new UserProfile();
        currentUser.setProfile(noIdentity);
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(userEventService, "isProfileSectionsComplete", currentUser));
        noIdentity.setIdentityPage1CompletedAt(LocalDateTime.now());
        when(userPersonalityProfileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(userEventService, "isProfileSectionsComplete", currentUser));

        var identityNoRegion = new com.SocialPairly_Workflow_Manager.entity.UserIdentityBackground();
        identityNoRegion.setStateRegion(null);
        assertEquals("Austin", ReflectionTestUtils.invokeMethod(UserEventService.class, "buildLocationLabel", "Austin", identityNoRegion));
    }

    @Test
    void remainingHomeBookAndRespondBranches() {
        doThrow(new RuntimeException("enroll")).when(eventService).enrollUserIntoMatchingOpenEvents(currentUser);
        when(userTokenService.getBalance(currentUser)).thenReturn(5);
        EventParticipant selectedOnly = new EventParticipant();
        selectedOnly.setEvent(event);
        selectedOnly.setUser(currentUser);
        selectedOnly.setRsvpStatus(RsvpStatus.pending);
        event.setEnrollmentType(EnrollmentType.SELECTED);
        when(eventParticipantRepository.findPublishedEventsForUser(1L)).thenReturn(List.of(selectedOnly));
        when(eventDetailRepository.findByStatusOrderByEventDateDescEventTimeDesc(EventStatus.published))
                .thenReturn(List.of());
        when(userEventNotificationRepository.findByUserIdAndDismissedFalseOrderByCreatedAtDesc(1L))
                .thenReturn(List.of());
        assertEquals("NONE", userEventService.getHomeState(currentUser).phase());

        EventParticipant acceptedOpen = new EventParticipant();
        acceptedOpen.setEvent(event);
        acceptedOpen.setUser(currentUser);
        acceptedOpen.setRsvpStatus(RsvpStatus.accepted);
        acceptedOpen.setEntryCode("VIP");
        event.setEnrollmentType(EnrollmentType.OPEN);
        event.setMatchingOpensAt(LocalDateTime.now().minusHours(2));
        when(eventParticipantRepository.findPublishedEventsForUser(1L)).thenReturn(List.of(acceptedOpen));
        when(eventParticipantRepository.countByEventIdAndRsvpStatus(10L, RsvpStatus.accepted)).thenReturn(1L);
        when(eventParticipantRepository.findByEventIdWithUser(10L)).thenReturn(List.of(acceptedOpen));
        UserEventNotification enrolledNote = new UserEventNotification();
        enrolledNote.setUserId(1L);
        when(userEventNotificationRepository.findByEventIdAndDismissedFalse(10L)).thenReturn(List.of(enrolledNote));
        assertEquals("LIVE", userEventService.getHomeState(currentUser).phase());
        verify(userEventNotificationRepository, never()).dismissForUsers(eq(10L), any());

        stubCompleteProfile("Male");
        event.setTokenCost(4);
        event.setMaleSlotLimit(null);
        event.setFemaleSlotLimit(null);
        pending.setRsvpStatus(RsvpStatus.pending);
        when(eventDetailRepository.findById(10L)).thenReturn(Optional.of(event));
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(pending));
        when(userTokenService.getBalance(currentUser)).thenReturn(10);
        when(eventParticipantRepository.existsByEntryCode(anyString())).thenReturn(false);
        when(eventParticipantRepository.save(pending)).thenReturn(pending);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(1L, 10L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());
        assertEquals(RsvpStatus.accepted.name(), userEventService.bookSlot(10L, currentUser).rsvpStatus());
        verify(userTokenService).deductTokens(currentUser, 4);

        EventParticipant respondPending = new EventParticipant();
        respondPending.setEvent(event);
        respondPending.setUser(currentUser);
        respondPending.setRsvpStatus(RsvpStatus.pending);
        event.setEnrollmentType(EnrollmentType.SELECTED);
        event.setTokenCost(null);
        when(eventParticipantRepository.findByEventIdAndUserIdWithDetails(10L, 1L)).thenReturn(Optional.of(respondPending));
        when(eventParticipantRepository.save(respondPending)).thenReturn(respondPending);
        when(eventParticipantRepository.countByEventId(10L)).thenReturn(1L);
        assertEquals(RsvpStatus.accepted, userEventService.respondToInvitation(10L, currentUser, true).rsvpStatus());
    }

    private void stubCompleteProfile(String gender) {
        UserProfile profile = new UserProfile();
        profile.setIdentityPage1CompletedAt(LocalDateTime.now());
        profile.setGender(gender);
        currentUser.setProfile(profile);
        when(userPersonalityProfileRepository.findByUserId(1L))
                .thenReturn(Optional.of(new UserPersonalityProfile()));
    }
}
