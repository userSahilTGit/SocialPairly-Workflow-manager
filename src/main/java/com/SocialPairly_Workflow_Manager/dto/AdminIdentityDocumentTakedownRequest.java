package com.SocialPairly_Workflow_Manager.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Admin takedown / delete of a mistaken or fake identity document image. */
public record AdminIdentityDocumentTakedownRequest(
        @NotBlank(message = "Reason is required")
        @Size(max = 500)
        String reason
) {}
