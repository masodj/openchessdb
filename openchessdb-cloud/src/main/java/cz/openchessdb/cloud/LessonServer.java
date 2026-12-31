package cz.openchessdb.cloud;

import cz.openchessdb.cloud.service.LessonService;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The service started from other code - the tests of the application talk to a real one. On its
 * own it is started as {@link CloudApplication}.
 */
public final class LessonServer implements AutoCloseable {
    private final ConfigurableApplicationContext context;

    /** Starts the service at the address; a port of 0 takes one that is free. */
    public LessonServer(String address, int port) {
        this(address, port, new String[0]);
    }

    /** As above, with more settings as arguments ({@code --name=value}): a database to keep the lessons in, for one. */
    public LessonServer(String address, int port, String... more) {
        java.util.List<String> arguments = new java.util.ArrayList<>(java.util.List.of(
                // as arguments: they go before what the settings of the service say
                "--server.address=" + address, "--server.port=" + port, "--management.server.port=-1",
                "--spring.main.banner-mode=off", "--server.shutdown=immediate",
                "--logging.file.name=")); // a service started for a test writes no log file
        arguments.addAll(java.util.List.of(more));
        context = new SpringApplicationBuilder(CloudApplication.class)
                .web(WebApplicationType.SERVLET)
                .run(arguments.toArray(String[]::new));
    }

    public int port() {
        return Integer.parseInt(context.getEnvironment().getProperty("local.server.port"));
    }

    /** How many lessons are going on. */
    public int lessons() {
        return context.getBean(LessonService.class).count();
    }

    @Override
    public void close() {
        context.close();
    }
}
