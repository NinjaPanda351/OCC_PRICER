package com.cardpricer.gui.panel;

import com.cardpricer.model.Card;
import org.apache.commons.csv.CSVFormat;
import org.junit.jupiter.api.Test;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class InventoryPanelTest {
    @Test void quantityUploadsUseSameSpecialCodesAsPriceAndReceivingFiles() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                var panel = new InventoryPanel();
                Card regular = new Card("Gideon Blackblade","WAR","13"); regular.setFoilPrice("5");
                Card japanese = regular.copy(); japanese.setCollectorNumber("13★"); japanese.setFoilPrice("25");
                Card surge = new Card("Surge","40K","129★"); surge.setFoilPrice("10");
                var cards = List.of(regular,japanese,surge);
                var loaded = InventoryPanel.class.getDeclaredField("loadedCards"); loaded.setAccessible(true); loaded.set(panel,cards);
                var populate = InventoryPanel.class.getDeclaredMethod("populateTable",List.class); populate.setAccessible(true); populate.invoke(panel,cards);
                var table = InventoryPanel.class.getDeclaredField("tableModel"); table.setAccessible(true);
                var model = (DefaultTableModel)table.get(panel);
                model.setValueAt(2,0,5); model.setValueAt(3,1,5); model.setValueAt(4,2,5);
                var export = InventoryPanel.class.getDeclaredMethod("exportToChangeQtyFormat",String.class); export.setAccessible(true);
                Path file = Path.of((String)export.invoke(panel,"test"));
                try (var parser = CSVFormat.RFC4180.parse(Files.newBufferedReader(file))) {
                    var rows = parser.getRecords();
                    assertEquals(List.of("WAR 13F","WAR 13jF","40K 129S"),rows.stream().map(row -> row.get(0)).toList());
                    assertEquals(List.of("2","3","4"),rows.stream().map(row -> row.get(4)).toList());
                    assertTrue(rows.stream().allMatch(row -> row.size()==5));
                } finally { Files.deleteIfExists(file); }
                assertEquals("13★",japanese.getCollectorNumber());
                assertEquals("129★",surge.getCollectorNumber());
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
}
