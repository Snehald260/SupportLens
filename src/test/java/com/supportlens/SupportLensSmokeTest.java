package com.supportlens;

import com.supportlens.rag.DefaultRagService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.supportlens.config.RagProperties;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.document.Document;
import java.util.List;
import java.util.Map;

/**
 * Offline retrieval and generation contracts with deterministic model/vector substitutes.
 */
class SupportLensSmokeTest {
    private final VectorStore vectors = mock(VectorStore.class);
    private final ChatModel model = mock(ChatModel.class);
    private final DefaultRagService service = new DefaultRagService(vectors, model,
            new RagProperties(4, 0.5, "Use the sources."), new ObjectMapper());

    @Test
    void emptyRetrievalSkipsModelAndFallsBack() {
        when(vectors.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        assertFalse(service.answer("hello?", 4).grounded());
        verifyNoInteractions(model);
    }

    private void retrieved() {
        when(vectors.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(Document.builder()
                .id("chunk-1").text("Check payment authorization.").score(0.9)
                .metadata(Map.of("source", "orders.md", "documentId", "doc-1", "chunkIndex", 0)).build()));
    }

    private void generated(String text) {
        when(model.call(any(org.springframework.ai.chat.prompt.Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test void validCitationReturnsGroundedAnswer() {
        retrieved();
        generated("{\"answer\":\"Check payment authorization.\",\"supported\":true,\"citationIds\":[\"chunk-1\"]}");
        var result = service.answer("What should I check?", 4);
        assertTrue(result.grounded());
        assertEquals("orders.md", result.citations().get(0).source());
        assertEquals(1, result.retrievedPassages().size());
    }

    @Test void fabricatedCitationIsRejected() {
        retrieved();
        generated("{\"answer\":\"Guess\",\"supported\":true,\"citationIds\":[\"made-up\"]}");
        assertFalse(service.answer("What should I check?", 4).grounded());
    }

    @Test void malformedModelOutputIsRejected() {
        retrieved(); generated("This is not JSON");
        assertFalse(service.answer("What should I check?", 4).grounded());
    }

    @Test void uncitedAnswerIsRejected() {
        retrieved(); generated("{\"answer\":\"A claim without evidence\",\"supported\":true,\"citationIds\":[]}");
        assertFalse(service.answer("What should I check?", 4).grounded());
    }

    @Test void belowThresholdPassagesNeverReachModel() {
        when(vectors.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(Document.builder()
                .text("Unrelated text").score(0.1).build()));
        assertFalse(service.answer("What should I check?", 4).grounded());
        verifyNoInteractions(model);
    }

    @Test void modelCanAbstainEvenWithRetrieval() {
        retrieved(); generated("{\"answer\":\"Unknown\",\"supported\":false,\"citationIds\":[]}");
        assertFalse(service.answer("What should I check?", 4).grounded());
    }

    @Test void invalidInputsDoNotCallDependencies() {
        assertThrows(IllegalArgumentException.class, () -> service.answer("hello", 11));
        assertThrows(IllegalArgumentException.class, () -> service.answer(" ", 4));
        verifyNoInteractions(vectors, model);
    }
}
