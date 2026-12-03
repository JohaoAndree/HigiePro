package com.higiepro.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** higiepro-worker (7.1): proceso desacoplado de las réplicas web para no degradar su rendimiento (T-DISP-04). */
@SpringBootApplication
@EnableScheduling
public class HigieProWorkerApplication {
    public static void main(String[] args) {
        SpringApplication.run(HigieProWorkerApplication.class, args);
    }
}
