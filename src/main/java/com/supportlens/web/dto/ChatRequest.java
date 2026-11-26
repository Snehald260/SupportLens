package com.supportlens.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;

/**
 * Incoming chat question. {@code topK} is optional; when null the configured
 * default from {@link com.supportlens.config.RagProperties} is used.
 */
public record ChatRequest(
        @NotBlank(message = "question must not be blank") @Size(max = 2000) String question,
        @Min(1) @Max(10) Integer topK
) {
}
