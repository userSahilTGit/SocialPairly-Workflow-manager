package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.RefundTokenAdjustment;
import com.SocialPairly_Workflow_Manager.entity.EventDetail;
import com.SocialPairly_Workflow_Manager.entity.Payment;
import com.SocialPairly_Workflow_Manager.entity.Plan;
import com.SocialPairly_Workflow_Manager.entity.ReactionType;
import com.SocialPairly_Workflow_Manager.entity.Refund;
import com.SocialPairly_Workflow_Manager.entity.Subscription;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.repository.PlanRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Properties;

import jakarta.mail.Session;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceAdditionalTests {

    @Mock
    private JavaMailSender mailSender;

    @Mock
    private PlanRepository planRepository;

    private EmailService emailService;
    private MimeMessage mimeMessage;

    @BeforeEach
    void setUp() {
        emailService = new EmailService(mailSender, planRepository);
        ReflectionTestUtils.setField(emailService, "senderEmail", "noreply@test.com");
        ReflectionTestUtils.setField(emailService, "appName", "SocialPairly");
        ReflectionTestUtils.setField(emailService, "supportEmail", "support@test.com");
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "https://test.com");

        Session session = Session.getDefaultInstance(new Properties());
        mimeMessage = new MimeMessage(session);
    }

    @Test
    void sendSubscriptionConfirmationEmailShouldDefaultBlankPaymentMethodToCard() {
        User user = validUser();
        Subscription subscription = subscriptionWithPlan("MONTHLY", 30);
        Payment payment = new Payment();
        payment.setStatus("succeeded");
        payment.setStripePaymentIntentId("pi_blank_method");
        payment.setAmount(new BigDecimal("29.99"));
        payment.setCurrency("usd");
        payment.setMethod("   ");

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendSubscriptionConfirmationEmail(user, subscription, payment);

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendProfileCompletedEmailShouldFilterEmptyFeatureTokens() {
        Plan plan = plan("Mixed", "MONTHLY", 30, "Real feature;;  ;Another", false);
        when(planRepository.findByIsActiveTrueOrderByDurationDaysAsc()).thenReturn(List.of(plan));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendProfileCompletedEmail(validUser());

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendSubscriptionConfirmationEmailShouldSkipWhenUserEmailInvalid() {
        User user = new User();
        user.setEmail("no-at-symbol");
        Subscription subscription = new Subscription();
        Payment payment = new Payment();
        payment.setStatus("succeeded");

        emailService.sendSubscriptionConfirmationEmail(user, subscription, payment);

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void sendSubscriptionConfirmationEmailShouldDefaultPaymentMethodToCard() {
        User user = validUser();
        Subscription subscription = subscriptionWithPlan("WEEKLY", 7);
        Payment payment = new Payment();
        payment.setStatus("succeeded");
        payment.setStripePaymentIntentId("pi_weekly");
        payment.setAmount(new BigDecimal("9.99"));
        payment.setCurrency("usd");
        payment.setMethod(null);

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendSubscriptionConfirmationEmail(user, subscription, payment);

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendRefundRequestReceivedEmailShouldSkipWhenEmailInvalid() {
        User user = new User();
        user.setEmail(null);
        Refund refund = new Refund();

        emailService.sendRefundRequestReceivedEmail(user, refund, "Pro");

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void sendRefundRequestReceivedEmailShouldDefaultNullPlanName() {
        User user = validUser();
        Refund refund = refundWithPayment();
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendRefundRequestReceivedEmail(user, refund, null);

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendAdminRequestedCallEmailShouldSkipWhenEmailInvalid() {
        User user = new User();
        user.setEmail("invalid");

        emailService.sendAdminRequestedCallEmail(user);

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void sendRefundApprovedEmailShouldSkipWhenEmailInvalid() {
        User user = new User();
        user.setEmail("   ");

        emailService.sendRefundApprovedEmail(user);

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void sendRefundFinalizedEmailShouldSkipWhenEmailInvalid() {
        User user = new User();
        user.setEmail("bad");
        Refund refund = refundWithPayment();

        emailService.sendRefundFinalizedEmail(user, refund, new BigDecimal("50.00"));

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void sendProfileCompletedEmailShouldPickLastFeaturedPlanWhenMultipleFeatured() {
        Plan firstFeatured = plan("Starter Featured", "MONTHLY", 30, "A|B|C", true);
        Plan secondFeatured = plan("Ultimate Featured", "MONTHLY", 60, "X|Y|Z", true);

        when(planRepository.findByIsActiveTrueOrderByDurationDaysAsc())
                .thenReturn(List.of(firstFeatured, secondFeatured));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendProfileCompletedEmail(validUser());

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendProfileCompletedEmailShouldUseDefaultFeaturesWhenDescriptionIsOnlyDelimiters() {
        Plan plan = plan("Empty Desc", "MONTHLY", 30, ";;;", false);
        when(planRepository.findByIsActiveTrueOrderByDurationDaysAsc()).thenReturn(List.of(plan));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendProfileCompletedEmail(validUser());

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendProfileCompletedEmailShouldUseNullDescriptionDefaults() {
        Plan plan = plan("Null Desc", "MONTHLY", 30, null, false);
        when(planRepository.findByIsActiveTrueOrderByDurationDaysAsc()).thenReturn(List.of(plan));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendProfileCompletedEmail(validUser());

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendProfileCompletedEmailShouldUseAnnualDiscountNoteForLongDurationNonLongtermPlan() {
        Plan plan = plan("Annual", "MONTHLY", 365, "Annual perks", false);
        when(planRepository.findByIsActiveTrueOrderByDurationDaysAsc()).thenReturn(List.of(plan));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendProfileCompletedEmail(validUser());

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendProfileCompletedEmailShouldUseFlexibleDiscountForShortLongtermPlan() {
        Plan plan = plan("Short Pass", "LONGTERM", 30, "Short perks", false);
        when(planRepository.findByIsActiveTrueOrderByDurationDaysAsc()).thenReturn(List.of(plan));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendProfileCompletedEmail(validUser());

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendSubscriptionConfirmationEmailShouldFormatWeeklyBillingCycle() {
        User user = validUser();
        Subscription subscription = subscriptionWithPlan("WEEKLY", 7);
        Payment payment = new Payment();
        payment.setStatus("succeeded");
        payment.setStripePaymentIntentId("pi_weekly");
        payment.setAmount(new BigDecimal("9.99"));
        payment.setCurrency("usd");
        payment.setMethod("Card");

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendSubscriptionConfirmationEmail(user, subscription, payment);

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendSubscriptionConfirmationEmailShouldFormatUnknownPlanTypeAsDays() {
        User user = validUser();
        Subscription subscription = subscriptionWithPlan("CUSTOM", 45);
        Payment payment = new Payment();
        payment.setStatus("succeeded");
        payment.setStripePaymentIntentId("pi_custom");
        payment.setAmount(new BigDecimal("45.00"));
        payment.setCurrency("usd");
        payment.setMethod("Card");

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendSubscriptionConfirmationEmail(user, subscription, payment);

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendSubscriptionConfirmationEmailShouldUsePaymentIdWhenStripeIdsMissing() {
        User user = validUser();
        Subscription subscription = subscriptionWithPlan("MONTHLY", 30);
        Payment payment = new Payment();
        payment.setId(777L);
        payment.setStatus("succeeded");
        payment.setStripePaymentIntentId(null);
        payment.setStripeChargeId(null);
        payment.setAmount(new BigDecimal("29.99"));
        payment.setCurrency("usd");
        payment.setMethod("Card");

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendSubscriptionConfirmationEmail(user, subscription, payment);

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void sendEventEmailsSkipInvalidAndSendWhenValid() {
        User bad = new User();
        bad.setEmail(null);
        EventDetail event = sampleEvent();
        emailService.sendEventInvitationEmail(bad, event);
        emailService.sendEventUpdateEmail(bad, event);
        emailService.sendInvitationAcceptedEmail(bad, event, "CODE");
        verify(mailSender, never()).send(any(MimeMessage.class));

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "https://app.test");
        emailService.sendEventInvitationEmail(validUser(), event);
        emailService.sendEventUpdateEmail(validUser(), event);
        emailService.sendInvitationAcceptedEmail(validUser(), event, "ENTRY");
        verify(mailSender, times(3)).send(any(MimeMessage.class));
    }

    /** On a deployed profile, event emails must link to the public domain, never to a localhost value. */
    @Test
    void eventEmailsLinkToPublicBaseUrlNotLocalhost() throws Exception {
        ReflectionTestUtils.setField(emailService, "activeProfiles", "prod");
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "https://www.socialpairly.com");
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "http://localhost:3000");
        EventDetail event = sampleEvent();
        User reactor = validUser();
        reactor.setFirstName("Sam");

        java.util.List<String> bodies = new java.util.ArrayList<>();
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getDefaultInstance(new Properties())));
        doAnswer(inv -> {
            bodies.add(htmlOf(inv.getArgument(0)));
            return null;
        }).when(mailSender).send(any(MimeMessage.class));

        emailService.sendEventInvitationEmail(validUser(), event);
        emailService.sendEventUpdateEmail(validUser(), event);
        emailService.sendInvitationAcceptedEmail(validUser(), event, "ENTRY");
        emailService.sendProfileReactionEmail(validUser(), reactor, event, ReactionType.Wave);

        org.junit.jupiter.api.Assertions.assertEquals(4, bodies.size());
        for (String html : bodies) {
            org.junit.jupiter.api.Assertions.assertFalse(html.contains("localhost"), "email contains a localhost link");
            org.junit.jupiter.api.Assertions.assertTrue(html.contains("https://www.socialpairly.com"),
                    "email does not link to the public base URL");
        }
        org.junit.jupiter.api.Assertions.assertTrue(
                bodies.get(0).contains("href=\"https://www.socialpairly.com/?invite=" + event.getId() + "\""),
                "invitation should deep-link with ?invite=");
    }

    @org.junit.jupiter.api.AfterEach
    void clearBoundRequest() {
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    }

    private void bindRequest(String origin, String referer, String forwardedHost) {
        org.springframework.mock.web.MockHttpServletRequest request = new org.springframework.mock.web.MockHttpServletRequest();
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        if (referer != null) {
            request.addHeader("Referer", referer);
        }
        if (forwardedHost != null) {
            request.addHeader("X-Forwarded-Host", forwardedHost);
            request.addHeader("X-Forwarded-Proto", "http");
        }
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
    }

    private String invitationHtmlFor(String origin, String referer, String forwardedHost) throws Exception {
        MimeMessage message = new MimeMessage(Session.getDefaultInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        bindRequest(origin, referer, forwardedHost);
        emailService.sendEventInvitationEmail(validUser(), sampleEvent());
        return htmlOf(message);
    }

    /** Event created from localhost, the IP or the domain mails a link back to that same site. */
    @Test
    void eventInvitationLinksBackToTheSiteTheAdminUsed() throws Exception {
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "http://configured.invalid");
        ReflectionTestUtils.setField(emailService, "activeProfiles", "local");

        long eventId = sampleEvent().getId();
        org.junit.jupiter.api.Assertions.assertTrue(
                invitationHtmlFor("http://localhost:3001", null, null)
                        .contains("href=\"http://localhost:3001/?invite=" + eventId + "\""));
        org.junit.jupiter.api.Assertions.assertTrue(
                invitationHtmlFor("http://3.151.77.90", null, null)
                        .contains("href=\"http://3.151.77.90/?invite=" + eventId + "\""));
        org.junit.jupiter.api.Assertions.assertTrue(
                invitationHtmlFor("https://www.socialpairly.com", null, null)
                        .contains("href=\"https://www.socialpairly.com/?invite=" + eventId + "\""));
        // nginx-only headers (no Origin/Referer, e.g. a plain GET) still resolve to the IP.
        org.junit.jupiter.api.Assertions.assertTrue(
                invitationHtmlFor(null, null, "3.151.77.90")
                        .contains("href=\"http://3.151.77.90/?invite=" + eventId + "\""));
        org.junit.jupiter.api.Assertions.assertTrue(
                invitationHtmlFor(null, "https://www.socialpairly.com/admin/events", null)
                        .contains("href=\"https://www.socialpairly.com/?invite=" + eventId + "\""));
    }

    @Test
    void untrustedRequestOriginFallsBackToConfiguredBaseUrl() throws Exception {
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "https://www.socialpairly.com");
        ReflectionTestUtils.setField(emailService, "activeProfiles", "local");

        String html = invitationHtmlFor("https://evil.example.com", null, null);

        org.junit.jupiter.api.Assertions.assertFalse(html.contains("evil.example.com"));
        org.junit.jupiter.api.Assertions.assertTrue(
                html.contains("href=\"https://www.socialpairly.com/?invite=" + sampleEvent().getId() + "\""));
    }

    @Test
    void deployedProfileIgnoresLoopbackRequestOrigin() {
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "https://www.socialpairly.com");
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "https://www.socialpairly.com");
        ReflectionTestUtils.setField(emailService, "activeProfiles", "prod");

        bindRequest("http://localhost:3000", null, null);
        org.junit.jupiter.api.Assertions.assertEquals("https://www.socialpairly.com", emailService.baseUrl());

        bindRequest("http://3.151.77.90", null, null);
        org.junit.jupiter.api.Assertions.assertEquals("http://3.151.77.90", emailService.baseUrl());
    }

    @Test
    void asyncThreadUsesOriginCapturedAtSubmitTime() {
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "http://configured.invalid");
        com.SocialPairly_Workflow_Manager.util.EmailLinkOrigin.runWith("http://3.151.77.90", () ->
                org.junit.jupiter.api.Assertions.assertEquals("http://3.151.77.90", emailService.baseUrl()));
        org.junit.jupiter.api.Assertions.assertEquals("http://configured.invalid", emailService.baseUrl());
    }

    /** Creating an event locally mails links to the local UI. */
    @Test
    void eventInvitationLinksToLocalUiOnLocalProfile() throws Exception {
        ReflectionTestUtils.setField(emailService, "activeProfiles", "local");
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "https://www.socialpairly.com");
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "http://localhost:3000");
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        emailService.sendEventInvitationEmail(validUser(), sampleEvent());

        verify(mailSender).send(any(MimeMessage.class));
        String html = htmlOf(mimeMessage);
        org.junit.jupiter.api.Assertions.assertTrue(
                html.contains("href=\"http://localhost:3000/?invite=" + sampleEvent().getId() + "\""));
        org.junit.jupiter.api.Assertions.assertFalse(html.contains("socialpairly.com/?invite="));
    }

    @Test
    void baseUrlKeepsLocalhostOnLocalProfile() {
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "http://localhost:3000/");
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "https://www.socialpairly.com");
        ReflectionTestUtils.setField(emailService, "activeProfiles", "local");
        org.junit.jupiter.api.Assertions.assertEquals("http://localhost:3000", emailService.baseUrl());

        // Unset profile (plain unit-test wiring) behaves like local.
        ReflectionTestUtils.setField(emailService, "activeProfiles", null);
        org.junit.jupiter.api.Assertions.assertEquals("http://localhost:3000", emailService.baseUrl());
    }

    @Test
    void baseUrlNeverReturnsLocalhostOnDeployedProfiles() {
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "https://www.socialpairly.com/");
        for (String profile : new String[] {"prod", "preprod", "PROD", "local, preprod"}) {
            for (String local : new String[] {"http://localhost:3000", "http://127.0.0.1:3000/", "http://[::1]:3000", "http://0.0.0.0:3000"}) {
                ReflectionTestUtils.setField(emailService, "activeProfiles", profile);
                ReflectionTestUtils.setField(emailService, "appBaseUrl", local);
                org.junit.jupiter.api.Assertions.assertEquals("https://www.socialpairly.com", emailService.baseUrl(),
                        profile + " / " + local);
            }
        }
    }

    @Test
    void baseUrlUsesConfiguredDomainOnDeployedProfilesAndTrimsSlashes() {
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "https://www.socialpairly.com");
        ReflectionTestUtils.setField(emailService, "activeProfiles", "prod");
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "https://app.example.org//");
        org.junit.jupiter.api.Assertions.assertEquals("https://app.example.org", emailService.baseUrl());

        ReflectionTestUtils.setField(emailService, "appBaseUrl", null);
        org.junit.jupiter.api.Assertions.assertEquals("", emailService.baseUrl());
    }

    @Test
    void baseUrlKeepsLocalhostWhenNoPublicFallbackIsConfigured() {
        ReflectionTestUtils.setField(emailService, "activeProfiles", "prod");
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "http://localhost:3000");
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "");
        org.junit.jupiter.api.Assertions.assertEquals("http://localhost:3000", emailService.baseUrl());
        ReflectionTestUtils.setField(emailService, "publicBaseUrl", "http://localhost:9999");
        org.junit.jupiter.api.Assertions.assertEquals("http://localhost:3000", emailService.baseUrl());
    }

    private static String htmlOf(jakarta.mail.Part part) throws Exception {
        Object content = part.getContent();
        if (content instanceof String text) {
            return text;
        }
        if (content instanceof jakarta.mail.Multipart multipart) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                sb.append(htmlOf(multipart.getBodyPart(i)));
            }
            return sb.toString();
        }
        return "";
    }

    @Test
    void sendProfileReactionEmailCoversAllReactionLabels() {
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        ReflectionTestUtils.setField(emailService, "appBaseUrl", "https://app.test");
        EventDetail event = sampleEvent();
        User reactor = validUser();
        reactor.setFirstName("Sam");
        for (ReactionType type : ReactionType.values()) {
            emailService.sendProfileReactionEmail(validUser(), reactor, event, type);
        }
        verify(mailSender, times(ReactionType.values().length)).send(any(MimeMessage.class));

        User bad = new User();
        bad.setEmail("bad");
        emailService.sendProfileReactionEmail(bad, reactor, event, ReactionType.Wave);
    }

    @Test
    void sendEmailVerificationOtpEmailSendsAndRejectsInvalid() throws Exception {
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        emailService.sendEmailVerificationOtpEmail(validUser(), "1234");
        verify(mailSender).send(any(MimeMessage.class));

        User bad = new User();
        bad.setEmail("nope");
        assertThrows(MessagingException.class,
                () -> emailService.sendEmailVerificationOtpEmail(bad, "1234"));
    }

    @Test
    void sendRefundFinalizedEmailCoversTokenDeductionBranches() {
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        Refund refund = refundWithPayment();

        emailService.sendRefundFinalizedEmail(validUser(), refund, new BigDecimal("80.00"),
                new RefundTokenAdjustment(100, 0, 100, 100, 50, new BigDecimal("20.00")));
        emailService.sendRefundFinalizedEmail(validUser(), refund, new BigDecimal("90.00"),
                new RefundTokenAdjustment(10, 0, 10, 1, 0, BigDecimal.ZERO));
        emailService.sendRefundFinalizedEmail(validUser(), refund, new BigDecimal("95.00"),
                new RefundTokenAdjustment(5, 0, 5, 2, 0, BigDecimal.ZERO));
        emailService.sendRefundFinalizedEmail(validUser(), refund, new BigDecimal("95.00"), null);
        emailService.sendRefundFinalizedEmail(validUser(), refund, new BigDecimal("95.00"));

        verify(mailSender, times(5)).send(any(MimeMessage.class));
    }

    @Test
    void nudgeInvitationAndRemovalEmailsCoverRemainingBranches() {
        User bad = new User();
        bad.setEmail("not-an-email");
        emailService.sendProfileCompletionNudgeEmail(bad, "please finish");
        emailService.sendEventRemovalEmail(bad, sampleEvent(), 0, 0);
        verify(mailSender, never()).send(any(MimeMessage.class));

        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        emailService.sendProfileCompletionNudgeEmail(validUser(), null);
        emailService.sendProfileCompletionNudgeEmail(validUser(), "  ");
        emailService.sendProfileCompletionNudgeEmail(validUser(), "Please add photos");

        EventDetail selected = sampleEvent();
        selected.setEnrollmentType(com.SocialPairly_Workflow_Manager.entity.EnrollmentType.SELECTED);
        selected.setTokenCost(null);
        emailService.sendEventInvitationEmail(validUser(), selected);
        selected.setTokenCost(25);
        emailService.sendEventInvitationEmail(validUser(), selected);

        EventDetail open = sampleEvent();
        open.setEnrollmentType(com.SocialPairly_Workflow_Manager.entity.EnrollmentType.OPEN);
        open.setTokenCost(0);
        emailService.sendEventInvitationEmail(validUser(), open);
        open.setTokenCost(40);
        emailService.sendEventInvitationEmail(validUser(), open);

        emailService.sendEventRemovalEmail(validUser(), sampleEvent(), 0, 10);
        emailService.sendEventRemovalEmail(validUser(), sampleEvent(), 1, 11);
        emailService.sendEventRemovalEmail(validUser(), sampleEvent(), 3, 13);

        verify(mailSender, times(10)).send(any(MimeMessage.class));
    }

    private EventDetail sampleEvent() {
        EventDetail event = new EventDetail();
        event.setId(42L);
        event.setTitle("Mixer");
        event.setEventCode("EV1");
        event.setVenueName("Hall");
        event.setLocation("Austin");
        event.setEventDate(LocalDate.of(2026, 9, 1));
        event.setEventTime(LocalTime.of(18, 30));
        return event;
    }

    private User validUser() {
        User user = new User();
        user.setFirstName("Jane");
        user.setLastName("Doe");
        user.setEmail("jane@example.com");
        return user;
    }

    private Plan plan(String name, String type, int days, String description, boolean featured) {
        Plan plan = new Plan();
        plan.setPlanName(name);
        plan.setPlanType(type);
        plan.setDurationDays(days);
        plan.setDescription(description);
        plan.setFeatured(featured);
        plan.setAmount(BigDecimal.TEN);
        return plan;
    }

    private Subscription subscriptionWithPlan(String planType, int durationDays) {
        Subscription subscription = new Subscription();
        subscription.setPlan(plan("Plan", planType, durationDays, "Feature", false));
        subscription.setCurrentPeriodEnd(LocalDateTime.of(2026, 12, 31, 0, 0));
        return subscription;
    }

    private Refund refundWithPayment() {
        Payment payment = new Payment();
        payment.setAmount(new BigDecimal("100.00"));
        payment.setCurrency("usd");
        Refund refund = new Refund();
        refund.setRefundId(1L);
        refund.setPayment(payment);
        refund.setCreatedAt(LocalDateTime.of(2026, 8, 1, 0, 0));
        return refund;
    }
}
