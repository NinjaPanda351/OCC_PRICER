package com.cardpricer.gui.dialog;

import com.cardpricer.model.Card;
import com.cardpricer.service.CardSearchService;
import com.cardpricer.service.ScryfallApiService;
import com.cardpricer.service.ScryfallCatalogService;
import com.cardpricer.util.VintageUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.prefs.Preferences;

/**
 * Full-screen modal search for Magic cards by name when the collector number is unknown.
 * Results come from the local catalog first, with Scryfall as a fallback, and can be browsed as a striped
 * list or as image tiles. Middle-click (or Next page) moves to the next page of printings.
 *
 * <p>Besides plain names, the query accepts a set before or after a partial name, so
 * {@code 3ed light bo} finds Lightning Bolt in Revised Edition.
 */
public class CardSearchDialog extends JDialog {
    private static final int PAGE_SIZE = 60;
    private static final String LAYOUT_KEY = "cardSearchLayout";

    private final CardSearchPresenter presenter;
    private final Preferences preferences = Preferences.userNodeForPackage(CardSearchDialog.class);

    private JTextField searchField;
    /** What the results on screen are for; the box itself is emptied after Enter so the next search can be typed. */
    private String activeQuery = "", activeSet = "";
    private boolean settingSearchText;
    private JTextField setCodeField;
    private JComboBox<CardResultsView.Layout> layoutCombo;
    private JComboBox<String> finishCombo;
    private CardResultsView results;
    private PreviewPanel preview;
    private JButton selectButton, previousButton, nextButton;
    private JLabel statusLabel, pageLabel;

    private Card selectedCard;
    private String selectedFinish;

    private Timer searchTimer;
    /** Offsets of the pages already visited, so Previous returns exactly where the person was. */
    private final Deque<Integer> earlierPages = new ArrayDeque<>();
    private int pageOffset, pageCount, pageTotal;
    private boolean lastOnline;

