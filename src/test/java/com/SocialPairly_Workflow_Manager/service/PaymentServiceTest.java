package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.PaymentRequestDTO;
import com.SocialPairly_Workflow_Manager.dto.PaymentResponseDTO;
import com.SocialPairly_Workflow_Manager.entity.Plan;
import com.SocialPairly_Workflow_Manager.entity.PlanUpgradeAction;
import com.SocialPairly_Workflow_Manager.entity.PlanUpgradeRequest;
import com.SocialPairly_Workflow_Manager.entity.PlanUpgradeStatus;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.PlanRepository;
import com.SocialPairly_Workflow_Manager.repository.PlanUpgradeRequestRepository;
import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.param.checkout.SessionCreateParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class PaymentServiceTest {

    private PaymentService paymentService;
    private MockedStatic<Session> sessionStatic;
    private MockedStatic<Stripe> stripeStatic;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private PlanUpgradeRequestRepository planUpgradeRequestRepository;

    @BeforeEach
    public void setUp() {
        paymentService = new PaymentService(
                currentUserService, planRepository, subscriptionService, planUpgradeRequestRepository);
        ReflectionTestUtils.setField(paymentService, "secretKey", "test-secret");
        bindOrigin("http://localhost:3002");
        stripeStatic = mockStatic(Stripe.class);
        sessionStatic = mockStatic(Session.class);
        Stripe.apiKey = "test-secret";
    }

    @AfterEach
    public void tearDown() {
        if (sessionStatic != null) {
            sessionStatic.close();
        }
        if (stripeStatic != null) {
            stripeStatic.close();
        }
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    public void checkoutProducts_shouldReturnSuccessResponse_whenStripeSessionCreated() throws Exception {
        User user = new User();
        user.setId(1L);
        user.setEmail("user@test.com");

        Plan plan = new Plan();
        plan.setId(10L);
        plan.setPlanName("Coffee");
        plan.setDurationDays(7);
        plan.setAmount(new BigDecimal("50.00"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planRepository.findById(10L)).thenReturn(Optional.of(plan));

        PaymentRequestDTO request = new PaymentRequestDTO(5000L, 2L, "Coffee", "USD", 10L);

        Session mockSession = new Session();
        mockSession.setId("sess_123");
        mockSession.setUrl("https://checkout.stripe.com/session/sess_123");

        sessionStatic.when(() -> Session.create(any(SessionCreateParams.class))).thenReturn(mockSession);

        PaymentResponseDTO response = paymentService.checkoutProducts(request);

        assertNotNull(response);
        assertEquals("SUCCESS", response.getStatus());
        assertEquals("Payment session created ", response.getMessage());
        assertEquals("sess_123", response.getSessionId());
        assertEquals("https://checkout.stripe.com/session/sess_123", response.getSessionUrl());

        ArgumentCaptor<SessionCreateParams> params = ArgumentCaptor.forClass(SessionCreateParams.class);
        sessionStatic.verify(() -> Session.create(params.capture()));
        assertEquals("http://localhost:3002/subscriptions?payment=success&session_id={CHECKOUT_SESSION_ID}",
                params.getValue().getSuccessUrl());
        assertEquals("http://localhost:3002/subscriptions?payment=cancelled",
                params.getValue().getCancelUrl());
    }

    @Test
    public void checkoutProducts_returnsMemberToPublicSite_whenRequestOriginIsSocialPairly() throws Exception {
        User user = new User();
        user.setId(1L);
        user.setEmail("user@test.com");

        Plan plan = new Plan();
        plan.setId(10L);
        plan.setPlanName("Coffee");
        plan.setAmount(new BigDecimal("50.00"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planRepository.findById(10L)).thenReturn(Optional.of(plan));

        bindOrigin("https://www.socialpairly.com");

        Session mockSession = new Session();
        mockSession.setId("sess_public");
        mockSession.setUrl("https://checkout.stripe.com/session/sess_public");
        sessionStatic.when(() -> Session.create(any(SessionCreateParams.class))).thenReturn(mockSession);

        paymentService.checkoutProducts(new PaymentRequestDTO(5000L, 1L, "Coffee", "USD", 10L));

        ArgumentCaptor<SessionCreateParams> params = ArgumentCaptor.forClass(SessionCreateParams.class);
        sessionStatic.verify(() -> Session.create(params.capture()));
        assertEquals("https://www.socialpairly.com/subscriptions?payment=success&session_id={CHECKOUT_SESSION_ID}",
                params.getValue().getSuccessUrl());
        assertEquals("https://www.socialpairly.com/subscriptions?payment=cancelled",
                params.getValue().getCancelUrl());
    }

    @Test
    public void checkoutProducts_shouldThrowIllegalStateException_whenStripeThrowsException() throws Exception {
        User user = new User();
        user.setId(1L);
        user.setEmail("user@test.com");

        Plan plan = new Plan();
        plan.setId(10L);
        plan.setPlanName("T-shirt");
        plan.setDurationDays(30);
        plan.setAmount(new BigDecimal("12.00"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planRepository.findById(10L)).thenReturn(Optional.of(plan));

        PaymentRequestDTO request = new PaymentRequestDTO(1200L, 1L, "T-shirt", "EUR", 10L);

        StripeException mockException = mock(StripeException.class);
        when(mockException.getMessage()).thenReturn("failed");

        sessionStatic.when(() -> Session.create(any(SessionCreateParams.class)))
                .thenThrow(mockException);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> {
            paymentService.checkoutProducts(request);
        });

        assertTrue(ex.getMessage().contains("Unable to create payment session"));
    }

    @Test
    public void checkoutProducts_shouldThrowBadRequestException_whenUserHasActiveSubscription() {
        User user = new User();
        user.setId(1L);
        user.setEmail("user@test.com");

        when(currentUserService.getCurrentUser()).thenReturn(user);
        doThrow(new BadRequestException("You already have an active subscription."))
                .when(subscriptionService).ensureNoActiveSubscription(user);

        PaymentRequestDTO request = new PaymentRequestDTO(5000L, 1L, "Coffee", "USD", 10L);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> paymentService.checkoutProducts(request));

        assertTrue(ex.getMessage().contains("already have an active subscription"));
        sessionStatic.verifyNoInteractions();
    }

    @Test
    public void checkoutProducts_defaultsCurrencyQuantityNameAndPlanAmount() throws Exception {
        User user = new User();
        user.setId(1L);
        user.setEmail("user@test.com");

        Plan plan = new Plan();
        plan.setId(10L);
        plan.setPlanName("Default Plan");
        plan.setAmount(new BigDecimal("12.50"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planRepository.findById(10L)).thenReturn(Optional.of(plan));

        PaymentRequestDTO request = new PaymentRequestDTO();
        request.setPlanId(10L);

        Session mockSession = new Session();
        mockSession.setId("sess_def");
        mockSession.setUrl("https://checkout.stripe.com/session/sess_def");
        sessionStatic.when(() -> Session.create(any(SessionCreateParams.class))).thenReturn(mockSession);

        PaymentResponseDTO response = paymentService.checkoutProducts(request);
        assertEquals("SUCCESS", response.getStatus());
    }

    @Test
    public void checkoutProducts_requiresPlanId() {
        User user = new User();
        user.setId(1L);
        when(currentUserService.getCurrentUser()).thenReturn(user);

        PaymentRequestDTO request = new PaymentRequestDTO();
        assertThrows(BadRequestException.class, () -> paymentService.checkoutProducts(request));
    }

    @Test
    public void checkoutUpgrade_happyPath() throws Exception {
        User user = new User();
        user.setId(1L);
        user.setEmail("user@test.com");

        Plan plan = new Plan();
        plan.setId(20L);
        plan.setPlanName("Pro");
        plan.setAmount(new BigDecimal("99.00"));

        PlanUpgradeRequest upgrade = new PlanUpgradeRequest();
        upgrade.setId(5L);
        upgrade.setUser(user);
        upgrade.setUpgradePlan("Pro");
        upgrade.setStatus(PlanUpgradeStatus.InProgress);
        upgrade.setAction(PlanUpgradeAction.Approved);
        upgrade.setExtraAmount(new BigDecimal("25.00"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planUpgradeRequestRepository.findByIdWithDetails(5L)).thenReturn(Optional.of(upgrade));
        when(planRepository.findFirstByPlanNameIgnoreCase("Pro")).thenReturn(Optional.of(plan));

        Session mockSession = new Session();
        mockSession.setId("sess_up");
        mockSession.setUrl("https://checkout.stripe.com/session/sess_up");
        sessionStatic.when(() -> Session.create(any(SessionCreateParams.class))).thenReturn(mockSession);

        PaymentResponseDTO response = paymentService.checkoutUpgrade(5L);
        assertEquals("SUCCESS", response.getStatus());
        assertEquals("sess_up", response.getSessionId());
    }

    @Test
    public void checkoutUpgrade_rejectsWrongUser() {
        User user = new User();
        user.setId(1L);
        User other = new User();
        other.setId(2L);

        PlanUpgradeRequest upgrade = new PlanUpgradeRequest();
        upgrade.setId(5L);
        upgrade.setUser(other);
        upgrade.setStatus(PlanUpgradeStatus.InProgress);
        upgrade.setAction(PlanUpgradeAction.Approved);
        upgrade.setExtraAmount(new BigDecimal("25.00"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planUpgradeRequestRepository.findByIdWithDetails(5L)).thenReturn(Optional.of(upgrade));

        assertThrows(BadRequestException.class, () -> paymentService.checkoutUpgrade(5L));
    }

    @Test
    public void checkoutUpgrade_rejectsWrongStatus() {
        User user = new User();
        user.setId(1L);
        PlanUpgradeRequest upgrade = new PlanUpgradeRequest();
        upgrade.setId(5L);
        upgrade.setUser(user);
        upgrade.setStatus(PlanUpgradeStatus.Started);
        upgrade.setAction(PlanUpgradeAction.Approved);
        upgrade.setExtraAmount(new BigDecimal("25.00"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planUpgradeRequestRepository.findByIdWithDetails(5L)).thenReturn(Optional.of(upgrade));

        assertThrows(BadRequestException.class, () -> paymentService.checkoutUpgrade(5L));
    }

    @Test
    public void checkoutUpgrade_rejectsZeroExtraAmount() {
        User user = new User();
        user.setId(1L);
        PlanUpgradeRequest upgrade = new PlanUpgradeRequest();
        upgrade.setId(5L);
        upgrade.setUser(user);
        upgrade.setStatus(PlanUpgradeStatus.InProgress);
        upgrade.setAction(PlanUpgradeAction.Approved);
        upgrade.setExtraAmount(BigDecimal.ZERO);

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planUpgradeRequestRepository.findByIdWithDetails(5L)).thenReturn(Optional.of(upgrade));

        assertThrows(BadRequestException.class, () -> paymentService.checkoutUpgrade(5L));
    }

    @Test
    public void checkoutUpgrade_notFound() {
        User user = new User();
        user.setId(1L);
        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planUpgradeRequestRepository.findByIdWithDetails(99L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> paymentService.checkoutUpgrade(99L));
    }

    @Test
    public void checkoutProducts_rejectsCheckoutWhenInitiatingOriginIsMissing() {
        User user = new User();
        user.setId(1L);
        user.setEmail("user@test.com");

        Plan plan = new Plan();
        plan.setId(10L);
        plan.setPlanName("Coffee");
        plan.setAmount(new BigDecimal("50.00"));

        when(currentUserService.getCurrentUser()).thenReturn(user);
        when(planRepository.findById(10L)).thenReturn(Optional.of(plan));

        RequestContextHolder.resetRequestAttributes();

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> paymentService.checkoutProducts(new PaymentRequestDTO(5000L, 1L, "Coffee", "USD", 10L)));
        assertTrue(ex.getMessage().contains("Unable to determine the site that started checkout"));
        sessionStatic.verifyNoInteractions();
    }

    private static void bindOrigin(String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Origin", origin);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
