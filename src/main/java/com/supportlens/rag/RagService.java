package com.supportlens.rag;

import com.supportlens.web.dto.ChatResponse;

/**
 * Answers a question with Retrieval-Augmented Generation: retrieve the most
 * relevant document passages, then ask the LLM to answer using only those
 * passages and cite them.
 *
 * <p>Abstains when retrieval or model output cannot support a cited answer.</p>
 */
public interface RagService {

    /**
     * @param question the user's question
     * @param topK     how many passages to retrieve as context
     * @return the answer plus the citations that support it
     */
    ChatResponse answer(String question, int topK);
}
