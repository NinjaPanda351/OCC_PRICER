package com.cardpricer.gui.dialog;

import com.cardpricer.model.Card;
import com.cardpricer.catalog.CardImageLoader;
import com.formdev.flatlaf.util.UIScale;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/**
 * Paints search results as a striped list or as image tiles. One component serves every layout so the
 * selection, keyboard movement and paging stay identical whichever way the person prefers to browse.
 */
final class CardResultsView extends JComponent implements Scrollable {

    /** How results are arranged. {@code imageWidth} is in unscaled pixels. */
    enum Layout {
        LIST("List", 44, true), TILES("Tiles", 180, false), LARGE("Large tiles", 260, false), GALLERY("Gallery", 120, true);
        final String label;
        final int imageWidth;
        final boolean showsPreview;
        Layout(String label, int imageWidth, boolean showsPreview) {
            this.label = label; this.imageWidth = imageWidth; this.showsPreview = showsPreview;
        }
        @Override public String toString() { return label; }
    }

    interface Listener {
        void selectionChanged(Card card);
        void hovered(Card card);
        void activated(Card card);
        void nextPage();
    }

    private static final double CARD_RATIO = 1.396;

    private List<Card> cards = List.of();
    private Layout layout = Layout.LIST;
    private int selected = -1, hover = -1;
    private Listener listener;
    private String condition = "NM";
    private final com.cardpricer.pricing.ConditionPricing conditions =
            com.cardpricer.pricing.ConditionPricing.standard(new com.cardpricer.pricing.PricingService());

