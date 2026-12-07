package com.SocialPairly_Workflow_Manager.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Everything an admin needs to review a member from the Events screen.
 * Profile data is grouped into labelled sections so new fields only need a backend change.
 */
public record AdminUserProfileDto(
        Long userId,
        String displayName,
        String email,
        String phoneNumber,
        String profilePhotoUrl,
        Integer age,
        String gender,
        String location,
        boolean verified,
        boolean emailVerified,
        boolean phoneVerified,
        boolean accountDisabled,
        int userTokens,
        LocalDateTime memberSince,
        SubscriptionInfo subscription,
        List<Photo> photos,
        List<Section> sections
) {
    public record SubscriptionInfo(
            boolean subscribed,
            String planName,
            String status,
            LocalDateTime currentPeriodStart,
            LocalDateTime currentPeriodEnd,
            String tokensIncluded
    ) {
    }

    public record Photo(Long id, String url, String mediaType, String status, String caption) {
    }

    public record Section(String title, List<Field> fields) {
    }

    public record Field(String label, String value) {
    }
}
