package org.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.Setter;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;

@Getter
public class CrptApi {

    private final Config config;
    private final Semaphore semaphore;
    private final ScheduledExecutorService scheduledExecutorService;
    private static volatile CrptApi instance;

    // Класс конфигурации. В нем хранится информация для ограничения количества запросов в период времени.
    // Класс неизменяемый, что обеспечивает потокобезопасность, защиту от случайных изменений в коде
    @Getter
    public static final class Config{
        private final TimeUnit timeUnit = TimeUnit.SECONDS;
        private final int requestLimit = 10;
        private final int timeWindow = 1;

    }

    // Реализован паттерн синглтон с DCL. В приложении будет создан только один экземпляр CrptApi
    public static CrptApi getInstance(Config config){
        if(instance == null) {
            synchronized (CrptApi.class){
                if(instance == null){
                    instance = new CrptApi(config);
                }
            }
        }
        return instance;
    }

    // Конструктор класса CrptApi
    private CrptApi(Config config){
        this.config = config; // Конфигурации с ограничением количества запросов
        this.semaphore = new Semaphore(config.getRequestLimit()); // Семафор, принимает в качестве разрешений параметр конфигурации
        this.scheduledExecutorService = Executors.newSingleThreadScheduledExecutor(); // Однопоточный планировщик задач - периодически сбрасывает семафор

        // Сброс семафора. Сбрасывает количество разрешений у семафора через определенный период времени
        scheduledExecutorService.scheduleAtFixedRate(
                this::resetSemaphore, // метод сброса семафора(реализован ниже)
                config.getTimeWindow(), // Задержка перед первым запуском
                config.getTimeWindow(), // Период между вызовами
                config.getTimeUnit() // Единица времени - все параметры берутся из класса конфигурации
        );

    }

    // Метод для отправки документов в честный знак
    public ApiResponse sendDocument(Document document, String signature)
            throws InterruptedException {
        semaphore.acquire(); // Семафор для ограничения запросов. Если разрешений нет, поток блокируется до обнуления лимита
        try {

            // Кодируем в Base64 для отправки к API. Можно вынести в отдельный метод
            String encodedDoc = Base64.getEncoder().encodeToString(document.getProductDocument().getBytes(StandardCharsets.UTF_8));
            String encodedSig = Base64.getEncoder().encodeToString(signature.getBytes(StandardCharsets.UTF_8));

            // Формируем JSON. Можно вынести в отдельный метод
            Map<String, Object> requestData = new LinkedHashMap<>(); // Сохраняем порядок данных
            requestData.put("document_format", document.getDocumentFormat());
            requestData.put("product_document", encodedDoc);
            requestData.put("signature", encodedSig);
            requestData.put("type", document.getType());

            ObjectMapper mapper = new ObjectMapper();
            String jsonContent = mapper.writeValueAsString(requestData);

            // Отправляем запрос к API
             return performApiCall(jsonContent, document.productGroup);
        } catch (Exception e) {
            throw new InterruptedException("Failed to send document: " + e.getMessage());
        } finally { // В любом случае ворзвращаем разрешение в семафор, даже если произошла ошибка. Необходимо для корректной работы ограничителя
            semaphore.release();
        }
    }

    // Метод отправки запроса к API. Запросы отправляются синхронно. Поток будет остановлен до получения ответа.
    // Минусы - При медленном ответе API поток останавливается на время ответа, низкая производительность в высоконагруженных системах. Плюсы - Простота, гарантия порядка вызова запросов, соблюдение лимитов
    // Альтернатива - ассинхронное отправление запросов. Необходимо реализовать очередь для для запросов(можно использовать BlockingQueue), синхронизировать счетчик(можно использовать AtomicInteger).
    // Создать фиксированный пул потоков для отправки запросов. Использовать ассинхронный HttpClient. Использовать Future для ассинхронной обработки ответов от API
    // Плюсы - потоки не блокируются, выдерживает высокую нагрузку. Минусы - сложная реализация, необходимость управления жизненным циклом пула потоков
    public ApiResponse performApiCall(String jsonContent, String productGroup) throws Exception {
        HttpClient client = HttpClient.newHttpClient(); // Создаем HttpClient
        HttpRequest request = HttpRequest.newBuilder() // Готовим запрос
                .uri(URI.create("https://ismp.crpt.ru/api/v3/lk/documents/create?pg=" + productGroup))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + getAuthToken())
                .POST(HttpRequest.BodyPublishers.ofString(jsonContent))
                .build();

        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString()); // Отправляем запрос
            return new ApiResponse(response.statusCode(), response.body()); // Получаем ответ
        } catch (IOException | InterruptedException e) {
            throw new Exception("API request failed", e);
        }
    }

    // Метод заглушка для получения токена
    private String getAuthToken(){
        // Токен должен быть получен методом обращения к апи честного знака  /api/v3/auth/cert/
        return "123";
    }

    // Класс ответа от API
    @Getter
    public static class ApiResponse{
        private final int statusCode; // Статус ответа
        private final String body; // Тело ответа

        public ApiResponse(int statudCode, String body){
            this.statusCode = statudCode;
            this.body = body;
        }
    }

    // Метод для сброса счетчика разрешений семафора
    private void resetSemaphore(){
        int availablePermits = semaphore.availablePermits(); // Получаем текущее количество разраешений
        if(availablePermits < config.getRequestLimit()){ // Сравниваем текущее количество разрешений с лимитом из конфигурации
            semaphore.release(config.getRequestLimit() - availablePermits); // Восстанавливаем количество разрешений
        }
    }

    // Метод завершения работы планировщика ScheduledExecutorService
    public void shutdown(){
        scheduledExecutorService.shutdown(); // запуск остановки ExecutorService
        try {
            if(!scheduledExecutorService.awaitTermination(1, TimeUnit.SECONDS)){ // Ожидание завершения с таймаутом. Блокируем поток на время заданное в параметрах
                // Если планировщик не оставливается за заданный промежуток времени, вызывается scheduledExecutorService.shutdownNow();
                scheduledExecutorService.shutdownNow();
            }

        }
        catch(InterruptedException e){
            scheduledExecutorService.shutdown();
        }
    }

    // Класс документа для отправки по API
    @Setter
    @Getter
    public static class Document {

        private String documentFormat;
        private String productDocument;
        private String productGroup;
        private String type;

        public Document(String documentFormat, String productDocument, String productGroup, String type) {
            this.documentFormat = documentFormat;
            this.productDocument = productDocument;
            this.productGroup = productGroup;
            this.type = type;
        }
    }

}


