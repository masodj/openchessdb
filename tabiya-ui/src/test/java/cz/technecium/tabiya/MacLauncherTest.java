package cz.technecium.tabiya;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class MacLauncherTest {
    private static final String[] ARGS = {"/games/liga.tby"};

    @Test
    void onAMacTheApplicationIsStartedAgainWithItsDockName() {
        assertEquals(List.of("/jdk/bin/java", "-Xmx2g", "-Xdock:name=Tabiya", "-Dtabiya.relaunched=true", "-cp",
                        "tabiya-ui.jar", "cz.technecium.tabiya.Tabiya", "/games/liga.tby"),
                MacLauncher.command("Mac OS X", "/jdk/bin/java", List.of("-Xmx2g", "-javaagent:/idea/idea_rt.jar=5:bin"),
                        "tabiya-ui.jar", false, ARGS));
    }

    @Test
    void notWhenItIsNotNeededOrWouldBreakSomething() {
        assertNull(MacLauncher.command("Linux", "/jdk/bin/java", List.of(), "tabiya-ui.jar", false, ARGS));
        assertNull(MacLauncher.command("Windows 11", "java.exe", List.of(), "tabiya-ui.jar", false, ARGS));
        assertNull(MacLauncher.command("Mac OS X", "/jdk/bin/java", List.of(), "tabiya-ui.jar", true, ARGS), "second process");
        assertNull(MacLauncher.command("Mac OS X", "/jdk/bin/java", List.of("-Xdock:name=Tabiya"), "tabiya-ui.jar", false, ARGS));
        assertNull(MacLauncher.command("Mac OS X", "/jdk/bin/java",
                List.of("-agentlib:jdwp=transport=dt_socket,address=127.0.0.1:5005"), "tabiya-ui.jar", false, ARGS), "debugger");
        assertNull(MacLauncher.command("Mac OS X", null, List.of(), "tabiya-ui.jar", false, ARGS));
    }
}
