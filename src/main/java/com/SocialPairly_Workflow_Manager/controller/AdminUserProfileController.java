package com.SocialPairly_Workflow_Manager.controller;

import com.SocialPairly_Workflow_Manager.dto.AdminUserProfileDto;
import com.SocialPairly_Workflow_Manager.service.AdminUserProfileService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserProfileController {

    private static final Logger log = LoggerFactory.getLogger(AdminUserProfileController.class);

    private final AdminUserProfileService adminUserProfileService;

    public AdminUserProfileController(AdminUserProfileService adminUserProfileService) {
        this.adminUserProfileService = adminUserProfileService;
    }

    @GetMapping("/{userId}/profile")
    public ResponseEntity<AdminUserProfileDto> getUserProfile(@PathVariable Long userId) {
        log.info("Admin viewing full profile userId={}", userId);
        return ResponseEntity.ok(adminUserProfileService.getProfile(userId));
    }
}
