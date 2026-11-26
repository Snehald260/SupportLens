package com.supportlens.web;

import com.supportlens.ingestion.IngestionService;
import com.supportlens.web.dto.DocumentSummary;
import com.supportlens.web.dto.IngestResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.supportlens.ingestion.ChunkRepository;
import com.supportlens.ingestion.DocumentRepository;
import java.util.UUID;

import java.util.List;

/**
 * Knowledge-base management: upload documents and list what has been ingested.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final IngestionService ingestionService;
    private final ChunkRepository chunks;
    private final DocumentRepository documents;

    public DocumentController(IngestionService ingestionService, ChunkRepository chunks, DocumentRepository documents) {
        this.ingestionService = ingestionService;
        this.chunks = chunks;
        this.documents = documents;
    }

    /** Upload a PDF/Markdown/text document to add it to the knowledge base. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public IngestResponse upload(@RequestParam(value = "file", required = false) MultipartFile file) {
        return ingestionService.ingest(file);
    }

    /** List documents currently in the knowledge base. */
    @GetMapping
    public List<DocumentSummary> list() {
        return ingestionService.listDocuments();
    }

    @GetMapping("/{id}/chunks")
    public List<Passage> passages(@PathVariable UUID id) {
        if (!documents.existsById(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        return chunks.findAllByDocumentIdOrderByChunkIndex(id).stream()
                .map(c -> new Passage(c.getId().toString(), c.getChunkIndex(), c.getContent())).toList();
    }

    public record Passage(String id, int chunkIndex, String content) {}

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        ingestionService.delete(id);
    }
}
