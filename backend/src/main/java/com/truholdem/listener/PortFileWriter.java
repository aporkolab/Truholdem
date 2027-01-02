package com.truholdem.listener;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Tells the development proxy of the web client (frontend/proxy.conf.js) which port to use.
 */
@Component
@Profile("dev")
public class PortFileWriter {

    private static final Logger logger = LoggerFactory.getLogger(PortFileWriter.class);
    private static final Path PORT_FILE = Path.of("../.backend-port");

    @EventListener
    public void writePort(WebServerInitializedEvent event) {
        try {
            Files.writeString(PORT_FILE, String.valueOf(event.getWebServer().getPort()));
            PORT_FILE.toFile().deleteOnExit();
        } catch (IOException e) {
            logger.warn("Could not write {}: {}", PORT_FILE, e.getMessage());
        }
    }
}
