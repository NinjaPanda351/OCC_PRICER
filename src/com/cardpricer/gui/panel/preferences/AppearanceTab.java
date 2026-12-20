package com.cardpricer.gui.panel.preferences;

import com.cardpricer.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.function.Supplier;

/** The Appearance tab: theme selection. */
public final class AppearanceTab {

    private final Supplier<Component> owner;
    private JComboBox<String> themeCombo;
    private JButton applyButton;

    public AppearanceTab(Supplier<Component> owner) {
        this.owner = owner;
    }

    public JPanel create() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(15, 10, 10, 10));

        JPanel themeSection = createThemeSection();
        themeSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(themeSection);
        panel.add(Box.createVerticalGlue());
        return panel;
    }

    private JPanel createThemeSection() {
        JPanel section = AppTheme.surface(new BorderLayout(0, 22), 24);
        section.setMaximumSize(new Dimension(Integer.MAX_VALUE, 270));
        section.setPreferredSize(new Dimension(750, 270));
        JPanel heading = AppTheme.transparent(new BorderLayout(20, 0));
        JPanel copy = AppTheme.transparent(new GridLayout(3, 1, 0, 7));
        JLabel title = new JLabel("Make it your workspace"); title.setFont(AppTheme.FONT_HEADING.deriveFont(20f));
        copy.add(title);
        copy.add(AppTheme.mutedLabel("OCC Midnight pairs charcoal surfaces with subtle blue accents."));
        copy.add(AppTheme.mutedLabel("Choose a look that feels comfortable through a full day at the counter."));
        heading.add(copy, BorderLayout.CENTER);
        JPanel palette = AppTheme.transparent(new GridLayout(1, 4, 5, 0));
        for (int hex : new int[]{0x111720, 0x192230, 0x4266AE, 0x83A9F4}) {
            JPanel swatch = new JPanel(); swatch.setBackground(new Color(hex));
            swatch.setPreferredSize(new Dimension(22, 28)); palette.add(swatch);
        }
        JPanel colors = AppTheme.transparent(new com.cardpricer.gui.WrapLayout(FlowLayout.RIGHT, 0, 0)); colors.add(palette); heading.add(colors, BorderLayout.EAST);
        section.add(heading, BorderLayout.NORTH);
        JPanel selection = AppTheme.transparent(new BorderLayout(12, 8));
        JLabel label = AppTheme.mutedLabel("Application theme");
        themeCombo = new JComboBox<>(ThemeSettings.names()); label.setLabelFor(themeCombo);
        themeCombo.setSelectedItem(ThemeSettings.getSavedTheme());
        selection.add(label, BorderLayout.NORTH); selection.add(themeCombo, BorderLayout.CENTER);
        applyButton = AppTheme.primaryButton("Apply theme"); applyButton.addActionListener(e -> applyTheme());
        JPanel apply = AppTheme.transparent(new BorderLayout()); apply.add(applyButton, BorderLayout.SOUTH);
        selection.add(apply, BorderLayout.EAST);
        section.add(selection, BorderLayout.CENTER);
        section.add(AppTheme.mutedLabel("Applies to all open windows. Your choice is remembered for next time."), BorderLayout.SOUTH);
        return section;
    }

    private void applyTheme() {
        String selectedTheme = (String) themeCombo.getSelectedItem();

        try {
            // Save preference
            ThemeSettings.saveTheme(selectedTheme);

            // Apply theme immediately
            ThemeSettings.applyThemeByName(selectedTheme);

            // Update all open windows
            for (Window window : Window.getWindows()) {
                SwingUtilities.updateComponentTreeUI(window);
            }

            JOptionPane.showMessageDialog(
                    owner.get(),
                    "Theme applied successfully!",
                    "Theme Changed",
                    JOptionPane.INFORMATION_MESSAGE
            );
        } catch (Exception e) {
            JOptionPane.showMessageDialog(
                    owner.get(),
                    "Failed to apply theme: " + e.getMessage(),
                    "Error",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }
}
