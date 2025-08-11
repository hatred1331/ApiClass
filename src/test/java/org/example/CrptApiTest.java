package org.example;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class CrptApiTest {
    // Метод для сброса синглтона. Через класс получаем доступ к приватному полю instance и присваиваем ему значение null
    @AfterEach
    void resetSingleton() throws Exception{
        Field instanceField = CrptApi.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, null);
    }

    // Проверяем, что у нас используется один экземпляр класса CrptApi
    @Test
    void shouldReturnSameInstance(){
        CrptApi.Config config = new CrptApi.Config();
        CrptApi api1 = CrptApi.getInstance(config);
        CrptApi api2 = CrptApi.getInstance(config);
        assertSame(api1, api2);
    }

    // Проверяем, что используются дефолтные значения класса Config
    @Test
    void shouldUseDefaultConfigValues(){
        CrptApi.Config config = new CrptApi.Config();
        CrptApi api = CrptApi.getInstance(config);
        assertEquals(10, api.getConfig().getRequestLimit());
        assertEquals(TimeUnit.SECONDS, api.getConfig().getTimeUnit());
    }
    // Проверка создания единственного экземпляра класса CrptApi при работе в многопоточной среде
    @Test
    void testSingletonInMultithreadEnviroment() throws InterruptedException{
        final int threadCount = 50;
        final ExecutorService executorService = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch latch = new CountDownLatch(threadCount);
        final AtomicInteger instanceCount = new AtomicInteger(0);
        final AtomicInteger sameInstanceCount = new AtomicInteger(0);

        CrptApi.Config config = new CrptApi.Config();

        final CrptApi[] firstInstance = new CrptApi[1];

        for (int i = 0; i < threadCount; i++){
            executorService.execute(() -> {
                try {
                    CrptApi instance = CrptApi.getInstance(config);

                    synchronized (CrptApi.class){
                        if (firstInstance[0] == null){
                            firstInstance[0] = instance;
                            instanceCount.incrementAndGet();
                        } else {
                            if (firstInstance[0] == instance) {
                                sameInstanceCount.incrementAndGet();
                            }
                        }
                    }

                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executorService.shutdown();

        assertEquals(1, instanceCount.get());
        assertEquals(threadCount - 1, sameInstanceCount.get());
    }
}
