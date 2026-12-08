package com.SocialPairly_Workflow_Manager.config;

import com.SocialPairly_Workflow_Manager.util.EmailLinkOrigin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;

@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * {@code @Async} mail methods run after the HTTP request is gone. This captures the site the member used
     * (localhost, IP or domain) on the submitting thread so the email can link back to it. Spring Boot applies
     * a {@link TaskDecorator} bean to its default task executor automatically.
     */
    @Bean
    public TaskDecorator emailLinkOriginTaskDecorator(
            @Value("${app.email.allowed-hosts:" + EmailLinkOrigin.DEFAULT_ALLOWED_HOSTS + "}") String allowedHosts) {
        return task -> {
            String origin = EmailLinkOrigin.fromCurrentRequest(allowedHosts);
            return () -> EmailLinkOrigin.runWith(origin, task);
        };
    }
}
