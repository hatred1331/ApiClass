package org.example;


import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

public class CrptApiRequsetTest {

    private MockWebServer mockWebServer;
    private CrptApi crptApi;

    @BeforeEach
    void setUp() throws IOException {
        mockWebServer = new MockWebServer();
        mockWebServer.start();

        // Создаем экземпляр через рефлексию
        crptApi = createTestInstance(mockWebServer.url("/").toString());
    }

    private CrptApi createTestInstance(String testBaseUrl) {
        try {
            CrptApi.Config config = new CrptApi.Config();

            // 1. Создаем экземпляр через рефлексию
            Constructor<CrptApi> constructor = CrptApi.class.getDeclaredConstructor(CrptApi.Config.class);
            constructor.setAccessible(true);
            CrptApi instance = constructor.newInstance(config);

            // 2. Создаем шпион
            CrptApi spyInstance = Mockito.spy(instance);

            // 3. Подменяем performApiCall() чтобы использовать testBaseUrl
            doAnswer(invocation -> {
                String jsonContent = invocation.getArgument(0);
                String productGroup = invocation.getArgument(1);

                HttpClient client = HttpClient.newHttpClient();
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(testBaseUrl + "api/v3/lk/documents/create?pg=" + productGroup))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer test-token")
                        .POST(HttpRequest.BodyPublishers.ofString(jsonContent))
                        .build();

                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                return new CrptApi.ApiResponse(response.statusCode(), response.body());
            }).when(spyInstance).performApiCall(anyString(), anyString());

            return spyInstance;
        } catch (Exception e) {
            throw new RuntimeException("Failed to create test instance", e);
        }
    }

    @AfterEach
    void tearDown() throws IOException {
        mockWebServer.shutdown();
    }

    @Test
    void sendDocumentIntegrationTest() throws Exception {
        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(200)
                .setBody("{\"status\":\"success\"}"));

        CrptApi.Document document = new CrptApi.Document(
                "MANUAL",
                "<xml>test</xml>",
                "milk",
                "LP_INTRODUCE_GOODS"
        );

        CrptApi.ApiResponse response = crptApi.sendDocument(document, "signature");

        assertEquals(200, response.getStatusCode());
        assertTrue(response.getBody().contains("success"));
    }

    @Test
    void sendDocument_RateLimitExceeded() throws Exception {
        // Настраиваем семафор с 0 доступными разрешениями
        Field semaphoreField = CrptApi.class.getDeclaredField("semaphore");
        semaphoreField.setAccessible(true);
        Semaphore mockSemaphore = mock(Semaphore.class);
        when(mockSemaphore.tryAcquire(anyLong(), any(TimeUnit.class)))
                .thenReturn(false);
        semaphoreField.set(crptApi, mockSemaphore);

        assertThrows(InterruptedException.class, () -> {
            crptApi.sendDocument(
                    new CrptApi.Document("MANUAL", "doc", "milk", "type"),
                    "signature"
            );
        });
    }

    @Test
    void sendDocument_ConcurrentRequests() throws Exception {
        int threads = 5;
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Future<CrptApi.ApiResponse>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() ->
                    crptApi.sendDocument(
                            new CrptApi.Document("MANUAL", "doc"+Thread.currentThread().getId(), "milk", "type"),
                            "signature"
                    )
            ));
        }

        for (Future<CrptApi.ApiResponse> future : futures) {
            assertEquals(200, future.get().getStatusCode());
        }
    }

}
