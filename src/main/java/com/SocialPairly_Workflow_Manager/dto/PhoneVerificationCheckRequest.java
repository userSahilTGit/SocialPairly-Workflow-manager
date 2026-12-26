package com.SocialPairly_Workflow_Manager.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PhoneVerificationCheckRequest(
        @NotBlank(message = "Verification code is required")
        @Pattern(regexp = "\\d{4,8}", message = "Enter the SMS verification code")
        String otp
) {}