    CardResultsView() {
        setFocusable(true);
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) { e.consume(); if (listener != null) listener.nextPage(); return; }
                requestFocusInWindow();
                int index = indexAt(e.getPoint());
                if (index >= 0 && SwingUtilities.isLeftMouseButton(e)) {
                    select(index);
                    if (e.getClickCount() == 2 && listener != null) listener.activated(cards.get(index));
                }
            }
            @Override public void mouseMoved(MouseEvent e) { hoverAt(indexAt(e.getPoint())); }
            @Override public void mouseExited(MouseEvent e) { hoverAt(-1); }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addComponentListener(new ComponentAdapter() { @Override public void componentResized(ComponentEvent e) { revalidate(); } });
        bind("LEFT", () -> step(0, -1)); bind("RIGHT", () -> step(0, 1));
        bind("UP", () -> step(-1, 0)); bind("DOWN", () -> step(1, 0));
        bind("HOME", () -> select(0)); bind("END", () -> select(cards.size() - 1));
        bind("ENTER", () -> { if (selected >= 0 && listener != null) listener.activated(cards.get(selected)); });
    }

    private void bind(String key, Runnable action) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { action.run(); } });
    }

    void setListener(Listener listener) { this.listener = listener; }

    void setCards(List<Card> cards) {
        this.cards = List.copyOf(cards);
        selected = this.cards.isEmpty() ? -1 : 0;
        hover = -1;
        Thumbnails.retryFailed();
        revalidate(); repaint();
        scrollRectToVisible(new Rectangle(0, 0, 1, 1));
        fireSelection();
    }

    void setLayoutMode(Layout layout) {
        if (this.layout == layout) return;
        this.layout = layout;
        revalidate(); repaint();
        if (selected >= 0) SwingUtilities.invokeLater(() -> scrollTo(selected));
    }

    Layout layoutMode() { return layout; }
    Card selectedCard() { return selected >= 0 && selected < cards.size() ? cards.get(selected) : null; }
    boolean hasCards() { return !cards.isEmpty(); }

    // ── Geometry ──────────────────────────────────────────────────────────────

    private int availableWidth() { return getParent() instanceof JViewport viewport ? viewport.getWidth() : getWidth(); }
    private int imageWidth() { return UIScale.scale(layout.imageWidth); }
    private int imageHeight() { return (int) Math.round(imageWidth() * CARD_RATIO); }
    private int captionHeight() { return getFontMetrics(getFont()).getHeight() * (layout == Layout.GALLERY ? 1 : 3) + UIScale.scale(10); }

    private int cellWidth() {
        return layout == Layout.LIST ? Math.max(UIScale.scale(300), availableWidth()) : imageWidth() + UIScale.scale(20);
    }
    private int cellHeight() {
        return layout == Layout.LIST ? imageHeight() + UIScale.scale(12) : imageHeight() + captionHeight() + UIScale.scale(16);
    }
    private int columns() { return layout == Layout.LIST ? 1 : Math.max(1, availableWidth() / cellWidth()); }
    private int originX() { return layout == Layout.LIST ? 0 : Math.max(0, (availableWidth() - columns() * cellWidth()) / 2); }

    private Rectangle cell(int index) {
        int columns = columns();
        return new Rectangle(originX() + index % columns * cellWidth(), index / columns * cellHeight(), cellWidth(), cellHeight());
    }

    private int indexAt(Point point) {
        if (cards.isEmpty()) return -1;
        int x = point.x - originX();
        if (x < 0 || point.y < 0) return -1;
        int column = x / cellWidth();
        if (column >= columns()) return -1;
        int index = point.y / cellHeight() * columns() + column;
        return index < cards.size() ? index : -1;
    }

    @Override public Dimension getPreferredSize() {
        int rows = (cards.size() + columns() - 1) / columns();
        return new Dimension(cellWidth() * columns(), Math.max(rows * cellHeight(), 1));
    }

    // ── Selection ─────────────────────────────────────────────────────────────

    private void select(int index) {
        if (cards.isEmpty()) return;
        index = Math.max(0, Math.min(cards.size() - 1, index));
        if (index == selected) { scrollTo(index); return; }
        selected = index;
        scrollTo(index); repaint(); fireSelection();
    }

    private void step(int rows, int columns) {
        if (cards.isEmpty()) return;
        int from = Math.max(selected, 0), cols = columns(), next;
        if (columns != 0) next = layout == Layout.LIST ? from : from + columns;
        else {
            next = from + rows * cols;
            if (next >= cards.size() && rows > 0 && from / cols < (cards.size() - 1) / cols) next = cards.size() - 1;
        }
        select(next);
    }

    private void scrollTo(int index) { if (index >= 0) scrollRectToVisible(cell(index)); }
    private void fireSelection() { if (listener != null) listener.selectionChanged(selectedCard()); }
    private void hoverAt(int index) {
        if (index == hover) return;
        hover = index; repaint();
        if (listener != null) listener.hovered(index >= 0 ? cards.get(index) : null);
    }

    // ── Painting ──────────────────────────────────────────────────────────────

    private static Color blend(Color a, Color b, float amount) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * amount), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * amount),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * amount));
    }
    private static Color color(String key, Color fallback) { Color c = UIManager.getColor(key); return c != null ? c : fallback; }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Color background = color("List.background", getBackground()), foreground = color("List.foreground", getForeground());
            g.setColor(background); g.fillRect(0, 0, getWidth(), getHeight());
            if (cards.isEmpty()) return;
            Rectangle clip = g.getClipBounds() != null ? g.getClipBounds() : new Rectangle(getSize());
            int columns = columns(), height = cellHeight();
            int firstRow = Math.max(0, clip.y / height), lastRow = Math.min((cards.size() - 1) / columns, (clip.y + clip.height) / height);
            // Registered before any load starts, so a fast download thread never mistakes a new card for a scrolled-past one.
            Rectangle shown = getVisibleRect().isEmpty() ? clip : getVisibleRect().union(clip);
            int from = Math.max(0, shown.y / height) * columns;
            int ahead = Math.min(cards.size(), ((shown.y + shown.height * 2) / height + 1) * columns);
            Set<String> wanted = ConcurrentHashMap.newKeySet();
            for (int index = from; index < ahead; index++)
                if (cards.get(index).getImageUrl() != null) wanted.add(cards.get(index).getImageUrl());
            Thumbnails.visible(this, wanted);
            for (int row = firstRow; row <= lastRow; row++) {
                if (layout == Layout.LIST) {
                    // Alternating rows keep long lists readable.
                    g.setColor(row % 2 == 0 ? background : blend(background, foreground, 0.07f));
                    g.fillRect(0, row * height, getWidth(), height);
                }
                for (int column = 0; column < columns; column++) {
                    int index = row * columns + column;
                    if (index >= cards.size()) break;
                    paintCell(g, index, cell(index), background, foreground);
                }
            }
            // Fetch the next screenful early so scrolling down finds it ready.
            for (int index = (lastRow + 1) * columns; index < ahead; index++)
                if (cards.get(index).getImageUrl() != null) Thumbnails.get(this, cards.get(index).getImageUrl(), imageWidth());
        } finally { g.dispose(); }
    }

    private void paintCell(Graphics2D g, int index, Rectangle area, Color background, Color foreground) {
        Card card = cards.get(index);
        boolean isSelected = index == selected, isHover = index == hover;
        Color textColor = foreground, muted = blend(foreground, background, 0.35f);
        if (layout != Layout.LIST) {
            Rectangle inner = new Rectangle(area.x + 4, area.y + 4, area.width - 8, area.height - 8);
            if (isSelected) { g.setColor(color("List.selectionBackground", new Color(0x2F5FA8))); g.fill(new RoundRectangle2D.Float(inner.x, inner.y, inner.width, inner.height, 14, 14)); textColor = color("List.selectionForeground", Color.WHITE); muted = textColor; }
            else if (isHover) { g.setColor(blend(background, foreground, 0.10f)); g.fill(new RoundRectangle2D.Float(inner.x, inner.y, inner.width, inner.height, 14, 14)); }
        } else if (isSelected) {
            g.setColor(color("List.selectionBackground", new Color(0x2F5FA8))); g.fillRect(area.x, area.y, area.width, area.height);
            textColor = color("List.selectionForeground", Color.WHITE); muted = textColor;
        } else if (isHover) {
            g.setColor(blend(background, foreground, 0.10f)); g.fillRect(area.x, area.y, area.width, area.height);
        }
        int imageWidth = imageWidth(), imageHeight = imageHeight();
        int imageX = layout == Layout.LIST ? area.x + UIScale.scale(12) : area.x + (area.width - imageWidth) / 2;
        int imageY = area.y + (layout == Layout.LIST ? UIScale.scale(6) : UIScale.scale(10));
        paintImage(g, card, imageX, imageY, imageWidth, imageHeight, background, foreground);

        FontMetrics plain = g.getFontMetrics(getFont()), bold = g.getFontMetrics(getFont().deriveFont(Font.BOLD));
        if (layout == Layout.LIST) {
            int x = imageX + imageWidth + UIScale.scale(14), width = area.x + area.width - x - UIScale.scale(12);
            int lineHeight = plain.getHeight(), y = area.y + (area.height - lineHeight * 3) / 2 + plain.getAscent();
            drawText(g, name(card), getFont().deriveFont(Font.BOLD, getFont().getSize2D() + 1f), textColor, x, y, width);
            drawText(g, detail(card), getFont(), muted, x, y + lineHeight, width);
            drawText(g, priceText(card), getFont(), textColor, x, y + lineHeight * 2, width);
        } else {
            int x = area.x + UIScale.scale(10), width = area.width - UIScale.scale(20), y = imageY + imageHeight + UIScale.scale(6) + plain.getAscent();
            drawCentered(g, name(card), getFont().deriveFont(Font.BOLD), textColor, area.x + area.width / 2, y, width);
            if (layout != Layout.GALLERY) {
                drawCentered(g, detail(card), getFont(), muted, area.x + area.width / 2, y + plain.getHeight(), width);
                drawCentered(g, fit(priceText(card), plain, width, true), getFont(), textColor, area.x + area.width / 2, y + plain.getHeight() * 2, width);
            }
        }
    }

    private void paintImage(Graphics2D g, Card card, int x, int y, int w, int h, Color background, Color foreground) {
        String url = card.getImageUrl();
        BufferedImage image = url == null ? null : Thumbnails.get(this, url, w);
        Shape shape = new RoundRectangle2D.Float(x, y, w, h, w * 0.06f, w * 0.06f);
        if (image == null) {
            g.setColor(blend(background, foreground, 0.12f)); g.fill(shape);
            g.setColor(blend(background, foreground, 0.45f));
            String text = url == null ? "No image" : "…";
            FontMetrics metrics = g.getFontMetrics();
            if (metrics.stringWidth(text) < w) g.drawString(text, x + (w - metrics.stringWidth(text)) / 2, y + h / 2);
            return;
        }
        Shape old = g.getClip();
        g.clip(shape);
        g.drawImage(image, x, y, w, Math.min(h, image.getHeight() * w / image.getWidth()), null);
        g.setClip(old);
    }

    private void drawText(Graphics2D g, String text, Font font, Color color, int x, int y, int width) {
        g.setFont(font); g.setColor(color); g.drawString(fit(text, g.getFontMetrics(), width), x, y);
    }
    private void drawCentered(Graphics2D g, String text, Font font, Color color, int center, int y, int width) {
        g.setFont(font); g.setColor(color);
        String fitted = fit(text, g.getFontMetrics(), width);
        g.drawString(fitted, center - g.getFontMetrics().stringWidth(fitted) / 2, y);
    }
    private static String fit(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width) return text;
        int end = text.length();
        while (end > 1 && metrics.stringWidth(text.substring(0, end) + "…") > width) end--;
        return text.substring(0, end).stripTrailing() + "…";
    }

    // ── Text ──────────────────────────────────────────────────────────────────

    static String name(Card card) { return card.getName(); }

    static String detail(Card card) {
        var text = new StringBuilder("[").append(card.getSetCode()).append(' ')
                .append(com.cardpricer.util.CollectorNumberCodes.forEntry(card.getSetCode(), card.getCollectorNumber())).append(']');
        if (card.getRarity() != null && !card.getRarity().isEmpty())
            text.append(" · ").append(card.getRarity().substring(0, 1).toUpperCase()).append(card.getRarity().substring(1));
        if (card.getFrameEffectDisplay() != null) text.append(" · ").append(card.getFrameEffectDisplay());
        if (card.isReserved()) text.append(" · RL");
        return text.toString();
    }

    private static String fit(String full, FontMetrics metrics, int width, boolean shorten) {
        return !shorten || metrics.stringWidth(full) <= width ? full
                : full.replace("  |  ", " ").replace("Foil ", "F ").replace("Etched ", "E ");
    }

    /** Shows every card's prices in this condition. */
    void setCondition(String next) { condition = next; repaint(); }

    String priceText(Card card) { return prices(card, condition, conditions); }

    /** NM is the listed market price; a worn condition is priced as a trade line would be. */
    static String prices(Card card, String condition, com.cardpricer.pricing.ConditionPricing conditions) {
        if ("NM".equals(condition)) return prices(card);
        var text = new StringBuilder();
        boolean flagged = false;
        for (String finish : new String[]{"", "F", "E"}) {
            if (!com.cardpricer.catalog.CardSearchService.hasPrice(card, finish)) continue;
            var market = switch (finish) {
                case "F" -> card.getFoilPriceAsBigDecimal();
                case "E" -> card.getEtchedPriceAsBigDecimal();
                default -> card.getPriceAsBigDecimal();
            };
            if (!text.isEmpty()) text.append("  |  ");
            text.append(switch (finish) { case "F" -> "Foil "; case "E" -> "Etched "; default -> ""; });
            if (com.cardpricer.util.SecretLair.needsLookUp(card, finish)) { text.append("look up"); continue; }
            var quote = conditions.quote(card, finish, condition, market);
            flagged |= quote.flagged();
            text.append(String.format(java.util.Locale.ROOT, "$%.2f", quote.value()));
        }
        return text.isEmpty() ? "No price" : condition + " " + text + (flagged ? " \u26A0" : "");
    }

    static String prices(Card card) {
        var text = new StringBuilder();
        if (card.hasNormalPrice()) text.append("$").append(card.getPrice());
        if (card.hasFoilPrice()) text.append(text.isEmpty() ? "" : "  |  ").append("Foil $").append(card.getFoilPrice());
        if (card.hasEtchedPrice()) text.append(text.isEmpty() ? "" : "  |  ").append("Etched $").append(card.getEtchedPrice());
        return text.isEmpty() ? "No price" : text.toString();
    }

    @Override public String getToolTipText(MouseEvent event) {
        int index = indexAt(event.getPoint());
        return index < 0 ? null : name(cards.get(index)) + "  " + detail(cards.get(index)) + "  ·  " + priceText(cards.get(index));
    }

    // ── Scrollable ────────────────────────────────────────────────────────────

    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(640, 480); }
    @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return Math.max(24, cellHeight() / 4); }
    @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return Math.max(cellHeight(), visible.height - cellHeight() / 2); }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return getParent() instanceof JViewport viewport && getPreferredSize().height < viewport.getHeight(); }

    // ── Image cache ───────────────────────────────────────────────────────────

    /**
     * Downloads and scales card images off the event thread. Only cards on or just below the screen at the most
     * recent paint are fetched, so a fast scroll does not queue every tile it passed. Narrow images come from the
     * provider's small file; wide ones show it first and swap in the sharp file when it arrives.
     */
    static final class Thumbnails {
        private static final int LIMIT = 220;
        private static final Map<String, BufferedImage> cache = Collections.synchronizedMap(new LinkedHashMap<>(LIMIT + 1, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest) { return size() > LIMIT; }
        });
        private static final Set<String> pending = ConcurrentHashMap.newKeySet();
        private static final Set<String> failed = ConcurrentHashMap.newKeySet();
        private static final Map<JComponent, Set<String>> visible = Collections.synchronizedMap(new WeakHashMap<>());
        private static final int SMALL_WIDTH = 146, THREADS = 12;
        private static final ExecutorService pool = pool();
        private Thumbnails() {}

        private static ExecutorService pool() {
            var pool = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS, new LinkedBlockingDeque<>(), runnable -> {
                Thread thread = new Thread(runnable, "card-thumbnails");
                thread.setDaemon(true);
                return thread;
            });
            pool.allowCoreThreadTimeOut(true);
            return pool;
        }

        static void visible(JComponent owner, Set<String> urls) { visible.put(owner, urls); }
        static void retryFailed() { failed.clear(); }
        private static boolean wanted(JComponent owner, String url) {
            Set<String> urls = visible.get(owner);
            return urls == null || urls.contains(url);
        }

        /** Returns the best image ready now (possibly a small stand-in, or null) and repaints {@code owner} when a better one is. */
        static BufferedImage get(JComponent owner, String url, int width) {
            String key = url + "@" + width;
            BufferedImage ready = cache.get(key);
            if (ready != null) return ready;
            BufferedImage standIn = width > SMALL_WIDTH ? get(owner, url, SMALL_WIDTH) : null;
            if (failed.contains(key) || !pending.add(key)) return standIn;
            pool.execute(() -> {
                boolean skipped = false;
                try {
                    if (skipped = !wanted(owner, url)) return;
                    BufferedImage source = CardImageLoader.read(width <= SMALL_WIDTH ? url.replace("/normal/", "/small/") : url);
                    cache.put(key, scale(source, width));
                    SwingUtilities.invokeLater(owner::repaint);
                } catch (Exception failure) {
                    failed.add(key);
                } finally {
                    pending.remove(key);
                    // Scrolled back into view while this was being skipped: ask again.
                    if (skipped && wanted(owner, url)) SwingUtilities.invokeLater(owner::repaint);
                }
            });
            return standIn;
        }

        private static BufferedImage scale(BufferedImage source, int width) {
            int height = Math.max(1, source.getHeight() * width / source.getWidth());
            BufferedImage current = source;
            // Halving first keeps small thumbnails sharp instead of aliased.
            while (current.getWidth() / 2 >= width) {
                BufferedImage half = new BufferedImage(current.getWidth() / 2, current.getHeight() / 2, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = half.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(current, 0, 0, half.getWidth(), half.getHeight(), null); g.dispose(); current = half;
            }
            BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = result.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(current, 0, 0, width, height, null); g.dispose();
            return result;
        }
    }
}
