package io.meshary.service;

/** Stops Meshary after a restore has been requested, so that the next start applies it. */
public interface AppShutdown {

    void stop();
}
