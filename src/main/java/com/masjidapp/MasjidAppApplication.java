package com.masjidapp;

import org.springframework.boot.SpringApplication;
import java.util.TimeZone;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class MasjidAppApplication {

    public static void main(String[] args) {
        // Timestamps are stored as UTC LocalDateTimes; don't let the host's zone change that (MG-218).
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(MasjidAppApplication.class, args);
    }

}
