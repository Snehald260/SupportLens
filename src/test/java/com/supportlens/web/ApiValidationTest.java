package com.supportlens.web;

import com.supportlens.common.GlobalExceptionHandler;
import com.supportlens.config.RagProperties;
import com.supportlens.rag.RagService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.http.MediaType;

class ApiValidationTest {
    private final RagService rag = mock(RagService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ChatController(rag, new RagProperties(4, .5, "")))
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test void blankQuestionIsBadRequest() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\" \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(rag);
    }
    @Test void excessiveTopKIsBadRequest() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"hello\",\"topK\":999}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(rag);
    }
    @Test void malformedJsonIsBadRequest() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
    }
    @Test void unsupportedMethodRetainsItsHttpStatus() throws Exception {
        mvc.perform(get("/api/chat")).andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(rag);
    }
    @Test void unsupportedContentTypeRetainsItsHttpStatus() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(rag);
    }
    @Test void unexpectedErrorsDoNotLeakDetails() throws Exception {
        when(rag.answer(anyString(), anyInt())).thenThrow(new RuntimeException("secret-value"));
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"hello\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("The request could not be completed. Check the server logs."));
    }
}
