package com.supportlens;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.supportlens.ingestion.IngestionService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

/** Real Flyway/JPA/JDBC/pgvector transaction checks; local fake embeddings, no paid API. */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class SupportLensIT {
    @Container static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    static final AtomicBoolean failEmbedding = new AtomicBoolean();
    static final HttpServer provider = startProvider();
    static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/embeddings", exchange -> {
                byte[] body;
                int status;
                if (failEmbedding.get()) {
                    body = "{\"error\":{\"message\":\"simulated failure\",\"type\":\"invalid_request_error\"}}".getBytes(StandardCharsets.UTF_8);
                    status = 400;
                } else {
                    ObjectMapper mapper = new ObjectMapper();
                    var input = mapper.readTree(exchange.getRequestBody()).get("input");
                    int count = input.isArray() ? input.size() : 1;
                    List<Map<String, Object>> data = new ArrayList<>();
                    List<Double> vector = new ArrayList<>(Collections.nCopies(1536, 0.0));
                    vector.set(0, 1.0);
                    for (int i = 0; i < count; i++) data.add(Map.of("object", "embedding", "index", i, "embedding", vector));
                    body = mapper.writeValueAsBytes(Map.of("object", "list", "data", data, "model", "test",
                            "usage", Map.of("prompt_tokens", 1, "total_tokens", 1)));
                    status = 200;
                }
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.ai.openai.api-key", () -> "test-only");
        registry.add("spring.ai.openai.base-url", () -> "http://127.0.0.1:" + provider.getAddress().getPort());
    }
    @Autowired IngestionService ingestion;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.ai.vectorstore.VectorStore vectors;
    @AfterAll static void stopProvider() { provider.stop(0); }
    @BeforeEach void clear() {
        failEmbedding.set(false);
        jdbc.update("DELETE FROM vector_store");
        jdbc.update("DELETE FROM documents");
    }
    MockMultipartFile file() {
        return new MockMultipartFile("file", "guide.txt", "text/plain", "Check the payment authorization.".repeat(30).getBytes(StandardCharsets.UTF_8));
    }
    @Test void ingestionStoresSearchableVectorsWithStableChunkIds() {
        var result = ingestion.ingest(file());
        assertEquals(result.chunkCount(), jdbc.queryForObject("SELECT count(*) FROM vector_store", Integer.class));
        assertEquals(result.chunkCount(), jdbc.queryForObject("SELECT count(*) FROM chunks c JOIN vector_store v ON v.id=c.id", Integer.class));
        var found = vectors.similaritySearch(org.springframework.ai.vectorstore.SearchRequest.builder()
                .query("payment").topK(4).similarityThreshold(.5).build());
        assertFalse(found.isEmpty());
        assertEquals(result.documentId(), found.get(0).getMetadata().get("documentId"));
    }
    @Test void embeddingFailureRollsBackMetadataAndChunks() {
        failEmbedding.set(true);
        assertThrows(Exception.class, () -> ingestion.ingest(file()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM documents", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM chunks", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM vector_store", Integer.class));
    }
    @Test void deletionRemovesMetadataChunksAndVectors() {
        var result = ingestion.ingest(file());
        ingestion.delete(UUID.fromString(result.documentId()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM documents", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM chunks", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM vector_store", Integer.class));
    }
}
