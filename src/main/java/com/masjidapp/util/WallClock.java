package com.masjidapp.util;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a {@link java.time.LocalDateTime} that is a wall-clock time in the masjid's own
 * zone (an event's start, a scheduled send), not a moment. It is written as-is
 * ("2026-12-12T19:30:00", no offset), unlike timestamps (see {@code TimestampJsonConfig}).
 */
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@JsonSerialize(using = LocalDateTimeSerializer.class)
public @interface WallClock {
}
