package io.meshary.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
class SpringShutdown implements AppShutdown {

    private final ConfigurableApplicationContext context;

    /** Waits a moment so the response that announced the restart reaches the browser, then exits cleanly. */
    @Override
    public void stop() {
        var thread = new Thread(() -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            log.warn("Stopping so that the requested restore can be applied at the next start");
            System.exit(SpringApplication.exit(context, () -> 0));
        }, "meshary-restore-stop");
        thread.setDaemon(false);
        thread.start();
    }
}
