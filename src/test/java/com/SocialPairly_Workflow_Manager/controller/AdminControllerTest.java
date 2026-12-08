package com.SocialPairly_Workflow_Manager.controller;

import com.SocialPairly_Workflow_Manager.dto.AdminIdentityDocumentTakedownRequest;
import com.SocialPairly_Workflow_Manager.dto.AdminPlanUpgradeDetailDto;
import com.SocialPairly_Workflow_Manager.dto.AdminProfileNudgeRequest;
import com.SocialPairly_Workflow_Manager.dto.AdminRefundDetailDto;
import com.SocialPairly_Workflow_Manager.dto.AdminStatsDto;
import com.SocialPairly_Workflow_Manager.dto.QuestionRequest;
import com.SocialPairly_Workflow_Manager.dto.UserDto;
import com.SocialPairly_Workflow_Manager.entity.Question;
import com.SocialPairly_Workflow_Manager.entity.QuestionType;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.service.AdminService;
import com.SocialPairly_Workflow_Manager.service.CurrentUserService;
import com.SocialPairly_Workflow_Manager.service.IdentityOnboardingService;
import com.SocialPairly_Workflow_Manager.service.PlanUpgradeService;
import com.SocialPairly_Workflow_Manager.service.QuestionService;
import com.SocialPairly_Workflow_Manager.service.RefundService;
import com.SocialPairly_Workflow_Manager.service.SubscriptionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminControllerTest {

    @Mock private AdminService adminService;
    @Mock private QuestionService questionService;
    @Mock private SubscriptionService subscriptionService;
    @Mock private RefundService refundService;
    @Mock private PlanUpgradeService planUpgradeService;
    @Mock private IdentityOnboardingService identityOnboardingService;
    @Mock private CurrentUserService currentUserService;

    private AdminController controller;

    @BeforeEach
    void setUp() {
        controller = new AdminController(
                adminService, questionService, subscriptionService, refundService, planUpgradeService,
                identityOnboardingService, currentUserService);
    }

    @Test
    void getStatsDelegates() {
        AdminStatsDto stats = mock(AdminStatsDto.class);
        when(adminService.getStats()).thenReturn(stats);
        assertSame(stats, controller.getStats().getBody());
    }

    @Test
    void getUsersDelegates() {
        when(adminService.listUsers()).thenReturn(List.of(mock(UserDto.class)));
        assertEquals(1, controller.getUsers().getBody().size());
    }

    @Test
    void nudgeIncompleteProfileDelegates() {
        User admin = new User();
        admin.setId(1L);
        when(currentUserService.getCurrentUser()).thenReturn(admin);
        when(adminService.nudgeIncompleteProfile(42L, "Please finish signup", admin))
                .thenReturn("Profile completion reminder sent to member@example.com");

        var response = controller.nudgeIncompleteProfile(42L, new AdminProfileNudgeRequest("Please finish signup"));

        verify(adminService).nudgeIncompleteProfile(42L, "Please finish signup", admin);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Profile completion reminder sent to member@example.com", response.getBody().get("message"));
    }

    @Test
    void getIdentityDocumentsDelegates() {
        when(identityOnboardingService.listIdentityDocumentsForAdmin()).thenReturn(List.of());
        assertNotNull(controller.getIdentityDocuments().getBody());
        verify(identityOnboardingService).listIdentityDocumentsForAdmin();
    }

    @Test
    void deleteIdentityDocumentDelegates() {
        User admin = new User();
        admin.setId(1L);
        when(currentUserService.getCurrentUser()).thenReturn(admin);
        var response = controller.deleteIdentityDocument(44L, new AdminIdentityDocumentTakedownRequest("Fake ID"));
        verify(identityOnboardingService).adminDeleteIdentityDocument(44L, "Fake ID", admin);
        assertEquals("Identity document removed", response.getBody().get("message"));
    }

    @Test
    void getPaymentsDelegates() {
        when(adminService.listPayments()).thenReturn(List.of());
        assertEquals(HttpStatus.OK, controller.getPayments().getStatusCode());
    }

    @Test
    void getSubscriptionsDelegates() {
        when(subscriptionService.getAllSubscriptionsForAdmin()).thenReturn(List.of());
        assertEquals(HttpStatus.OK, controller.getSubscriptions().getStatusCode());
    }

    @Test
    void removeSubscriptionDelegates() {
        var response = controller.removeSubscription(9L);
        verify(subscriptionService).removeSubscription(9L);
        assertEquals("Subscription removed successfully", response.getBody().get("message"));
    }

    @Test
    void refundEndpointsDelegate() {
        AdminRefundDetailDto detail = mock(AdminRefundDetailDto.class);
        when(refundService.listRefundsForAdmin()).thenReturn(List.of());
        when(refundService.getRefundDetailForAdmin(1L)).thenReturn(detail);
        when(refundService.adminRequestCall(1L)).thenReturn(detail);
        when(refundService.adminApprove(1L)).thenReturn(detail);
        when(refundService.adminClose(1L)).thenReturn(detail);
        when(refundService.adminCompletePayout(1L)).thenReturn(detail);

        assertEquals(HttpStatus.OK, controller.getRefunds().getStatusCode());
        assertSame(detail, controller.getRefundDetail(1L).getBody());
        assertSame(detail, controller.requestCall(1L).getBody());
        assertSame(detail, controller.approveRefund(1L).getBody());
        assertSame(detail, controller.closeRefund(1L).getBody());
        assertSame(detail, controller.completeRefund(1L).getBody());
    }

    @Test
    void upgradeEndpointsDelegate() {
        AdminPlanUpgradeDetailDto detail = mock(AdminPlanUpgradeDetailDto.class);
        when(planUpgradeService.listUpgradesForAdmin()).thenReturn(List.of());
        when(planUpgradeService.getUpgradeDetailForAdmin(1L)).thenReturn(detail);
        when(planUpgradeService.adminApprove(1L)).thenReturn(detail);
        when(planUpgradeService.adminReject(1L)).thenReturn(detail);

        assertEquals(HttpStatus.OK, controller.getUpgrades().getStatusCode());
        assertSame(detail, controller.getUpgradeDetail(1L).getBody());
        assertSame(detail, controller.approveUpgrade(1L).getBody());
        assertSame(detail, controller.closeUpgrade(1L).getBody());
    }

    @Test
    void questionEndpointsDelegate() {
        Question question = new Question();
        QuestionRequest request = new QuestionRequest("Q?", QuestionType.TEXT, "general", true, true, List.of());
        when(questionService.findAll()).thenReturn(List.of(question));
        when(questionService.create(request)).thenReturn(question);
        when(questionService.update(4L, request)).thenReturn(question);

        assertEquals(1, controller.getAllQuestions().getBody().size());
        assertSame(question, controller.createQuestion(request).getBody());
        assertSame(question, controller.updateQuestion(4L, request).getBody());
        assertEquals("Question deleted", controller.deleteQuestion(4L).getBody().get("message"));
        verify(questionService).delete(4L);
    }
}
