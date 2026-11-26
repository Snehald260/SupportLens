package com.supportlens.ingestion;

import com.supportlens.web.dto.DocumentSummary;
import com.supportlens.web.dto.IngestResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Parses, splits, persists, and indexes uploaded documents in one local database transaction.
 */
@Service
public class DefaultIngestionService implements IngestionService {

    private final DocumentRepository documentRepository;
    private final ChunkRepository chunkRepository;
    private final VectorStore vectorStore;

    public DefaultIngestionService(DocumentRepository documentRepository, ChunkRepository chunkRepository, VectorStore vectorStore) {
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.vectorStore = vectorStore;
    }

    @Override
    @Transactional
    public IngestResponse ingest(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("A non-empty 'file' is required.");
        }

        String filename = file.getOriginalFilename();
        filename = filename == null ? "document.txt" : filename.replace('\\', '/');
        filename = filename.substring(filename.lastIndexOf('/') + 1);
        if (filename.isBlank() || filename.length() > 255 ||
                !filename.toLowerCase(Locale.ROOT).matches(".+\\.(txt|md|pdf|docx)")) {
            throw new IllegalArgumentException("Use a TXT, Markdown, PDF, or DOCX file with a name up to 255 characters.");
        }
        List<String> chunkTexts = parseAndChunk(file);
        if (chunkTexts.isEmpty()) {
            throw new IllegalArgumentException("No extractable text found in the uploaded file.");
        }

        DocumentEntity document = documentRepository.save(new DocumentEntity(
                filename,
                file.getContentType(),
                chunkTexts.size(),
                Instant.now()));

        List<ChunkEntity> chunks = new ArrayList<>(chunkTexts.size());
        for (int index = 0; index < chunkTexts.size(); index++) {
            chunks.add(new ChunkEntity(document.getId(), index, chunkTexts.get(index)));
        }
        chunks = chunkRepository.saveAllAndFlush(chunks);
        // PgVectorStore uses the same DataSource, so JDBC writes join this JPA transaction.
        vectorStore.add(chunks.stream().map(chunk -> Document.builder()
                .id(chunk.getId().toString()).text(chunk.getContent())
                .metadata(Map.of("source", document.getFilename(), "documentId", document.getId().toString(),
                        "chunkIndex", chunk.getChunkIndex())).build()).toList());

        return new IngestResponse(
                document.getId().toString(),
                document.getFilename(),
                chunks.size(),
                "INGESTED");
    }

    @Override
    @Transactional(readOnly = true)
    public List<DocumentSummary> listDocuments() {
        return documentRepository.findAllByOrderByIngestedAtDesc().stream()
                .map(entity -> new DocumentSummary(
                        entity.getId().toString(),
                        entity.getFilename(),
                        entity.getChunkCount(),
                        entity.getIngestedAt()))
                .toList();
    }

    @Override
    @Transactional
    public void delete(java.util.UUID documentId) {
        DocumentEntity document = documentRepository.findById(documentId).orElseThrow(() ->
                new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Document not found"));
        List<String> ids = chunkRepository.findAllByDocumentIdOrderByChunkIndex(documentId).stream()
                .map(chunk -> chunk.getId().toString()).toList();
        if (!ids.isEmpty()) vectorStore.delete(ids);
        documentRepository.delete(document);
    }

    private List<String> parseAndChunk(MultipartFile file) {
        Resource resource = new ByteArrayResource(readBytes(file)) {
            @Override
            public String getFilename() {
                return file.getOriginalFilename();
            }
        };

        List<Document> parsed;
        try {
            parsed = new TikaDocumentReader(resource).get();
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("Could not extract text. Upload a readable, unencrypted TXT, Markdown, PDF, or DOCX document.");
        }
        long characters = parsed.stream().map(Document::getText).filter(java.util.Objects::nonNull).mapToLong(String::length).sum();
        if (characters > 500_000) throw new IllegalArgumentException("Extracted text exceeds 500,000 characters. Split the document into smaller files.");
        List<Document> chunks = TokenTextSplitter.builder().build().apply(parsed);
        if (chunks.size() > 200) throw new IllegalArgumentException("Document exceeds 200 chunks. Split it into smaller files.");

        return chunks.stream()
                .map(Document::getText)
                .filter(text -> text != null && !text.isBlank())
                .toList();
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to read uploaded file", exception);
        }
    }
}
