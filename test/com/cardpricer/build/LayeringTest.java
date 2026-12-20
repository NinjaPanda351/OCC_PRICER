package com.cardpricer.build;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Non-UI packages must not depend on the UI. Comments and string literals are not dependencies. */
class LayeringTest {
    private static final Path SOURCES = Path.of("src", "com", "cardpricer");
    private static final Pattern GUI = Pattern.compile("\\bcom\\s*\\.\\s*cardpricer\\s*\\.\\s*gui\\b");
    private static final Pattern SWING = Pattern.compile("\\bjavax\\s*\\.\\s*swing\\b");
    private static final Pattern IGNORED = Pattern.compile(
            "\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\\n])+'|//[^\\n]*|/\\*[\\s\\S]*?\\*/");

    @Test
    void nonUiPackagesDoNotReferenceTheGui() throws IOException {
        assertEquals(List.of(), offenders(GUI, "service", "catalog", "pricing", "pos", "trade", "model", "util", "exception"));
    }

    @Test
    void servicesAndModelsDoNotUseSwing() throws IOException {
        assertEquals(List.of(), offenders(SWING, "service", "catalog", "pricing", "pos", "trade", "model"));
    }

    @Test
    void scanSeesCodeButNotCommentsOrStrings() {
        assertTrue(GUI.matcher(code("import com.cardpricer.gui.AppIcon;")).find());
        assertTrue(SWING.matcher(code("String s = \"//\"; javax.swing.JPanel panel;")).find());
        assertFalse(SWING.matcher(code("/** {@link javax.swing.SwingWorker} */ // javax.swing\n\"javax.swing\"")).find());
    }

    private static String code(String source) { return IGNORED.matcher(source).replaceAll(" "); }

    private static List<String> offenders(Pattern forbidden, String... packages) throws IOException {
        List<String> found = new ArrayList<>();
        for (String name : packages) {
            try (var files = Files.walk(SOURCES.resolve(name))) {
                for (Path file : files.filter(path -> path.toString().endsWith(".java")).sorted().toList()) {
                    if (forbidden.matcher(code(Files.readString(file))).find()) found.add(SOURCES.relativize(file).toString());
                }
            }
        }
        return found;
    }
}
