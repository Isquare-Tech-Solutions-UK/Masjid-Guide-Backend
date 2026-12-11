package com.masjidapp.contentchange;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class PagesRevalidatorTest {

    private HttpServer server;
    private final List<String> received = new ArrayList<>();
    private int answer = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/revalidate", exchange -> {
            received.add(exchange.getRequestHeaders().getFirst(PagesRevalidator.SECRET_HEADER) + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(answer, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/api/revalidate";
    }

    @Test
    void postsTheSlugWithTheSecret() {
        new PagesRevalidator(url(), "s3cret", Runnable::run).revalidate("alnoor");

        assertThat(received).containsExactly("s3cret {\"slug\":\"alnoor\"}");
    }

    @Test
    void doesNothingUntilBothUrlAndSecretAreSet() {
        new PagesRevalidator(url(), "", Runnable::run).revalidate("alnoor");
        new PagesRevalidator("", "s3cret", Runnable::run).revalidate("alnoor");

        assertThat(received).isEmpty();
        assertThat(new PagesRevalidator(url(), " ", Runnable::run).isEnabled()).isFalse();
    }

    @Test
    void aFailedRefreshIsOnlyLogged() {
        answer = 401;
        assertThatCode(() -> new PagesRevalidator(url(), "wrong", Runnable::run).revalidate("alnoor"))
                .doesNotThrowAnyException();
        assertThatCode(() -> new PagesRevalidator("http://127.0.0.1:9/nowhere", "s", Runnable::run).revalidate("alnoor"))
                .doesNotThrowAnyException();
    }
}
