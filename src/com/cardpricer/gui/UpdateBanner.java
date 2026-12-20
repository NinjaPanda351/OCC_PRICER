package com.cardpricer.gui;

import com.cardpricer.service.UpdateCheckService;
import com.cardpricer.service.UpdateInstaller;

import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;

/**
 * The update-available banner. In the packaged Windows app its "Update now" button installs the
 * release through {@link UpdateInstaller}; elsewhere "Download" opens the releases page.
 *
 * <p>Nothing is installed until the user clicks and confirms.
 */
public final class UpdateBanner {
    private static final System.Logger LOG = System.getLogger(UpdateBanner.class.getName());

    private UpdateBanner() {}

    /** Builds the dismissible update-available banner panel. */
    public static JPanel create(UpdateCheckService.Available update, BooleanSupplier prepareExit) {
        String newVersion = update.version();
        UpdateInstaller.Installer installer = update.installer();
        JPanel banner = new JPanel(new BorderLayout(8, 0));
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0,
                        new Color(0x4A, 0x90, 0xD9)),
                BorderFactory.createEmptyBorder(6, 12, 6, 8)
        ));
        banner.setBackground(new Color(0x1E, 0x3A, 0x5F));

        JLabel msg = new JLabel("Version " + newVersion + " is available.");
        msg.setForeground(Color.WHITE);

        JButton downloadBtn = new JButton(installer == null ? "Download" : "Update now");
        downloadBtn.setFocusPainted(false);
        downloadBtn.addActionListener(e -> {
            if (installer == null) openBrowser();
            else install(banner, msg, downloadBtn, installer, prepareExit);
        });

        JButton dismissBtn = new JButton("✕");
        dismissBtn.setToolTipText("Dismiss");
        dismissBtn.setFocusPainted(false);
        dismissBtn.setBorderPainted(false);
        dismissBtn.setContentAreaFilled(false);
        dismissBtn.setForeground(new Color(0xCC, 0xCC, 0xCC));
        dismissBtn.addActionListener(e -> {
            Container parent = banner.getParent();
            if (parent != null) {
                parent.remove(banner);
                parent.revalidate();
                parent.repaint();
            }
        });

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        right.add(downloadBtn);
        right.add(dismissBtn);

        banner.add(msg, BorderLayout.CENTER);
        banner.add(right, BorderLayout.EAST);
        return banner;
    }

    private static void install(JPanel banner, JLabel message, JButton button,
                                UpdateInstaller.Installer installer, BooleanSupplier prepareExit) {
        String available = message.getText();
        button.setEnabled(false);
        message.setText("Downloading the update… you can keep working.");
        new SwingWorker<Path, Void>() {
            @Override protected Path doInBackground() throws Exception {
                return UpdateInstaller.download(installer);
            }

            @Override protected void done() {
                button.setEnabled(true);
                message.setText(available);
                Window window = SwingUtilities.getWindowAncestor(banner);
                try {
                    Path msi = get();
                    if (UpdateInstaller.otherInstanceRunning()) {
                        JOptionPane.showMessageDialog(window,
                                "Close the other OCC Card Pricer windows, then click Update now again.");
                        return;
                    }
                    if (JOptionPane.showConfirmDialog(window,
                            "The app will close, install the update and reopen. Continue?",
                            "Install update", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                    if (!prepareExit.getAsBoolean()) return;
                    UpdateInstaller.installAfterExit(msi);
                    System.exit(0);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException | java.io.IOException failure) {
                    Throwable cause = failure instanceof ExecutionException ? failure.getCause() : failure;
                    JOptionPane.showMessageDialog(window, "Update failed: " + cause.getMessage(),
                            "Update failed", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static void openBrowser() {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(UpdateCheckService.RELEASES_PAGE));
            }
        } catch (Exception e) {
            LOG.log(System.Logger.Level.WARNING, "Failed to open browser", e);
        }
    }
}
