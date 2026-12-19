package com.cardpricer.gui.panel;

import com.cardpricer.model.Card;
import com.cardpricer.model.Finish;
import com.cardpricer.service.PosProfile;
import com.cardpricer.service.PosProfiles;
import com.cardpricer.service.StockCodePolicy;
import com.cardpricer.util.AppTheme;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Path;

/** Edits the POS profile: where exported items are filed and how their stock codes are spelled. */
public final class PosProfilePanel extends JPanel {
    private final Path file;
    private PosProfile saved;
    private final JTextField name = new JTextField(16), department = new JTextField(8), category = new JTextField(8),
            taxCode = new JTextField(8), commaReplacement = new JTextField(2),
            foil = new JTextField(2), etched = new JTextField(2), surge = new JTextField(2);
    private final JCheckBox promoAliasing = new JCheckBox("Promo-set printings use their base set's foil code (PM15 12s exports as M15 12F)");
    private final JLabel versionLabel = AppTheme.mutedLabel(" ");
    private final JLabel status = AppTheme.mutedLabel(" ");
    private final JTextArea preview = new JTextArea(6, 50);
    private final JButton saveButton = new JButton("Save new version");

    public PosProfilePanel() { this(PosProfiles.defaultFile()); }

    public PosProfilePanel(Path file) {
        super(new BorderLayout(0, 10));
        this.file = file;
        setBorder(new EmptyBorder(15, 10, 10, 10));
        try { saved = PosProfiles.load(file); }
        catch (IOException e) { saved = PosProfile.OCC; status.setText("Saved profile unreadable, showing OCC defaults: " + e.getMessage()); }

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder("POS profile"), new EmptyBorder(12, 12, 12, 12)));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 5, 4, 5); gbc.anchor = GridBagConstraints.WEST;
        int row = 0;
        row = add(form, gbc, row, "Profile name", name, "A label for this set of rules.");
        row = add(form, gbc, row, "Department", department, "Written to every receiving and price-list row.");
        row = add(form, gbc, row, "Category", category, "Written to every receiving and price-list row.");
        row = add(form, gbc, row, "Tax code", taxCode, "Written to every receiving and price-list row.");
        row = add(form, gbc, row, "Comma replacement", commaReplacement, "Replaces commas in receiving descriptions. Leave empty to keep commas.");
        row = add(form, gbc, row, "Foil letter", foil, "Ends the stock code of a foil, such as MKM 1F.");
        row = add(form, gbc, row, "Etched letter", etched, "Ends the stock code of an etched foil.");
        row = add(form, gbc, row, "Surge letter", surge, "Ends the stock code of a surge foil.");
        gbc.gridx = 0; gbc.gridy = row++; gbc.gridwidth = 3;
        form.add(promoAliasing, gbc);
        add(form, BorderLayout.NORTH);

        preview.setEditable(false);
        preview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        JPanel previewPanel = new JPanel(new BorderLayout());
        previewPanel.setBorder(BorderFactory.createTitledBorder("Preview with these settings"));
        previewPanel.add(new JScrollPane(preview), BorderLayout.CENTER);

        JButton reset = new JButton("Load OCC defaults");
        reset.addActionListener(e -> { show(PosProfile.OCC); status.setText("OCC defaults loaded. Nothing changes until you save."); });
        saveButton.addActionListener(e -> save());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.add(saveButton); actions.add(reset); actions.add(versionLabel);
        JPanel south = new JPanel(new BorderLayout(0, 6));
        south.add(actions, BorderLayout.NORTH);
        south.add(status, BorderLayout.SOUTH);
        JPanel center = new JPanel(new BorderLayout(0, 10));
        center.add(previewPanel, BorderLayout.CENTER);
        center.add(south, BorderLayout.SOUTH);
        add(center, BorderLayout.CENTER);

        DocumentListener refresh = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refreshPreview(); }
            public void removeUpdate(DocumentEvent e) { refreshPreview(); }
            public void changedUpdate(DocumentEvent e) { refreshPreview(); }
        };
        for (JTextField field : new JTextField[]{name, department, category, taxCode, commaReplacement, foil, etched, surge})
            field.getDocument().addDocumentListener(refresh);
        promoAliasing.addActionListener(e -> refreshPreview());
        show(saved);
    }

    private static int add(JPanel form, GridBagConstraints gbc, int row, String label, JTextField field, String hint) {
        gbc.gridwidth = 1; gbc.gridy = row;
        gbc.gridx = 0; form.add(new JLabel(label), gbc);
        gbc.gridx = 1; form.add(field, gbc);
        gbc.gridx = 2; form.add(AppTheme.mutedLabel(hint), gbc);
        return row + 1;
    }

    private void show(PosProfile profile) {
        name.setText(profile.name()); department.setText(profile.department()); category.setText(profile.category());
        taxCode.setText(profile.taxCode()); commaReplacement.setText(profile.commaReplacement());
        foil.setText(profile.foilLetter()); etched.setText(profile.etchedLetter()); surge.setText(profile.surgeLetter());
        promoAliasing.setSelected(profile.promoAliasing());
        versionLabel.setText("Active: " + saved.name() + ", version " + saved.version());
        refreshPreview();
    }

    private PosProfile edited() {
        return new PosProfile(name.getText(), saved.version(), department.getText(), category.getText(), taxCode.getText(),
                commaReplacement.getText(), promoAliasing.isSelected(),
                foil.getText().strip().toUpperCase(java.util.Locale.ROOT), etched.getText().strip().toUpperCase(java.util.Locale.ROOT),
                surge.getText().strip().toUpperCase(java.util.Locale.ROOT));
    }

    private void refreshPreview() {
        try {
            PosProfile profile = edited();
            Card normal = card("Example Card, Reborn", "mkm", "1"), promo = card("Example Promo", "pm15", "12s");
            normal.setRarity("rare");
            StringBuilder text = new StringBuilder();
            text.append("Stock codes\n");
            text.append(String.format("  MKM 1 normal %s | foil %s | etched %s | surge %s%n",
                    StockCodePolicy.code(normal, Finish.NORMAL, profile), StockCodePolicy.code(normal, Finish.FOIL, profile),
                    StockCodePolicy.code(normal, Finish.ETCHED, profile), StockCodePolicy.code(normal, Finish.SURGE, profile)));
            text.append(String.format("  PM15 12s (promo) foil %s%n", StockCodePolicy.code(promo, Finish.FOIL, profile)));
            text.append("Price-list row\n  ").append(String.join(",", profile.department(), profile.category(),
                    StockCodePolicy.code(normal, Finish.FOIL, profile), "Example Card; Reborn", "Artist", "R", profile.taxCode(), "1.00")).append('\n');
            text.append("Receiving description\n  ").append(normal.getName().replace(",", profile.commaReplacement()));
            preview.setText(text.toString());
            saveButton.setEnabled(!profile.sameSettings(saved) || !profile.name().equals(saved.name()));
        } catch (IllegalArgumentException e) {
            preview.setText("Cannot use these settings yet:\n  " + e.getMessage());
            saveButton.setEnabled(false);
        }
    }

    private static Card card(String name, String set, String number) {
        return new Card(name, set, number);
    }

    private void save() {
        try {
            PosProfile result = PosProfiles.save(file, edited(), saved.version());
            saved = result;
            PosProfiles.activate(result);
            show(result);
            status.setText("Saved as version " + result.version() + ". New exports use it now; trades already approved keep their files.");
        } catch (IOException | IllegalArgumentException e) {
            status.setText("Not saved: " + e.getMessage());
        }
    }
}
