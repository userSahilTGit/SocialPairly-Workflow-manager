package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.EventUpsertRequest;
import com.SocialPairly_Workflow_Manager.entity.EnrollmentType;
import com.SocialPairly_Workflow_Manager.entity.EventDetail;
import com.SocialPairly_Workflow_Manager.entity.EventParticipant;
import com.SocialPairly_Workflow_Manager.entity.EventStatus;
import com.SocialPairly_Workflow_Manager.entity.Role;
import com.SocialPairly_Workflow_Manager.entity.RsvpStatus;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserEventNotification;
import com.SocialPairly_Workflow_Manager.entity.UserProfile;
import com.SocialPairly_Workflow_Manager.entity.VerificationStatus;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.EventDetailRepository;
import com.SocialPairly_Workflow_Manager.repository.EventParticipantRepository;
import com.SocialPairly_Workflow_Manager.repository.SubscriptionRepository;
import com.SocialPairly_Workflow_Manager.repository.UserEventNotificationRepository;
import com.SocialPairly_Workflow_Manager.repository.UserProfileRepository;
import com.SocialPairly_Workflow_Manager.repository.UserRepository;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EventServiceBranchCoverageTest {

    @Mock private EventDetailRepository eventDetailRepository;
    @Mock private EventParticipantRepository eventParticipantRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserProfileRepository userProfileRepository;
    @Mock private UserEventNotificationRepository userEventNotificationRepository;
    @Mock private EmailService emailService;
    @Mock private UserTokenService userTokenService;
    @Mock private SubscriptionRepository subscriptionRepository;

    @InjectMocks
    private EventService eventService;

    private User memberUser;

    @BeforeEach
    void setUp() {
        memberUser = new User();
        memberUser.setId(10L);
        memberUser.setFirstName("Member");
        memberUser.setLastName("One");
        memberUser.setEmail("member@example.com");
        memberUser.setRole(Role.USER);
    }

    @Test
    void createDraftOpenEventAppliesCapacityAndRejectsBadInputs() {
        EventUpsertRequest open = openRequest(10, 12, 40.7, -74.0, 25);
        when(eventDetailRepository.countByEventCodePrefix("NY-36061")).thenReturn(0L);
        when(eventDetailRepository.save(any(EventDetail.class))).thenAnswer(inv -> {
            EventDetail saved = inv.getArgument(0);
            saved.setId(8L);
            return saved;
        });
        when(eventDetailRepository.findById(8L)).thenAnswer(inv -> Optional.of(buildEvent(8L, EventStatus.draft, EnrollmentType.OPEN)));
        when(eventParticipantRepository.findByEventIdWithUser(8L)).thenReturn(List.of());

        assertNotNull(eventService.createDraft(open));

        EventUpsertRequest noCoords = openRequest(5, 5, null, null, 10);
        assertThrows(BadRequestException.class, () -> eventService.createDraft(noCoords));

        EventUpsertRequest badRadius = openRequest(5, 5, 40.7, -74.0, 0);
        assertThrows(BadRequestException.class, () -> eventService.createDraft(badRadius));

        EventUpsertRequest tooWide = openRequest(5, 5, 40.7, -74.0, 101);
        assertThrows(BadRequestException.class, () -> eventService.createDraft(tooWide));

        EventUpsertRequest badType = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(10L), false,
                "PARTY", 0, null, null, null, null, 100
        );
        assertThrows(BadRequestException.class, () -> eventService.createDraft(badType));
    }

    @Test
    void createDraftOpenUsesDefaultCapacityWhenSlotsMissing() {
        EventUpsertRequest open = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", null, null, false,
                "OPEN", -5, null, null, 40.7, -74.0, null
        );
        when(eventDetailRepository.countByEventCodePrefix("NY-36061")).thenReturn(0L);
        when(eventDetailRepository.save(any(EventDetail.class))).thenAnswer(inv -> {
            EventDetail saved = inv.getArgument(0);
            saved.setId(9L);
            assertEquals(30, saved.getMemberCount());
            assertEquals(0, saved.getTokenCost());
            assertEquals(100, saved.getNotifyRadiusMiles());
            return saved;
        });
        when(eventDetailRepository.findById(9L)).thenReturn(Optional.of(buildEvent(9L, EventStatus.draft, EnrollmentType.OPEN)));
        when(eventParticipantRepository.findByEventIdWithUser(9L)).thenReturn(List.of());

        assertNotNull(eventService.createDraft(open));
    }

    @Test
    void publishOpenEventInvitesNearbyUsersAndSetsCapacity() {
        EventDetail event = buildEvent(1L, EventStatus.draft, EnrollmentType.OPEN);
        event.setVenueLatitude(40.7128);
        event.setVenueLongitude(-74.0060);
        event.setNotifyRadiusMiles(50);
        event.setMaleSlotLimit(8);
        event.setFemaleSlotLimit(8);
        event.setMatchingOpensAt(null);
        event.setParticipants(null);

        UserProfile nearbyProfile = profileAt(memberUser, 40.7130, -74.0062);
        User admin = new User();
        admin.setId(1L);
        admin.setRole(Role.ADMIN);
        UserProfile adminProfile = profileAt(admin, 40.7128, -74.0060);
        UserProfile orphan = new UserProfile();
        orphan.setLatitude(40.7128);
        orphan.setLongitude(-74.0060);

        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(event));
        when(userProfileRepository.findUserProfilesWithCoordinates(Role.USER))
                .thenReturn(List.of(nearbyProfile, adminProfile, orphan));
        when(eventDetailRepository.save(event)).thenReturn(event);
        EventParticipant invited = participant(event, memberUser, RsvpStatus.pending);
        when(eventParticipantRepository.findByEventIdWithUser(1L)).thenReturn(List.of(invited));
        when(eventParticipantRepository.save(invited)).thenReturn(invited);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 1L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 1L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());

        eventService.publishEvent(1L);

        assertEquals(EventStatus.published, event.getStatus());
        assertEquals(16, event.getMemberCount());
        assertNotNull(event.getMatchingOpensAt());
        verify(emailService).sendEventInvitationEmail(memberUser, event);
        verify(userEventNotificationRepository).save(argThat(n -> "EVENT_INVITE".equals(n.getKind())));
    }

    @Test
    void publishOpenEventAllowsZeroNearbyUsersWithoutSlotLimits() {
        EventDetail event = buildEvent(1L, EventStatus.draft, EnrollmentType.OPEN);
        event.setVenueLatitude(40.7128);
        event.setVenueLongitude(-74.0060);
        event.setNotifyRadiusMiles(null);
        event.setMaleSlotLimit(null);
        event.setFemaleSlotLimit(null);
        event.setParticipants(new ArrayList<>());

        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(event));
        when(userProfileRepository.findUserProfilesWithCoordinates(Role.USER)).thenReturn(List.of());
        when(eventDetailRepository.save(event)).thenReturn(event);
        when(eventParticipantRepository.findByEventIdWithUser(1L)).thenReturn(List.of());

        eventService.publishEvent(1L);
        assertEquals(0, event.getMemberCount());
    }

    @Test
    void publishOpenEventRejectsMissingVenueCoordinates() {
        EventDetail event = buildEvent(1L, EventStatus.draft, EnrollmentType.OPEN);
        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(event));
        assertThrows(BadRequestException.class, () -> eventService.publishEvent(1L));
    }

    @Test
    void enrollUserIntoMatchingOpenEventsCoversSkipAndInvitePaths() {
        assertEquals(0, eventService.enrollUserIntoMatchingOpenEvents(null));

        User admin = new User();
        admin.setId(2L);
        admin.setRole(Role.ADMIN);
        assertEquals(0, eventService.enrollUserIntoMatchingOpenEvents(admin));

        User noProfile = new User();
        noProfile.setId(3L);
        noProfile.setRole(Role.USER);
        assertEquals(0, eventService.enrollUserIntoMatchingOpenEvents(noProfile));

        UserProfile incomplete = new UserProfile();
        memberUser.setProfile(incomplete);
        assertEquals(0, eventService.enrollUserIntoMatchingOpenEvents(memberUser));

        memberUser.setProfile(profileAt(memberUser, 40.7130, -74.0062));

        EventDetail selected = buildEvent(1L, EventStatus.published, EnrollmentType.SELECTED);
        EventDetail noVenue = buildEvent(2L, EventStatus.published, EnrollmentType.OPEN);
        EventDetail past = buildEvent(3L, EventStatus.published, EnrollmentType.OPEN);
        past.setVenueLatitude(40.7128);
        past.setVenueLongitude(-74.0060);
        past.setEventDate(LocalDate.now().minusDays(2));
        EventDetail far = buildEvent(4L, EventStatus.published, EnrollmentType.OPEN);
        far.setVenueLatitude(34.05);
        far.setVenueLongitude(-118.25);
        far.setNotifyRadiusMiles(10);
        EventDetail already = openPublished(5L);
        EventDetail removed = openPublished(6L);
        EventDetail match = openPublished(7L);
        match.setNotifyRadiusMiles(null);
        match.setEventDate(null);

        when(eventDetailRepository.findByStatusOrderByEventDateDescEventTimeDesc(EventStatus.published))
                .thenReturn(List.of(selected, noVenue, past, far, already, removed, match));
        when(eventParticipantRepository.findByEventIdAndUserId(5L, 10L))
                .thenReturn(Optional.of(participant(already, memberUser, RsvpStatus.pending)));
        when(eventParticipantRepository.findByEventIdAndUserId(6L, 10L)).thenReturn(Optional.empty());
        when(eventParticipantRepository.findByEventIdAndUserId(7L, 10L)).thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 6L, "EVENT_REMOVED"))
                .thenReturn(Optional.of(new UserEventNotification()));
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 7L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        when(eventParticipantRepository.save(any(EventParticipant.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 7L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());

        assertEquals(1, eventService.enrollUserIntoMatchingOpenEvents(memberUser));
        verify(emailService).sendEventInvitationEmail(memberUser, match);
    }

    @Test
    void remindParticipantValidatesStatusAndResendsInvite() {
        EventDetail draft = buildEvent(1L, EventStatus.draft, EnrollmentType.SELECTED);
        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(draft));
        assertThrows(BadRequestException.class, () -> eventService.remindParticipant(1L, 10L));

        EventDetail published = buildEvent(2L, EventStatus.published, EnrollmentType.OPEN);
        when(eventDetailRepository.findById(2L)).thenReturn(Optional.of(published));
        when(eventParticipantRepository.findByEventIdAndUserId(2L, 10L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> eventService.remindParticipant(2L, 10L));

        EventParticipant accepted = participant(published, memberUser, RsvpStatus.accepted);
        when(eventParticipantRepository.findByEventIdAndUserId(2L, 10L)).thenReturn(Optional.of(accepted));
        assertThrows(BadRequestException.class, () -> eventService.remindParticipant(2L, 10L));

        EventParticipant pending = participant(published, memberUser, RsvpStatus.pending);
        when(eventParticipantRepository.findByEventIdAndUserId(2L, 10L)).thenReturn(Optional.of(pending));
        UserEventNotification existingInvite = new UserEventNotification();
        existingInvite.setKind("EVENT_INVITE");
        UserEventNotification removed = new UserEventNotification();
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 2L, "EVENT_REMOVED"))
                .thenReturn(Optional.of(removed));
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 2L, "EVENT_INVITE"))
                .thenReturn(Optional.of(existingInvite));
        doThrow(new RuntimeException("smtp")).when(emailService).sendEventInvitationEmail(memberUser, published);

        assertNotNull(eventService.remindParticipant(2L, 10L));
        verify(userEventNotificationRepository).delete(removed);
        verify(userEventNotificationRepository).save(existingInvite);
        assertTrue(existingInvite.getBody().contains("book your slot"));
    }

    @Test
    void removeParticipantCoversOpenRefundAndNotificationBranches() {
        EventDetail published = buildEvent(1L, EventStatus.published, EnrollmentType.OPEN);
        published.setTitle("T".repeat(300));
        EventParticipant participant = participant(published, memberUser, RsvpStatus.accepted);
        participant.setBookingTokensSpent(1);
        UserEventNotification invite = new UserEventNotification();
        UserEventNotification existingRemoved = new UserEventNotification();
        existingRemoved.setKind("EVENT_REMOVED");

        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(published));
        when(eventParticipantRepository.findByEventIdAndUserId(1L, 10L)).thenReturn(Optional.of(participant));
        when(userTokenService.refundTokens(memberUser, 1)).thenReturn(11);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 1L, "EVENT_INVITE"))
                .thenReturn(Optional.of(invite));
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 1L, "EVENT_REMOVED"))
                .thenReturn(Optional.of(existingRemoved));
        when(eventParticipantRepository.findByEventIdWithUser(1L)).thenReturn(List.of());
        doThrow(new RuntimeException("mail")).when(emailService)
                .sendEventRemovalEmail(memberUser, published, 1, 11);

        eventService.removeParticipant(1L, 10L);
        assertTrue(invite.isSeen());
        assertTrue(invite.isDismissed());
        assertEquals(255, existingRemoved.getTitle().length());
        verify(eventDetailRepository, never()).save(published);

        EventParticipant unpaid = participant(published, memberUser, RsvpStatus.pending);
        unpaid.setBookingTokensSpent(0);
        when(eventParticipantRepository.findByEventIdAndUserId(1L, 10L)).thenReturn(Optional.of(unpaid));
        when(userTokenService.getBalance(memberUser)).thenReturn(11);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 1L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 1L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        doNothing().when(emailService).sendEventRemovalEmail(memberUser, published, 0, 11);

        eventService.removeParticipant(1L, 10L);
        verify(userTokenService, atLeastOnce()).getBalance(memberUser);
    }

    @Test
    void updateEventCoversOpenDraftPublishedNotifyAndCompleted() {
        EventDetail draft = buildEvent(1L, EventStatus.draft, EnrollmentType.SELECTED);
        draft.setParticipants(new ArrayList<>());
        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(draft));
        when(eventDetailRepository.save(draft)).thenReturn(draft);
        when(eventParticipantRepository.findByEventIdWithUser(1L)).thenReturn(List.of());

        eventService.updateEvent(1L, openRequest(4, 4, 40.7, -74.0, 20));
        assertEquals(EnrollmentType.OPEN, draft.getEnrollmentType());

        EventDetail published = buildEvent(2L, EventStatus.published, EnrollmentType.OPEN);
        published.setEventCode("NY-36061-2");
        when(eventDetailRepository.findById(2L)).thenReturn(Optional.of(published));
        when(eventDetailRepository.save(published)).thenReturn(published);
        EventParticipant p = participant(published, memberUser, RsvpStatus.accepted);
        when(eventParticipantRepository.findByEventIdWithUser(2L)).thenReturn(List.of(p));
        doThrow(new RuntimeException("mail")).when(emailService).sendEventUpdateEmail(memberUser, published);

        EventUpsertRequest notify = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(), true,
                "OPEN", 50, 4, 4, 40.7, -74.0, 20
        );
        eventService.updateEvent(2L, notify);
        verify(emailService).sendEventUpdateEmail(memberUser, published);

        EventDetail completed = buildEvent(3L, EventStatus.completed, EnrollmentType.SELECTED);
        when(eventDetailRepository.findById(3L)).thenReturn(Optional.of(completed));
        EventUpsertRequest selected = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(10L), false,
                null, 0, null, null, null, null, 100
        );
        assertThrows(BadRequestException.class, () -> eventService.updateEvent(3L, selected));
    }

    @Test
    void updatePublishedSelectedRejectsEmptyMembersAndMissingUserOnAdd() {
        EventDetail published = buildEvent(1L, EventStatus.published, EnrollmentType.SELECTED);
        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(published));

        EventUpsertRequest empty = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(), false,
                "SELECTED", 0, null, null, null, null, 100
        );
        assertThrows(BadRequestException.class, () -> eventService.updateEvent(1L, empty));
    }

    @Test
    void createDraftRejectsAdminMembersAndNullMemberList() {
        EventUpsertRequest noMembers = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), null, false,
                "  ", 0, null, null, null, null, 100
        );
        assertThrows(BadRequestException.class, () -> eventService.createDraft(noMembers));

        User admin = new User();
        admin.setId(10L);
        admin.setRole(Role.ADMIN);
        when(userRepository.findAllById(anySet())).thenReturn(List.of(admin));
        EventUpsertRequest selected = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(10L), false,
                "SELECTED", 0, null, null, null, null, 100
        );
        assertThrows(BadRequestException.class, () -> eventService.createDraft(selected));
    }

    @Test
    void getEventUsesSubscriptionIdsWhenRepositoryReturnsNull() {
        EventDetail event = buildEvent(1L, EventStatus.published, EnrollmentType.SELECTED);
        EventParticipant participant = participant(event, memberUser, RsvpStatus.declined);
        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(event));
        when(eventParticipantRepository.findByEventIdWithUser(1L)).thenReturn(List.of(participant));
        when(subscriptionRepository.findActiveSubscribedUserIds(any())).thenReturn(null);

        assertEquals(0, eventService.getEvent(1L).confirmedCount());
    }

    @Test
    void wasRemovedFromEventReadsNotificationStore() {
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 1L, "EVENT_REMOVED"))
                .thenReturn(Optional.of(new UserEventNotification()));
        assertTrue(eventService.wasRemovedFromEvent(10L, 1L));
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 2L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        assertFalse(eventService.wasRemovedFromEvent(10L, 2L));
    }

    @Test
    void removeParticipantThrowsWhenMissing() {
        EventDetail published = buildEvent(1L, EventStatus.published, EnrollmentType.SELECTED);
        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(published));
        when(eventParticipantRepository.findByEventIdAndUserId(1L, 10L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> eventService.removeParticipant(1L, 10L));
        when(eventDetailRepository.findById(99L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> eventService.getEvent(99L));
    }

    @Test
    void remainingEventBranchesCoverCapacityPublishAndUpdateFallbacks() {
        EventDetail openMissingLng = buildEvent(1L, EventStatus.draft, EnrollmentType.OPEN);
        openMissingLng.setVenueLatitude(40.7);
        when(eventDetailRepository.findById(1L)).thenReturn(Optional.of(openMissingLng));
        assertThrows(BadRequestException.class, () -> eventService.publishEvent(1L));

        EventDetail selectedPublished = buildEvent(2L, EventStatus.draft, null);
        EventParticipant p = participant(selectedPublished, memberUser, RsvpStatus.pending);
        selectedPublished.setParticipants(new ArrayList<>(List.of(p)));
        selectedPublished.setMatchingOpensAt(LocalDateTime.of(2026, 1, 1, 12, 0));
        selectedPublished.setEventTime(null);
        when(eventDetailRepository.findById(2L)).thenReturn(Optional.of(selectedPublished));
        when(eventDetailRepository.save(selectedPublished)).thenReturn(selectedPublished);
        when(eventParticipantRepository.findByEventIdWithUser(2L)).thenReturn(List.of(p));
        when(eventParticipantRepository.save(p)).thenReturn(p);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 2L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 2L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());
        eventService.publishEvent(2L);

        EventDetail openMaleOnly = buildEvent(3L, EventStatus.draft, EnrollmentType.OPEN);
        openMaleOnly.setVenueLatitude(40.7128);
        openMaleOnly.setVenueLongitude(-74.0060);
        openMaleOnly.setMaleSlotLimit(-2);
        openMaleOnly.setFemaleSlotLimit(null);
        openMaleOnly.setNotifyRadiusMiles(25);
        when(eventDetailRepository.findById(3L)).thenReturn(Optional.of(openMaleOnly));
        when(userProfileRepository.findUserProfilesWithCoordinates(Role.USER)).thenReturn(List.of());
        when(eventDetailRepository.save(openMaleOnly)).thenReturn(openMaleOnly);
        when(eventParticipantRepository.findByEventIdWithUser(3L)).thenReturn(List.of());
        eventService.publishEvent(3L);

        EventDetail openFemaleOnly = buildEvent(4L, EventStatus.draft, EnrollmentType.OPEN);
        openFemaleOnly.setVenueLatitude(40.7128);
        openFemaleOnly.setVenueLongitude(-74.0060);
        openFemaleOnly.setMaleSlotLimit(null);
        openFemaleOnly.setFemaleSlotLimit(-1);
        when(eventDetailRepository.findById(4L)).thenReturn(Optional.of(openFemaleOnly));
        when(userProfileRepository.findUserProfilesWithCoordinates(Role.USER))
                .thenReturn(List.of(profileAt(memberUser, 40.7128, -74.0060)));
        when(eventDetailRepository.save(openFemaleOnly)).thenReturn(openFemaleOnly);
        when(eventParticipantRepository.findByEventIdWithUser(4L)).thenReturn(List.of());
        eventService.publishEvent(4L);
        assertEquals(1, openFemaleOnly.getMemberCount());

        EventDetail draft = buildEvent(5L, EventStatus.draft, EnrollmentType.OPEN);
        draft.setEventCode("  ");
        draft.setMemberCount(12);
        draft.setParticipants(new ArrayList<>());
        when(eventDetailRepository.findById(5L)).thenReturn(Optional.of(draft));
        when(eventDetailRepository.countByEventCodePrefix("NY-36061")).thenReturn(2L);
        when(eventDetailRepository.save(draft)).thenReturn(draft);
        when(eventParticipantRepository.findByEventIdWithUser(5L)).thenReturn(List.of());
        EventUpsertRequest maleOnly = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(), false,
                null, null, 6, null, 40.7, -74.0, 20
        );
        eventService.updateEvent(5L, maleOnly);

        EventDetail cancelled = buildEvent(6L, EventStatus.cancelled, null);
        when(eventDetailRepository.findById(6L)).thenReturn(Optional.of(cancelled));
        EventUpsertRequest selected = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(10L), false,
                null, 0, null, null, null, null, 100
        );
        assertThrows(BadRequestException.class, () -> eventService.updateEvent(6L, selected));

        assertNull(ReflectionTestUtils.invokeMethod(EventService.class, "truncate", new Object[]{null}));
        assertEquals("short", ReflectionTestUtils.invokeMethod(EventService.class, "truncate", "short"));
    }

    @Test
    void remainingPublishEnrollCapacityAndMergeBranches() {
        EventDetail noDate = buildEvent(8L, EventStatus.draft, EnrollmentType.SELECTED);
        EventParticipant seated = participant(noDate, memberUser, RsvpStatus.pending);
        noDate.setParticipants(new ArrayList<>(List.of(seated)));
        noDate.setMatchingOpensAt(null);
        noDate.setEventDate(null);
        noDate.setEventTime(LocalTime.of(18, 0));
        when(eventDetailRepository.findById(8L)).thenReturn(Optional.of(noDate));
        when(eventDetailRepository.save(noDate)).thenReturn(noDate);
        when(eventParticipantRepository.findByEventIdWithUser(8L)).thenReturn(List.of(seated));
        when(eventParticipantRepository.save(seated)).thenReturn(seated);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 8L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 8L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());
        eventService.publishEvent(8L);

        EventDetail noTime = buildEvent(9L, EventStatus.draft, EnrollmentType.SELECTED);
        EventParticipant seated2 = participant(noTime, memberUser, RsvpStatus.pending);
        noTime.setParticipants(new ArrayList<>(List.of(seated2)));
        noTime.setMatchingOpensAt(null);
        noTime.setEventTime(null);
        when(eventDetailRepository.findById(9L)).thenReturn(Optional.of(noTime));
        when(eventDetailRepository.save(noTime)).thenReturn(noTime);
        when(eventParticipantRepository.findByEventIdWithUser(9L)).thenReturn(List.of(seated2));
        when(eventParticipantRepository.save(seated2)).thenReturn(seated2);
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 9L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 9L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());
        eventService.publishEvent(9L);

        UserProfile lonMissing = new UserProfile();
        lonMissing.setLatitude(40.7);
        memberUser.setProfile(lonMissing);
        assertEquals(0, eventService.enrollUserIntoMatchingOpenEvents(memberUser));

        memberUser.setProfile(profileAt(memberUser, 40.7130, -74.0062));
        EventDetail future = openPublished(10L);
        future.setEventDate(LocalDate.now().plusDays(3));
        when(eventDetailRepository.findByStatusOrderByEventDateDescEventTimeDesc(EventStatus.published))
                .thenReturn(List.of(future));
        when(eventParticipantRepository.findByEventIdAndUserId(10L, 10L)).thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 10L, "EVENT_REMOVED"))
                .thenReturn(Optional.empty());
        when(userEventNotificationRepository.findByUserIdAndEventIdAndKind(10L, 10L, "EVENT_INVITE"))
                .thenReturn(Optional.empty());
        when(eventParticipantRepository.save(any(EventParticipant.class))).thenAnswer(inv -> inv.getArgument(0));
        assertEquals(1, eventService.enrollUserIntoMatchingOpenEvents(memberUser));

        EventUpsertRequest missingLon = openRequest(2, 2, 40.7, null, 10);
        assertThrows(BadRequestException.class, () -> eventService.createDraft(missingLon));

        EventDetail draftOpen = buildEvent(11L, EventStatus.draft, EnrollmentType.OPEN);
        draftOpen.setMemberCount(18);
        draftOpen.setParticipants(new ArrayList<>());
        when(eventDetailRepository.findById(11L)).thenReturn(Optional.of(draftOpen));
        when(eventDetailRepository.save(draftOpen)).thenReturn(draftOpen);
        when(eventParticipantRepository.findByEventIdWithUser(11L)).thenReturn(List.of());
        EventUpsertRequest noSlots = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(), false,
                "OPEN", 0, null, null, 40.7, -74.0, 20
        );
        eventService.updateEvent(11L, noSlots);
        assertEquals(18, draftOpen.getMemberCount());

        EventDetail draftDated = buildEvent(12L, EventStatus.draft, EnrollmentType.OPEN);
        draftDated.setParticipants(new ArrayList<>());
        when(eventDetailRepository.findById(12L)).thenReturn(Optional.of(draftDated));
        when(eventDetailRepository.save(draftDated)).thenReturn(draftDated);
        when(eventParticipantRepository.findByEventIdWithUser(12L)).thenReturn(List.of());
        EventUpsertRequest nullDate = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                null, LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(), false,
                "OPEN", 0, 2, 2, 40.7, -74.0, 20
        );
        eventService.updateEvent(12L, nullDate);

        EventDetail publishedSelected = buildEvent(13L, EventStatus.published, EnrollmentType.SELECTED);
        when(eventDetailRepository.findById(13L)).thenReturn(Optional.of(publishedSelected));
        EventUpsertRequest nullMembers = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), null, false,
                "SELECTED", 0, null, null, null, null, 100
        );
        assertThrows(BadRequestException.class, () -> eventService.updateEvent(13L, nullMembers));

        EventDetail assigned = buildEvent(14L, EventStatus.draft, EnrollmentType.SELECTED);
        assigned.setParticipants(new ArrayList<>(List.of(participant(assigned, memberUser, RsvpStatus.pending))));
        ReflectionTestUtils.invokeMethod(eventService, "assignUsers", assigned, List.of(memberUser), "SELECTED");
        assertEquals(1, assigned.getParticipants().size());

        EventUpsertRequest nullType = new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(10L), false,
                null, 0, null, null, null, null, 100
        );
        when(userRepository.findAllById(any())).thenReturn(List.of(memberUser));
        when(eventDetailRepository.countByEventCodePrefix("NY-36061")).thenReturn(0L);
        when(eventDetailRepository.save(any(EventDetail.class))).thenAnswer(inv -> {
            EventDetail saved = inv.getArgument(0);
            saved.setId(15L);
            return saved;
        });
        when(eventDetailRepository.findById(15L)).thenAnswer(inv -> Optional.of(buildEvent(15L, EventStatus.draft, EnrollmentType.SELECTED)));
        when(eventParticipantRepository.findByEventIdWithUser(15L)).thenReturn(List.of());
        assertNotNull(eventService.createDraft(nullType));
    }

    private static EventUpsertRequest openRequest(Integer male, Integer female, Double lat, Double lng, Integer radius) {
        return new EventUpsertRequest(
                "Mixer", "Description", "Venue", "Location",
                LocalDate.now().plusDays(14), LocalTime.of(18, 0),
                "ny", "36061", List.of("Dinner"), List.of(), false,
                "OPEN", 100, male, female, lat, lng, radius
        );
    }

    private static EventDetail openPublished(Long id) {
        EventDetail event = buildEvent(id, EventStatus.published, EnrollmentType.OPEN);
        event.setVenueLatitude(40.7128);
        event.setVenueLongitude(-74.0060);
        event.setNotifyRadiusMiles(50);
        return event;
    }

    private static EventDetail buildEvent(Long id, EventStatus status, EnrollmentType type) {
        EventDetail event = new EventDetail();
        event.setId(id);
        event.setEventCode("NY-36061-" + id);
        event.setTitle("Mixer");
        event.setVenueName("Venue");
        event.setLocation("Location");
        event.setEventDate(LocalDate.now().plusDays(14));
        event.setEventTime(LocalTime.of(18, 0));
        event.setStatus(status);
        event.setEnrollmentType(type);
        event.setCreatedAt(LocalDateTime.now());
        event.setUpdatedAt(LocalDateTime.now());
        event.setParticipants(new ArrayList<>());
        return event;
    }

    private static EventParticipant participant(EventDetail event, User user, RsvpStatus status) {
        EventParticipant participant = new EventParticipant();
        participant.setId(100L);
        participant.setEvent(event);
        participant.setUser(user);
        participant.setRsvpStatus(status);
        participant.setVerificationStatus(VerificationStatus.Pending);
        participant.setAssignedAt(LocalDateTime.now());
        return participant;
    }

    private static UserProfile profileAt(User user, double lat, double lng) {
        UserProfile profile = new UserProfile();
        profile.setUser(user);
        profile.setLatitude(lat);
        profile.setLongitude(lng);
        return profile;
    }
}
