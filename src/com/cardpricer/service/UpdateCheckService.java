package com.cardpricer.service;

import com.cardpricer.util.AppVersion;
import org.json.JSONObject;

import javax.swing.*;
import java.awt.*;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Checks GitHub Releases for a newer version of OCC Card Pricer on a daemon thread
 * so it never blocks the UI at startup.
 *
 * <p>When a newer version is found the supplied {@code onUpdateAvailable} callback
 * receives a ready-to-display banner {@link JPanel} that can be added to the main
 * frame.  In the packaged Windows app its "Update now" button installs the release
 * through {@link UpdateInstaller}; elsewhere "Download" opens the releases page.
 *
 * <p>Nothing is installed until the user clicks and confirms.
 */
public class UpdateCheckService {
    private static final System.Logger LOG = System.getLogger(UpdateCheckService.class.getName());

    private static final String API_URL =
            "https://api.github.com/repos/" + AppVersion.GITHUB_OWNER
            + "/" + AppVersion.GITHUB_REPO + "/releases/latest";

    private static final String RELEASES_PAGE =
            "https://github.com/" + AppVersion.GITHUB_OWNER
            + "/" + AppVersion.GITHUB_REPO + "/releases/latest";

    /**
     * Starts the update check on a background daemon thread.
     *
     * @param onUpdateAvailable called on the EDT when a newer version is found;
     *                          receives the banner panel to display
     * @param prepareExit       saves open work before an install; false cancels it
     */
    public static void checkAsync(Consumer<JPanel> onUpdateAvailable, BooleanSupplier prepareExit) {
        Thread thread = new Thread(() -> {
            try {
                JSONObject release = fetchLatestRelease();
                String latestTag = release.getString("tag_name");

                String latestVersion = latestTag.startsWith("v")
                        ? latestTag.substring(1)
                        : latestTag;

                if (isNewer(latestVersion, AppVersion.CURRENT)) {
                    UpdateInstaller.Installer installer = UpdateInstaller.isSupported()
                            ? UpdateInstaller.find(release, latestVersion).orElse(null) : null;
                    SwingUtilities.invokeLater(() -> onUpdateAvailable.accept(
                            buildBanner(latestVersion, installer, prepareExit)));
                }
            } catch (Exception e) {
                // Update check is best-effort: log and carry on without a banner
                LOG.log(System.Logger.Level.WARNING, "Update check failed", e);
            }
        }, "update-check-thread");
        thread.setDaemon(true);
        thread.start();
    }

    /** Fetches the latest release, including its assets, from the GitHub API. */
    private static JSONObject fetchLatestRelease() throws Exception {
        URL url = new URI(API_URL).toURL();
        URLConnection conn = url.openConnection();
        conn.setConnectTimeout(5_000);
        conn.setReadTimeout(5_000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "OCC-Card-Pricer/" + AppVersion.CURRENT);

        try (InputStream in = conn.getInputStream()) {
            return new JSONObject(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /**
     * Compares two semantic-version strings (major.minor.patch).
     *
     * @return {@code true} if {@code candidate} is strictly newer than {@code current}
     */
    static boolean isNewer(String candidate, String current) {
        try { return com.cardpricer.util.VersionNumber.parse(candidate).compareTo(com.cardpricer.util.VersionNumber.parse(current))>0; }
        catch (IllegalArgumentException e) { return false; }
    }

    /** Builds the dismissible update-available banner panel. */
    private static JPanel buildBanner(String newVersion, UpdateInstaller.Installer installer,
                                      BooleanSupplier prepareExit) {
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
                Desktop.getDesktop().browse(new URI(RELEASES_PAGE));
            }
        } catch (Exception e) {
            LOG.log(System.Logger.Level.WARNING, "Failed to open browser", e);
        }
    }
}
