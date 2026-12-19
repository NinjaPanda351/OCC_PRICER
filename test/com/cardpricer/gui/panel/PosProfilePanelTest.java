package com.cardpricer.gui.panel;

import com.cardpricer.service.PosProfile;
import com.cardpricer.service.PosProfiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PosProfilePanelTest {
    @TempDir Path directory;

    private static <T extends Component> List<T> all(Container root, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof Container container) found.addAll(all(container, type));
        }
        return found;
    }

    @Test
    void previewsEditsAndSavesANewVersion() throws Exception {
        PosProfile before = PosProfiles.active();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Path file = directory.resolve("pos-profile.json");
                    var panel = new PosProfilePanel(file);
                    var fields = all(panel, JTextField.class);   // name, department, category, tax, comma, foil, etched, surge
                    var save = all(panel, JButton.class).stream().filter(b -> b.getText().startsWith("Save")).findFirst().orElseThrow();
                    var preview = all(panel, JTextArea.class).getFirst();
                    assertFalse(save.isEnabled(), "unchanged settings have nothing to save");
                    assertTrue(preview.getText().contains("MKM 1F"));
                    assertTrue(preview.getText().contains("05,5.2,MKM 1F"));

                    fields.get(1).setText("12"); fields.get(5).setText("x");
                    assertTrue(save.isEnabled());
                    assertTrue(preview.getText().contains("12,5.2,MKM 1X"), preview.getText());

                    fields.get(5).setText("E");   // clashes with the etched letter
                    assertFalse(save.isEnabled());
                    assertTrue(preview.getText().contains("Cannot use these settings"));

                    fields.get(5).setText("X");
                    save.doClick();
                    assertEquals(2, PosProfiles.load(file).version());
                    assertEquals("12", PosProfiles.active().department());
                    assertFalse(save.isEnabled());
                } catch (java.io.IOException e) { throw new RuntimeException(e); }
            });
        } finally { PosProfiles.activate(before); }
    }
}
