package io.printory.config;

import jakarta.servlet.MultipartConfigElement;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class MultipartConfiguration {

    @Bean
    MultipartConfigElement multipartConfigElement(@Value("${printory.storage.max-blob-bytes}") long maxBlobBytes) {
        return new MultipartConfigElement("", maxBlobBytes, Math.addExact(maxBlobBytes, 64 * 1024), 0);
    }
}
