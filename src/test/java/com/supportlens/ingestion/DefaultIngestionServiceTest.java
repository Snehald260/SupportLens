package com.supportlens.ingestion;

import com.supportlens.web.dto.IngestResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.document.Document;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 1 unit test. Runs offline: it parses/chunks a small in-memory document
 * with the real Tika + TokenTextSplitter, and mocks the repositories so no
 * database is required.
 */
class DefaultIngestionServiceTest {

    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final ChunkRepository chunkRepository = mock(ChunkRepository.class);
    private final VectorStore vectors = mock(VectorStore.class);
    private final DefaultIngestionService service =
            new DefaultIngestionService(documentRepository, chunkRepository, vectors);

    @Test
    void ingestParsesChunksAndPersists() {
        when(chunkRepository.saveAllAndFlush(any())).thenAnswer(invocation -> {
            List<ChunkEntity> chunks = invocation.getArgument(0);
            chunks.forEach(c -> ReflectionTestUtils.setField(c, "id", UUID.randomUUID()));
            return chunks;
        });
        when(documentRepository.save(any(DocumentEntity.class))).thenAnswer(invocation -> {
            DocumentEntity document = invocation.getArgument(0);
            ReflectionTestUtils.setField(document, "id", UUID.randomUUID()); // simulate JPA id generation
            return document;
        });

        String text = "SupportLens ingestion test. ".repeat(20);
        MockMultipartFile file = new MockMultipartFile(
                "file", "notes.txt", "text/plain", text.getBytes(StandardCharsets.UTF_8));

        IngestResponse response = service.ingest(file);

        assertEquals("notes.txt", response.filename());
        assertEquals("INGESTED", response.status());
        assertTrue(response.chunkCount() >= 1);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChunkEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(chunkRepository).saveAllAndFlush(captor.capture());
        assertEquals(response.chunkCount(), captor.getValue().size());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Document>> embedded = ArgumentCaptor.forClass(List.class);
        verify(vectors).add(embedded.capture());
        assertEquals(captor.getValue().get(0).getId().toString(), embedded.getValue().get(0).getId());
        assertEquals(response.documentId(), embedded.getValue().get(0).getMetadata().get("documentId"));
        assertEquals("notes.txt", embedded.getValue().get(0).getMetadata().get("source"));
    }

    @Test
    void ingestRejectsEmptyFile() {
        MockMultipartFile empty = new MockMultipartFile(
                "file", "empty.txt", "text/plain", new byte[0]);

        assertThrows(IllegalArgumentException.class, () -> service.ingest(empty));
    }

    @Test void rejectsUnsupportedFileBeforeParsingOrProviderCalls() {
        MockMultipartFile file = new MockMultipartFile("file", "script.exe", "application/octet-stream", new byte[] {1});
        assertThrows(IllegalArgumentException.class, () -> service.ingest(file));
        org.mockito.Mockito.verifyNoInteractions(documentRepository, chunkRepository, vectors);
    }

    @Test void rejectsWhitespaceOnlyDocument() {
        MockMultipartFile file = new MockMultipartFile("file", "empty.txt", "text/plain", "   \n\n".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> service.ingest(file));
        org.mockito.Mockito.verifyNoInteractions(documentRepository, chunkRepository, vectors);
    }
}
