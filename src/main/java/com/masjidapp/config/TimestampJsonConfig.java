package com.masjidapp.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * Timestamps (created, updated, last seen, sent...) are kept as UTC {@link LocalDateTime}s.
 * Written without an offset, a browser reads them in its own zone, so a viewer outside the
 * UK saw them hours out (MG-218, B3). The admin and console APIs now write them as UTC
 * instants ("2026-12-12T10:00:00Z"), and the apps show them in the masjid's time zone.
 *
 * <p>Wall-clock fields marked {@link com.masjidapp.util.WallClock} are written as before. The
 * member API (the app, website and TV, already released) keeps the old format.
 */
@Configuration
public class TimestampJsonConfig {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer utcTimestamps() {
        // Registered after the Java time module, so it wins for LocalDateTime.
        return builder -> builder.serializerByType(LocalDateTime.class, new UtcTimestampSerializer());
    }

    static final class UtcTimestampSerializer extends StdSerializer<LocalDateTime> {

        UtcTimestampSerializer() {
            super(LocalDateTime.class);
        }

        @Override
        public void serialize(LocalDateTime value, JsonGenerator gen, SerializerProvider provider) throws IOException {
            if (isMemberRequest()) {
                LocalDateTimeSerializer.INSTANCE.serialize(value, gen, provider);
                return;
            }
            gen.writeString(value.truncatedTo(ChronoUnit.MILLIS).toInstant(ZoneOffset.UTC).toString());
        }

        private static boolean isMemberRequest() {
            if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
                return false;
            }
            HttpServletRequest request = attributes.getRequest();
            String path = request.getRequestURI().substring(request.getContextPath().length());
            return path.startsWith("/member/");
        }
    }
}
