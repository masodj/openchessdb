package cz.openchessdb.cloud;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/** The service behind what OpenChessDB does over the internet; for now, lessons on a shared board. */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class CloudApplication {
    public static void main(String[] args) {
        SpringApplication.run(CloudApplication.class, args);
    }
}