    /**
     * Creates the dialog.
     *
     * @param owner      parent window used for sizing and modal blocking
     * @param apiService Scryfall service used to perform name searches
     */
    public CardSearchDialog(Window owner, ScryfallApiService apiService) {
        super(owner, "Search for Card", ModalityType.APPLICATION_MODAL);
        this.presenter = new CardSearchPresenter(apiService.interactiveSearch(ScryfallCatalogService.getInstance()));

        initializeUI();
        javax.swing.event.DocumentListener changed = new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { if (!settingSearchText) scheduleSearch(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { if (!settingSearchText) scheduleSearch(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { if (!settingSearchText) scheduleSearch(); }
        };
        searchField.getDocument().addDocumentListener(changed);
        setCodeField.getDocument().addDocumentListener(changed);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> changePage(true), KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_DOWN, KeyEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> changePage(false), KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_UP, KeyEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);
        // Down from the search box moves into the results without reaching for the mouse.
        searchField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "focusResults");
        searchField.getActionMap().put("focusResults", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { results.requestFocusInWindow(); }
        });

        fillScreen(owner);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) { searchField.requestFocusInWindow(); }
        });
    }

    private void fillScreen(Window owner) {
        GraphicsConfiguration screen = owner != null && owner.getGraphicsConfiguration() != null ? owner.getGraphicsConfiguration()
                : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle bounds = screen.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        setBounds(bounds.x + insets.left, bounds.y + insets.top, bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom);
    }

    private void initializeUI() {
        JPanel mainPanel = new JPanel(new BorderLayout(10, 10));
        mainPanel.setBorder(new EmptyBorder(15, 15, 15, 15));
        mainPanel.add(createSearchPanel(), BorderLayout.NORTH);
        mainPanel.add(createResultsPanel(), BorderLayout.CENTER);
        mainPanel.add(createActionPanel(), BorderLayout.SOUTH);
        setContentPane(mainPanel);
    }

    private JPanel createSearchPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 6));
        JLabel titleLabel = new JLabel("Search by Card Name");
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 18f));
        panel.add(titleLabel, BorderLayout.NORTH);

        JPanel inputPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(2, 0, 2, 8);
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 5; gbc.fill = GridBagConstraints.HORIZONTAL;
        JLabel hint = new JLabel("Type a card name, a set and collector code, or a set with part of a name, such as \"3ed light bo\".");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        inputPanel.add(hint, gbc);

        gbc.gridy = 1; gbc.gridwidth = 1; gbc.weightx = 1.0;
        searchField = new JTextField();
        searchField.setFont(searchField.getFont().deriveFont(16f));
        searchField.putClientProperty("JTextField.placeholderText", "Card name…");
        searchField.addActionListener(e -> searchAndClear());
        inputPanel.add(searchField, gbc);

        gbc.gridx = 1; gbc.weightx = 0; gbc.fill = GridBagConstraints.NONE;
        inputPanel.add(new JLabel("Set (optional):"), gbc);

        gbc.gridx = 2;
        setCodeField = new JTextField(12);
        setCodeField.setToolTipText("Enter set code or name — e.g. \"lea\", \"alpha\", \"arabian\"");
        setCodeField.addActionListener(e -> performSearch(false));
        setCodeField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) {
                String text = setCodeField.getText().trim();
                if (!text.isEmpty()) {
                    String resolved = VintageUtil.resolveSetAlias(text);
                    if (!resolved.equalsIgnoreCase(text)) setCodeField.setText(resolved.toUpperCase());
                }
            }
        });
        inputPanel.add(setCodeField, gbc);

        gbc.gridx = 3;
        inputPanel.add(new JLabel("View:"), gbc);

        gbc.gridx = 4; gbc.insets = new Insets(2, 0, 2, 0);
        layoutCombo = new JComboBox<>(CardResultsView.Layout.values());
        layoutCombo.setSelectedItem(savedLayout());
        layoutCombo.setToolTipText("List shows a large preview; tiles fill the screen with card images");
        layoutCombo.addActionListener(e -> applyLayout());
        inputPanel.add(layoutCombo, gbc);

        panel.add(inputPanel, BorderLayout.CENTER);
        return panel;
    }

    private CardResultsView.Layout savedLayout() {
        try { return CardResultsView.Layout.valueOf(preferences.get(LAYOUT_KEY, CardResultsView.Layout.TILES.name())); }
        catch (IllegalArgumentException unknown) { return CardResultsView.Layout.TILES; }
    }

    private void applyLayout() {
        var layout = (CardResultsView.Layout) layoutCombo.getSelectedItem();
        if (layout == null) return;
        preferences.put(LAYOUT_KEY, layout.name());
        results.setLayoutMode(layout);
        preview.setVisible(layout.showsPreview);
    }

    private JPanel createResultsPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 6));
        results = new CardResultsView();
        results.setLayoutMode(savedLayout());
        results.setListener(new CardResultsView.Listener() {
            @Override public void selectionChanged(Card card) {
                selectButton.setEnabled(card != null);
                preview.show(card);
            }
            @Override public void hovered(Card card) { preview.show(card != null ? card : results.selectedCard()); }
            @Override public void activated(Card card) { selectAndClose(); }
            @Override public void nextPage() { changePage(true); }
        });
        JScrollPane scroll = new JScrollPane(results);
        scroll.setBorder(BorderFactory.createTitledBorder("Search Results"));
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        panel.add(scroll, BorderLayout.CENTER);

        preview = new PreviewPanel();
        preview.setVisible(results.layoutMode().showsPreview);
        panel.add(preview, BorderLayout.EAST);

        JPanel footer = new JPanel(new BorderLayout(10, 0));
        statusLabel = new JLabel("Enter a card name to search...");
        statusLabel.setBorder(new EmptyBorder(2, 5, 2, 5));
        footer.add(statusLabel, BorderLayout.CENTER);
        JPanel pager = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        previousButton = new JButton("◀ Previous");
        previousButton.setToolTipText("Previous page of printings (Ctrl+Page Up)");
        previousButton.addActionListener(e -> changePage(false));
        nextButton = new JButton("Next page ▶");
        nextButton.setToolTipText("Next page of printings — also middle-click or Ctrl+Page Down");
        nextButton.addActionListener(e -> changePage(true));
        pageLabel = new JLabel(" ");
        pager.add(previousButton); pager.add(pageLabel); pager.add(nextButton);
        footer.add(pager, BorderLayout.EAST);
        panel.add(footer, BorderLayout.SOUTH);
        updatePager();
        return panel;
    }

    private JPanel createActionPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 0));
        JPanel finishPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        finishPanel.add(new JLabel("Finish:"));
        finishCombo = new JComboBox<>(new String[]{"Normal", "Foil", "Etched", "Surge Foil"});
        finishPanel.add(finishCombo);
        finishCombo.addActionListener(e -> preview.syncFinish());
        preview.syncFinish();
        panel.add(finishPanel, BorderLayout.WEST);

        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        selectButton = new JButton("Select Card");
        selectButton.putClientProperty("JButton.buttonType", "roundRect");
        selectButton.setEnabled(false);
        selectButton.addActionListener(e -> selectAndClose());

        JButton cancelButton = new JButton("Cancel");
        cancelButton.putClientProperty("JButton.buttonType", "roundRect");
        cancelButton.addActionListener(e -> dispose());

        JButton online = new JButton("Search online");
        online.setToolTipText("Search Scryfall for more printings or cards missing from the downloaded catalog");
        online.addActionListener(e -> performSearch(true));
        buttonPanel.add(online);
        buttonPanel.add(selectButton);
        buttonPanel.add(cancelButton);
        panel.add(buttonPanel, BorderLayout.EAST);
        return panel;
    }

    public void setInitialSearch(String text) {
        searchField.setText(text == null ? "" : text);
        if (!searchField.getText().isBlank()) scheduleSearch();
    }

    private void scheduleSearch() {
        presenter.cancel();
        selectButton.setEnabled(false);
        earlierPages.clear();
        pageOffset = 0;
        if (searchTimer == null) {
            searchTimer = new Timer(CardSearchService.TYPING_DELAY_MS, e -> performSearch(false));
            searchTimer.setRepeats(false);
        }
        searchTimer.stop();
        if (searchField.getText().trim().length() < 2) {
            results.setCards(java.util.List.of());
            pageCount = pageTotal = 0; updatePager();
            statusLabel.setText("Enter at least 2 characters to search...");
            return;
        }
        statusLabel.setText("Searching...");
        searchTimer.setInitialDelay(CardSearchService.advanced(searchField.getText()) ? 400 : CardSearchService.TYPING_DELAY_MS);
        searchTimer.restart();
    }

    @Override public void dispose() {
        presenter.close();
        if (searchTimer != null) searchTimer.stop();
        super.dispose();
    }

    private void performSearch(boolean online) {
        if (searchTimer != null) searchTimer.stop();
        String typed = searchField.getText().trim();
        if (!typed.isEmpty() || activeQuery.isEmpty()) activeQuery = typed;
        activeSet = setCodeField.getText();
        earlierPages.clear();
        pageOffset = 0;
        loadPage(online);
    }

    /** Enter: search now, keep the results on screen, and empty the box for the next card. */
    private void searchAndClear() {
        if (searchField.getText().trim().length() < 2) return;
        performSearch(false);
        setSearchText("");
    }

    private void setSearchText(String text) {
        settingSearchText = true;
        try { searchField.setText(text); }
        finally { settingSearchText = false; }
    }

    private void changePage(boolean forward) {
        if (forward) {
            if (pageOffset + pageCount >= pageTotal || pageCount == 0) return;
            earlierPages.push(pageOffset);
            pageOffset += pageCount;
        } else {
            if (earlierPages.isEmpty()) return;
            pageOffset = earlierPages.pop();
        }
        loadPage(lastOnline);
    }

    private void loadPage(boolean online) {
        String query = activeQuery;
        if (query.length() < 2) { scheduleSearch(); return; }
        selectButton.setEnabled(false);
        previousButton.setEnabled(false); nextButton.setEnabled(false);
        statusLabel.setText(online || CardSearchService.advanced(query) ? "Searching Scryfall..." : "Searching cards...");
        final int offset = pageOffset;
        presenter.search(query, activeSet, online, offset, PAGE_SIZE, result -> {
            if (!isDisplayable()) return;
            var cards = result.cards().stream().map(card -> card.toCard()).toList();
            lastOnline = result.online();
            pageCount = cards.size(); pageTotal = result.total();
            results.setCards(cards);
            selectButton.setEnabled(results.hasCards());
            updatePager();
            String source = result.online() ? "Scryfall" : "Downloaded catalog";
            statusLabel.setText(cards.isEmpty() ? "No cards found matching \"" + query + "\""
                    : source + " · printings " + (offset + 1) + "–" + (offset + cards.size()) + " of " + result.total()
                    + (offset + cards.size() < result.total() ? " · middle-click for the next page" : ""));
            if (result.suggestedFinish() != null) finishCombo.setSelectedItem(switch (result.suggestedFinish()) {
                case "F" -> "Foil"; case "E" -> "Etched"; case "S" -> "Surge Foil"; default -> "Normal";
            });
            if (cards.isEmpty()) {
                preview.show(null);
                if (searchField.getText().isEmpty()) setSearchText(query); // nothing found: keep the text to correct
            }
        }, failure -> {
            if (!isDisplayable()) return;
            results.setCards(java.util.List.of());
            pageCount = pageTotal = 0; updatePager();
            selectButton.setEnabled(false);
            statusLabel.setText("Search failed: " + failure.getMessage());
        });
    }

    private void updatePager() {
        previousButton.setEnabled(!earlierPages.isEmpty());
        nextButton.setEnabled(pageCount > 0 && pageOffset + pageCount < pageTotal);
        pageLabel.setText(pageTotal == 0 ? " " : "Page " + (earlierPages.size() + 1) + (pageOffset + pageCount < pageTotal ? "" : " (last)"));
    }

    private void selectAndClose() {
        Card selected = results.selectedCard();
        if (selected == null || !selectButton.isEnabled()) return;
        selectedCard = selected;
        String finish = (String) finishCombo.getSelectedItem();
        selectedFinish = "Foil".equals(finish) ? "F" : "Etched".equals(finish) ? "E" : "Surge Foil".equals(finish) ? "S" : "";
        dispose();
    }

    /** Returns the card chosen by the user, or {@code null} if the dialog was cancelled or closed. */
    public Card getSelectedCard() { return selectedCard; }

    /** The finish chosen: {@code ""} (Normal), {@code "F"}, {@code "E"} or {@code "S"}; {@code null} if no card was selected. */
    public String getSelectedFinish() { return selectedFinish; }

    /** Large image, details and finish buttons for the hovered or selected card. */
    private final class PreviewPanel extends JPanel {
        private static final int IMAGE_WIDTH = 300;
        private static final String[] FINISHES = {"Normal", "Foil", "Etched", "Surge Foil"};
        private Card card;
        private final JLabel details = new JLabel();
        private final JToggleButton[] finishButtons = new JToggleButton[FINISHES.length];
        private final ImageArea image = new ImageArea();

        PreviewPanel() {
            super(new BorderLayout(0, 8));
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder("Preview"), new EmptyBorder(4, 6, 6, 6)));
            setPreferredSize(new Dimension(com.formdev.flatlaf.util.UIScale.scale(IMAGE_WIDTH + 40), 0));
            add(image, BorderLayout.CENTER);

            JPanel south = new JPanel(new BorderLayout(0, 6));
            details.setVerticalAlignment(SwingConstants.TOP);
            south.add(details, BorderLayout.NORTH);
            JPanel finishPanel = new JPanel(new GridLayout(2, 2, 6, 6));
            finishPanel.setBorder(BorderFactory.createTitledBorder("Finish"));
            ButtonGroup group = new ButtonGroup();
            for (int i = 0; i < FINISHES.length; i++) {
                int index = i;
                finishButtons[i] = new JToggleButton(FINISHES[i]);
                finishButtons[i].setFocusable(false);
                finishButtons[i].addActionListener(e -> finishCombo.setSelectedIndex(index));
                group.add(finishButtons[i]);
                finishPanel.add(finishButtons[i]);
            }
            south.add(finishPanel, BorderLayout.CENTER);
            add(south, BorderLayout.SOUTH);
        }

        void show(Card next) {
            if (next == card) return;
            card = next;
            if (next == null) details.setText("");
            else details.setText("<html><b>" + escape(CardResultsView.name(next)) + "</b><br>" + escape(CardResultsView.detail(next))
                    + "<br>" + escape(CardResultsView.prices(next)) + "<br><br>" + evidenceHtml() + "</html>");
            for (int i = 0; i < FINISHES.length; i++) finishButtons[i].setText(label(i));
            image.repaint();
        }

        /** Each button shows what that finish is priced at, so the choice does not need a trip to the dropdown. */
        private String label(int index) {
            if (card == null) return FINISHES[index];
            boolean has = switch (index) { case 0 -> card.hasNormalPrice(); case 2 -> card.hasEtchedPrice(); default -> card.hasFoilPrice(); };
            String price = switch (index) { case 0 -> card.getPrice(); case 2 -> card.getEtchedPrice(); default -> card.getFoilPrice(); };
            return FINISHES[index] + (has ? "  $" + price : "  —");
        }

        private void syncFinish() {
            int index = finishCombo == null ? 0 : Math.max(0, finishCombo.getSelectedIndex());
            if (finishButtons[index] != null) finishButtons[index].setSelected(true);
            refreshEvidence();
        }

        private static final String[] CODES = {"", "F", "E", "S"};
        /** Where the price for the chosen finish comes from and how far to trust it. */
        private String evidenceHtml() {
            int index = finishCombo == null ? 0 : Math.max(0, finishCombo.getSelectedIndex());
            return "<div style='width:" + com.formdev.flatlaf.util.UIScale.scale(IMAGE_WIDTH) + "px'>"
                    + com.cardpricer.service.PriceEvidence.of(card, CODES[Math.min(index, CODES.length - 1)], false).html() + "</div>";
        }
        private void refreshEvidence() {
            if (card == null) return;
            details.setText("<html><b>" + escape(CardResultsView.name(card)) + "</b><br>" + escape(CardResultsView.detail(card))
                    + "<br>" + escape(CardResultsView.prices(card)) + "<br><br>" + evidenceHtml() + "</html>");
        }

        private final class ImageArea extends JComponent {
            ImageArea() {
                setToolTipText("Click to enlarge");
                addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e) && card != null && card.getImageUrl() != null)
                            CardLightbox.show(CardSearchDialog.this, card);
                    }
                    @Override public void mouseEntered(java.awt.event.MouseEvent e) {
                        setCursor(Cursor.getPredefinedCursor(card != null && card.getImageUrl() != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                    }
                });
            }
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    String url = card == null ? null : card.getImageUrl();
                    if (card == null) return;
                    int requested = com.formdev.flatlaf.util.UIScale.scale(IMAGE_WIDTH);
                    BufferedImage picture = url == null ? null : CardResultsView.Thumbnails.get(this, url, requested);
                    g.setColor(UIManager.getColor("Label.disabledForeground"));
                    if (picture == null) { g.drawString(url == null ? "No image available" : "Loading image…", 8, 20); return; }
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    // Fit inside the area, keeping the card's proportions, and centre it.
                    double scale = Math.min(1.0, Math.min(getWidth() / (double) picture.getWidth(), getHeight() / (double) picture.getHeight()));
                    int w = (int) (picture.getWidth() * scale), h = (int) (picture.getHeight() * scale);
                    int x = (getWidth() - w) / 2, y = 0;
                    g.clip(new java.awt.geom.RoundRectangle2D.Float(x, y, w, h, w * 0.06f, w * 0.06f));
                    g.drawImage(picture, x, y, w, h, null);
                } finally { g.dispose(); }
            }
        }

        private String escape(String text) { return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
    }
}
