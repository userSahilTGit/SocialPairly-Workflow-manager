package com.SocialPairly_Workflow_Manager.dto;

import jakarta.validation.constraints.Size;

/** Optional personal note when admin nudges a member to finish registration. */
public record AdminProfileNudgeRequest(
        @Size(max = 1000, message = "Message must be at most 1000 characters")
        String message
) {}
