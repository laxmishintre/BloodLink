package com.bloodlink.web;

import com.bloodlink.web.server.BloodLinkServer;
import com.bloodlink.web.store.DonorStore;

import java.nio.file.Path;

/**
 * Entry point for the BloodLink web server.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        int port = parsePort(System.getenv("PORT"), 8080);
        Path baseDir = Path.of("").toAbsolutePath().normalize();
        Path frontendDir = baseDir.resolve("frontend");
        Path dataDir = baseDir.resolve("data");

        DonorStore store = new DonorStore(dataDir, true);
        BloodLinkServer server = new BloodLinkServer(port, frontendDir, store);
        server.start();

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        System.out.println("BloodLink server running at http://127.0.0.1:" + server.getPort());
        System.out.println("Data directory: " + dataDir);
    }

    private static int parsePort(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 && parsed <= 65535 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
