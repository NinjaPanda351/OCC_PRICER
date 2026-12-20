package com.cardpricer.gui.dialog;

import com.cardpricer.model.Card;
import com.cardpricer.catalog.CardImageLoader;
import com.cardpricer.service.TaskCoordinator;
import org.json.JSONArray;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * A large, zoomable view of one card. Mouse wheel (or + / -) zooms, drag pans, double-click toggles
 * fit and full size, F flips a double-faced card and Esc closes.
 */
public final class CardLightbox extends JDialog {
    private final List<String> faces;
    private final List<BufferedImage> pictures = new ArrayList<>();
    private int face;
    private double zoom = 1;          // 1 = fit to window
    private double panX, panY;        // offset in screen pixels while zoomed
    private Point dragFrom;
    private String status = "Loading image…";
    private final JComponent view = new JComponent() {
        @Override protected void paintComponent(Graphics graphics) { paintPicture((Graphics2D) graphics.create()); }
    };

    /** Opens the lightbox for the card; does nothing if it has no image. */
    public static void show(Window owner, Card card) {
        if (card == null || card.getImageUrl() == null) return;
        new CardLightbox(owner, card).setVisible(true);
    }

    /** Larger image for each face: Scryfall serves {@code large} next to the {@code normal} file. */
    static List<String> imageUrls(Card card) {
        var urls = new ArrayList<String>();
        if (card.getFacesJson() != null) {
            JSONArray array = new JSONArray(card.getFacesJson());
            for (int i = 0; i < array.length(); i++) {
                var images = array.getJSONObject(i).optJSONObject("image_uris");
                if (images != null && images.optString("normal", null) != null) urls.add(images.getString("normal"));
            }
        }
        if (urls.size() < 2) { urls.clear(); urls.add(card.getImageUrl()); }
        return urls;
    }

    private CardLightbox(Window owner, Card card) {
        super(owner, card.getName(), ModalityType.APPLICATION_MODAL);
        faces = imageUrls(card);
        for (int i = 0; i < faces.size(); i++) pictures.add(null);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        view.setPreferredSize(new Dimension(520, 740));
        view.setFocusable(true);
        view.setBackground(new Color(18, 18, 22));
        add(view, BorderLayout.CENTER);
        if (faces.size() > 1) {
            JButton flip = new JButton("Flip (F)");
            flip.setFocusable(false);
            flip.addActionListener(e -> flip());
            JPanel bar = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4));
            bar.add(flip);
            add(bar, BorderLayout.SOUTH);
        }
        pack();
        setLocationRelativeTo(owner);
        bind();
        for (int i = 0; i < faces.size(); i++) load(i, faces.get(i));
        SwingUtilities.invokeLater(view::requestFocusInWindow);
    }

    private void load(int index, String url) {
        var worker = new SwingWorker<BufferedImage, Void>() {
            @Override protected BufferedImage doInBackground() throws Exception {
                try { return CardImageLoader.read(url.replace("/normal/", "/large/")); }
                catch (java.io.IOException large) { return CardImageLoader.read(url); }
            }
            @Override protected void done() {
                if (isCancelled() || !isDisplayable()) return;
                try { pictures.set(index, get()); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                catch (java.util.concurrent.ExecutionException e) { status = "Image unavailable"; }
                view.repaint();
            }
        };
        addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { worker.cancel(true); } });
        TaskCoordinator.execute(worker);
    }

    private void bind() {
        view.addMouseWheelListener(e -> zoomBy(e.getWheelRotation() < 0 ? 1.15 : 1 / 1.15, e.getPoint()));
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { dragFrom = e.getPoint(); }
            @Override public void mouseDragged(MouseEvent e) {
                if (dragFrom == null || zoom <= 1) return;
                panX += e.getX() - dragFrom.x; panY += e.getY() - dragFrom.y; dragFrom = e.getPoint();
                clampPan(); view.repaint();
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) { zoom = zoom > 1 ? 1 : 2; panX = panY = 0; view.repaint(); }
            }
        };
        view.addMouseListener(mouse);
        view.addMouseMotionListener(mouse);
        key(KeyEvent.VK_EQUALS, () -> zoomBy(1.25, center())); key(KeyEvent.VK_PLUS, () -> zoomBy(1.25, center()));
        key(KeyEvent.VK_ADD, () -> zoomBy(1.25, center()));
        key(KeyEvent.VK_MINUS, () -> zoomBy(0.8, center())); key(KeyEvent.VK_SUBTRACT, () -> zoomBy(0.8, center()));
        key(KeyEvent.VK_0, () -> { zoom = 1; panX = panY = 0; view.repaint(); });
        key(KeyEvent.VK_F, this::flip);
    }

    private void key(int code, Runnable action) {
        String name = "lightbox-" + code;
        view.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(code, 0), name);
        view.getActionMap().put(name, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { action.run(); } });
    }

    private Point center() { return new Point(view.getWidth() / 2, view.getHeight() / 2); }

    private void flip() {
        if (faces.size() < 2) return;
        face = (face + 1) % faces.size();
        zoom = 1; panX = panY = 0; view.repaint();
    }

    /** Zooms about the pointer so the spot under it stays put. */
    private void zoomBy(double factor, Point at) {
        double next = Math.max(1, Math.min(6, zoom * factor));
        if (next == zoom) return;
        double ratio = next / zoom;
        double cx = view.getWidth() / 2.0, cy = view.getHeight() / 2.0;
        panX = (panX - (at.x - cx)) * ratio + (at.x - cx);
        panY = (panY - (at.y - cy)) * ratio + (at.y - cy);
        zoom = next;
        if (zoom == 1) panX = panY = 0;
        clampPan(); view.repaint();
    }

    private void clampPan() {
        var picture = pictures.get(face);
        if (picture == null) return;
        double[] size = drawnSize(picture);
        double limitX = Math.max(0, (size[0] - view.getWidth()) / 2), limitY = Math.max(0, (size[1] - view.getHeight()) / 2);
        panX = Math.max(-limitX, Math.min(limitX, panX)); panY = Math.max(-limitY, Math.min(limitY, panY));
    }

    private double[] drawnSize(BufferedImage picture) {
        double fit = Math.min(view.getWidth() / (double) picture.getWidth(), view.getHeight() / (double) picture.getHeight());
        return new double[]{picture.getWidth() * fit * zoom, picture.getHeight() * fit * zoom};
    }

    private void paintPicture(Graphics2D g) {
        try {
            g.setColor(view.getBackground());
            g.fillRect(0, 0, view.getWidth(), view.getHeight());
            var picture = pictures.get(face);
            if (picture == null) {
                g.setColor(Color.LIGHT_GRAY);
                g.drawString(status, 16, 24);
                return;
            }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double[] size = drawnSize(picture);
            double x = (view.getWidth() - size[0]) / 2 + panX, y = (view.getHeight() - size[1]) / 2 + panY;
            g.clip(new RoundRectangle2D.Double(x, y, size[0], size[1], size[0] * 0.05, size[0] * 0.05));
            g.drawImage(picture, (int) x, (int) y, (int) size[0], (int) size[1], null);
        } finally { g.dispose(); }
    }
}
