package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.Card;
import com.cardpricer.catalog.CardImageLoader;
import com.cardpricer.pricing.PriceEvidence;
import com.cardpricer.service.TaskCoordinator;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.util.concurrent.ExecutionException;

/** Asks the person to check a high-value card against the real one before it is added. */
public final class HighValueDialog {
    private HighValueDialog() {}

    /**
     * Shows a modal confirmation dialog for high-value cards.
     * Loads the card image asynchronously inside the dialog while the user reviews.
     *
     * @param card  the card about to be added
     * @param price the computed rounded price
     * @return {@code true} if the user confirmed; {@code false} to cancel
     */
    public static boolean confirm(Window owner, Card card, BigDecimal price, String finish, boolean guard) {
        JDialog dialog = new JDialog(owner,
                "Verify High-Value Card", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        JPanel main = new JPanel(new BorderLayout(14, 10));
        main.setBorder(new EmptyBorder(16, 16, 12, 16));

        // ── Left: card image ──────────────────────────────────────────────────
        int imgW = 200;
        int imgH = (int) (imgW * 1.396);
        JLabel imgLabel = new JLabel("<html><center style='color:gray;'>Loading…</center></html>",
                SwingConstants.CENTER);
        imgLabel.setPreferredSize(new Dimension(imgW, imgH));
        imgLabel.setBorder(BorderFactory.createLineBorder(new Color(80, 80, 80)));

        if (card.getImageUrl() != null) {
            final String imgUrl = card.getImageUrl();
            SwingWorker<ImageIcon, Void> verificationImage = new SwingWorker<>() {
                @Override protected ImageIcon doInBackground() throws Exception {
                    BufferedImage raw = CardImageLoader.read(imgUrl);
                    if (raw == null) return null;
                    int h = raw.getHeight() * imgW / raw.getWidth();
                    return new ImageIcon(raw.getScaledInstance(imgW, h, Image.SCALE_SMOOTH));
                }
                @Override protected void done() {
                    if (isCancelled() || !dialog.isDisplayable()) return;
                    try {
                        ImageIcon icon = get();
                        if (icon != null) {
                            imgLabel.setIcon(icon);
                            imgLabel.setText(null);
                            imgLabel.setPreferredSize(null);
                            dialog.pack();
                        }
                    } catch (InterruptedException | ExecutionException | RuntimeException ignored) {
                        // The dialog stays usable without the picture.
                    }
                }
            };
            dialog.addWindowListener(new WindowAdapter() {
                @Override public void windowClosed(WindowEvent event) { verificationImage.cancel(true); }
            });
            TaskCoordinator.execute(verificationImage);
        }

        // ── Centre: card info ─────────────────────────────────────────────────
        JPanel info = new JPanel();
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.setBorder(new EmptyBorder(0, 10, 0, 0));

        JLabel warnLabel = new JLabel("High-Value Card — Please Verify");
        warnLabel.setFont(warnLabel.getFont().deriveFont(Font.BOLD, 13f));
        warnLabel.setForeground(new Color(180, 100, 0));

        JLabel nameLabel = new JLabel(card.getName());
        nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 18f));

        String setInfo = card.getSetCode() + "  #" + card.getCollectorNumber();
        if (card.isReserved()) setInfo += "  [Reserved List]";
        JLabel setLabel = new JLabel(setInfo);
        setLabel.setForeground(UIManager.getColor("Label.disabledForeground"));

        JLabel priceLabel = new JLabel(String.format(java.util.Locale.ROOT, "Market Value:  $%.2f", price));
        priceLabel.setFont(priceLabel.getFont().deriveFont(Font.BOLD, 22f));
        priceLabel.setForeground(new Color(0, 140, 0));

        JLabel promptLabel = new JLabel(
                "<html>Physically verify the card before adding it to this trade.</html>");
        promptLabel.setFont(promptLabel.getFont().deriveFont(Font.PLAIN, 12f));

        info.add(warnLabel);
        info.add(Box.createVerticalStrut(10));
        info.add(nameLabel);
        info.add(Box.createVerticalStrut(4));
        info.add(setLabel);
        info.add(Box.createVerticalStrut(14));
        info.add(priceLabel);
        info.add(Box.createVerticalStrut(10));
        JLabel evidenceLabel = new JLabel("<html><div style='width:260px'>"
                + PriceEvidence.of(card, finish, false).html() + "</div></html>");
        evidenceLabel.setFont(evidenceLabel.getFont().deriveFont(Font.PLAIN, 12f));
        info.add(evidenceLabel);
        info.add(Box.createVerticalStrut(10));
        info.add(promptLabel);

        // ── Bottom: buttons ───────────────────────────────────────────────────
        boolean[] confirmed = {false};

        JButton addBtn = new JButton("Add to Trade");

        addBtn.putClientProperty("JButton.buttonType", "roundRect");
        addBtn.addActionListener(e -> { confirmed[0] = true; dialog.dispose(); });

        JButton cancelBtn = new JButton("Cancel");

        cancelBtn.putClientProperty("JButton.buttonType", "roundRect");
        cancelBtn.addActionListener(e -> dialog.dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(cancelBtn);
        buttons.add(addBtn);

        main.add(imgLabel,  BorderLayout.WEST);
        main.add(info,      BorderLayout.CENTER);
        main.add(buttons,   BorderLayout.SOUTH);

        dialog.setContentPane(main);
        dialog.getRootPane().setDefaultButton(addBtn);
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent event) {
                addBtn.requestFocusInWindow();
            }
        });
        dialog.pack();
        dialog.setMinimumSize(new Dimension(500, 300));
        dialog.setLocationRelativeTo(owner);
        QuietKeyGate.during(guard, () -> { dialog.setVisible(true); return null; }); // blocks until closed (modal)

        return confirmed[0];
    }
}
