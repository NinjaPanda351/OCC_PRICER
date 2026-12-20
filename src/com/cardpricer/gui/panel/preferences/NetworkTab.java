package com.cardpricer.gui.panel.preferences;

import com.cardpricer.gui.panel.PreferencesPanel;
import com.cardpricer.service.AppSettings;
import com.cardpricer.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/** The Network tab: shared trades folder, condition prices and the flagged-price confirmation. */
public final class NetworkTab {

    private final Supplier<Component> owner;
    private final Runnable folderSaved;
    private JTextField sharedFolderField;

    /** {@code folderSaved} runs after a new shared folder path is stored. */
    public NetworkTab(Supplier<Component> owner, Runnable folderSaved) {
        this.owner = owner;
        this.folderSaved = folderSaved;
    }

    public JPanel create() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(15, 10, 10, 10));

        JPanel section = new JPanel(new GridBagLayout());
        section.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Shared Trades Folder"),
                new EmptyBorder(12, 12, 12, 12)
        ));
        section.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Row 0: label + field + Browse button
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        section.add(new JLabel("Folder path:"), gbc);

        gbc.gridx = 1; gbc.weightx = 1.0;
        sharedFolderField = new JTextField(AppSettings.sharedTradesFolder(), 28);
        sharedFolderField.setToolTipText("e.g. \\\\PC-NAME\\Trades");
        section.add(sharedFolderField, gbc);

        gbc.gridx = 2; gbc.weightx = 0;
        JButton browseBtn = new JButton("Browse...");

        browseBtn.addActionListener(e -> browseForSharedFolder(browseBtn));
        section.add(browseBtn, gbc);

        // Row 1: help text
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JLabel helpLabel = new JLabel("<html>Set to a shared network folder (e.g. <code>\\\\PC-NAME\\Trades</code>) so all computers read/write the same trade files.</html>");
        helpLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        helpLabel.setFont(helpLabel.getFont().deriveFont(Font.ITALIC, 11f));
        section.add(helpLabel, gbc);

        // Row 2: Test + Save buttons
        gbc.gridy = 2; gbc.gridwidth = 3;
        JPanel btnRow = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 8, 0));
        btnRow.setOpaque(false);

        JButton saveBtn = AppTheme.primaryButton("Save");
        saveBtn.addActionListener(e -> saveSharedFolder());

        JButton testBtn = new JButton("Test Connection");

        testBtn.addActionListener(e -> testSharedFolder());

        btnRow.add(saveBtn);
        btnRow.add(testBtn);
        section.add(btnRow, gbc);

        section.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(section);

        JPanel conditions = new JPanel(new BorderLayout(0, 6));
        conditions.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder("Condition prices"), new EmptyBorder(12, 12, 12, 12)));
        JCheckBox useTcgplayer = new JCheckBox("Use TCGplayer's price for LP, MP, HP and DMG cards", com.cardpricer.service.ConditionPricing.enabledInSettings());
        useTcgplayer.addActionListener(e -> com.cardpricer.service.ConditionPricing.setEnabledInSettings(useTcgplayer.isSelected()));
        JLabel conditionHelp = new JLabel("<html>Real prices per condition come from TCGplayer (through tcgtracking.com) and need at least "
                + com.cardpricer.service.ConditionPricing.MIN_LISTINGS + " listings. Otherwise the condition percentage is used and the line is marked with a warning. "
                + "Applies to the next price; open trades keep their prices unless you change a condition.</html>");
        conditionHelp.setForeground(UIManager.getColor("Label.disabledForeground"));
        conditionHelp.setFont(conditionHelp.getFont().deriveFont(Font.ITALIC, 11f));
        conditions.add(useTcgplayer, BorderLayout.NORTH);
        conditions.add(conditionHelp, BorderLayout.CENTER);
        conditions.setAlignmentX(Component.LEFT_ALIGNMENT);
        conditions.setMaximumSize(new Dimension(Integer.MAX_VALUE, conditions.getPreferredSize().height + 20));
        panel.add(Box.createVerticalStrut(10));
        panel.add(conditions);
        JCheckBox askFlagged = new JCheckBox("Ask before saving trades with flagged prices", PreferencesPanel.askBeforeSavingFlagged());
        askFlagged.addActionListener(e -> java.util.prefs.Preferences.userNodeForPackage(PreferencesPanel.class)
                .putBoolean(PreferencesPanel.ASK_FLAGGED_KEY, askFlagged.isSelected()));
        askFlagged.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(Box.createVerticalStrut(10));
        panel.add(askFlagged);
        panel.add(Box.createVerticalGlue());
        return panel;
    }

    private void browseForSharedFolder(JButton browseButton) {
        String current = sharedFolderField.getText().trim();
        if (current.isEmpty()) { chooseSharedFolder(null); return; }
        File dir = new File(current);
        browseButton.setEnabled(false);
        // File.exists() on an unreachable UNC path can block for 30+ seconds.
        java.util.function.Consumer<Boolean> open = exists -> {
            browseButton.setEnabled(true);
            if (owner.get().isShowing()) chooseSharedFolder(exists ? dir : null);
        };
        if (!com.cardpricer.gui.BackgroundOperation.start(owner.get(), dir::exists, open, failure -> open.accept(false)))
            browseButton.setEnabled(true);
    }

    private void chooseSharedFolder(File start) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Select Shared Trades Folder");
        if (start != null) chooser.setCurrentDirectory(start);
        if (chooser.showOpenDialog(owner.get()) == JFileChooser.APPROVE_OPTION) {
            sharedFolderField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void saveSharedFolder() {
        String path = sharedFolderField.getText().trim();
        AppSettings.setSharedTradesFolder(path);
        folderSaved.run();
        JOptionPane.showMessageDialog(owner.get(),
                "Shared folder saved:\n" + (path.isEmpty() ? "(none)" : path),
                "Saved", JOptionPane.INFORMATION_MESSAGE);
    }

    private void testSharedFolder() {
        String path = sharedFolderField.getText().trim();
        if (path.isEmpty()) {
            JOptionPane.showMessageDialog(owner.get(), "No folder path entered.", "Test", JOptionPane.WARNING_MESSAGE);
            return;
        }
        // Run all network I/O on a background thread — File.exists() on a UNC path can
        // block for 30+ seconds when the host is unreachable (ethernet↔WiFi routing).
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                ExecutorService exec = Executors.newSingleThreadExecutor();
                try {
                    File dir = new File(path);
                    boolean exists;
                    try {
                        exists = exec.submit(() -> dir.exists() && dir.isDirectory())
                                .get(5, TimeUnit.SECONDS);
                    } catch (TimeoutException e) {
                        return "TIMEOUT";
                    }
                    if (!exists) return "NOT_FOUND";
                    Path tmp = Files.createTempFile(dir.toPath(), ".occ_test_", ".tmp");
                    Files.delete(tmp);
                    return "OK";
                } catch (IOException ex) {
                    return "NOT_WRITABLE:" + ex.getMessage();
                } catch (Exception ex) {
                    return "ERROR:" + ex.getMessage();
                } finally {
                    exec.shutdownNow();
                }
            }
            @Override
            protected void done() {
                String result;
                try { result = get(); } catch (Exception ex) { result = "ERROR:" + ex.getMessage(); }
                switch (result) {
                    case "OK" -> JOptionPane.showMessageDialog(owner.get(),
                            "Connection OK — folder is accessible and writable.",
                            "Test Passed", JOptionPane.INFORMATION_MESSAGE);
                    case "TIMEOUT" -> JOptionPane.showMessageDialog(owner.get(),
                            "Connection timed out — the folder may be unreachable:\n" + path,
                            "Test Failed", JOptionPane.ERROR_MESSAGE);
                    case "NOT_FOUND" -> JOptionPane.showMessageDialog(owner.get(),
                            "Path does not exist or is not a folder:\n" + path,
                            "Test Failed", JOptionPane.ERROR_MESSAGE);
                    default -> {
                        String detail = result.startsWith("NOT_WRITABLE:") ? result.substring(13)
                                      : result.startsWith("ERROR:")         ? result.substring(6)
                                      : result;
                        JOptionPane.showMessageDialog(owner.get(),
                                "Folder exists but is not writable:\n" + detail,
                                "Test Failed", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        }.execute();
    }
}
