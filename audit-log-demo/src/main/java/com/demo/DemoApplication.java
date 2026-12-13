package com.demo;

import io.github.chad2li.audit.autoconfigure.AuditAutoConfiguration;
import io.github.chad2li.audit.autoconfigure.AuditStorageAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import({AuditAutoConfiguration.class, AuditStorageAutoConfiguration.class})
public class DemoApplication {
    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }
}
