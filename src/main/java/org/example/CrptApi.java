package org.example;


import lombok.Getter;

import java.util.Queue;
import java.util.concurrent.TimeUnit;
@Getter
public class CrptApi {

    private final Config config;

    private static volatile CrptApi instance;

    @Getter
    public static final class Config{
        private final TimeUnit timeUnit = TimeUnit.SECONDS;
        private final int requestLimit = 10;

    }

    private CrptApi(Config config){
        this.config = config;
    }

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



}


