package com.supportlens.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.*;

/**
 * Tunable RAG parameters, bound from the {@code supportlens.rag.*} keys in
 * application.yml. Keeping these in config (not hard-coded) lets you tune
 * retrieval quality without recompiling.
 *
 * @param topK                number of passages to retrieve per question
 * @param similarityThreshold minimum cosine similarity for a passage to be included
 * @param systemPrompt        instruction given to the LLM about how to answer and cite
 */
@ConfigurationProperties(prefix = "supportlens.rag")
@Validated
public record RagProperties(
        @DefaultValue("4") @Min(1) @Max(10) int topK,
        @DefaultValue("0.5") @DecimalMin("0.0") @DecimalMax("1.0") double similarityThreshold,
        @DefaultValue("") String systemPrompt
) {
}
