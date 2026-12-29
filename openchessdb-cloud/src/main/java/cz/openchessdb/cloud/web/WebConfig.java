package cz.openchessdb.cloud.web;

import cz.openchessdb.cloud.config.LessonProperties;
import cz.openchessdb.cloud.config.VideoProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/** Where the lessons are reached, and what goes out with every answer of the service. */
@Configuration(proxyBeanMethods = false)
@EnableWebSocket
class WebConfig implements WebSocketConfigurer {
    private final LessonSocketHandler handler;
    private final LessonProperties limits;
    private final VideoProperties video;

    WebConfig(LessonSocketHandler handler, LessonProperties limits, VideoProperties video) {
        this.handler = handler;
        this.limits = limits;
        this.video = video;
    }

    /**
     * The lessons are at /ws, beside the page that a browser follows them with. Anybody may come:
     * a lesson is joined by its code, from the application or from a page of whatever address
     * the service is published at.
     */
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws").setAllowedOriginPatterns("*");
    }

    /** No message longer than a lesson needs, and no connection that says nothing - not even to a ping. */
    @Bean
    ServletServerContainerFactoryBean webSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize((int) limits.maxMessageSize().toBytes());
        container.setMaxBinaryMessageBufferSize(1024);
        container.setMaxSessionIdleTimeout(limits.silence().toMillis());
        return container;
    }

    /** The page runs its own script and talks to this service; nothing else, and nobody frames it. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    OncePerRequestFilter securityHeaders() {
        // a LiveKit server at another address than the page's is talked to as well
        String livekit = video.url().matches("(?i)(wss?|https?)://.+")
                ? " " + java.net.URI.create(video.url().replaceFirst("(?i)^ws", "http")).resolve("/").toString().replaceAll("/$", "") : "";
        String policy = "default-src 'self'; connect-src 'self' ws: wss:" + livekit + "; media-src 'self' blob: mediastream:; "
                + "img-src 'self' data:; frame-ancestors 'none'";
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                response.setHeader("Content-Security-Policy", policy);
                // a camera and a microphone for the page itself, for the video of a lesson; nothing else of the device
                response.setHeader("Permissions-Policy", "camera=(self), microphone=(self), geolocation=(), payment=()");
                response.setHeader("X-Content-Type-Options", "nosniff");
                response.setHeader("Referrer-Policy", "no-referrer");
                chain.doFilter(request, response);
            }
        };
    }
}
