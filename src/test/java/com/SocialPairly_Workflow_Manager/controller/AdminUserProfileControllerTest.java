package com.SocialPairly_Workflow_Manager.controller;

import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto;
import com.SocialPairly_Workflow_Manager.service.AdminUserProfileService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminUserProfileControllerTest {

    @Mock
    private AdminUserProfileService adminUserProfileService;

    @InjectMocks
    private AdminUserProfileController controller;

    @Test
    void getUserProfileReturnsServicePayload() {
        AdminUserProfileDto dto = new AdminUserProfileDto(
                42L, "Ada", "ada@example.com", null, null, 36, "Woman", "London",
                true, true, true, false, 10, LocalDateTime.now(),
                new AdminUserProfileDto.SubscriptionInfo(false, null, null, null, null, null),
                List.of(),
                List.of()
        );
        when(adminUserProfileService.getProfile(42L)).thenReturn(dto);

        ResponseEntity<AdminUserProfileDto> response = controller.getUserProfile(42L);
        assertSame(dto, response.getBody());
    }
}
