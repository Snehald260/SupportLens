package com.supportlens.web.dto;

import java.util.List;

/**
 * Answer returned to the caller.
 *
 * @param answer    the generated answer text
 * @param grounded  model-reported support with validated citation IDs, not proof of semantic correctness
 * @param citations the source passages used to build the answer
 * @param latencyMs end-to-end time to produce the answer, for performance visibility
 */
public record ChatResponse(
        String answer,
        boolean grounded,
        List<Citation> citations,
        long latencyMs,
        List<Citation> retrievedPassages,
        Integer inputTokens,
        Integer outputTokens
) {
}
