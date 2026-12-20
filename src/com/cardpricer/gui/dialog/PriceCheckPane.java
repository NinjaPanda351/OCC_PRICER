package com.cardpricer.gui.dialog;

import com.cardpricer.model.Card;
import com.cardpricer.model.ParsedCode;
import com.cardpricer.service.BuyRateService;
import com.cardpricer.service.CardRepository;
import com.cardpricer.service.ScryfallApiService;
import com.cardpricer.util.AppTheme;
import com.cardpricer.util.CardCodeParser;
import org.json.JSONObject;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.function.BiPredicate;

/**
 * Contents of {@link PriceCheckDialog}. A card code shows the catalog price at once, then the live Scryfall price
 * replaces it when it arrives. Kept apart from the window so it can be tested headless.
 */
final class PriceCheckPane extends JPanel {

    private static final System.Logger LOG = System.getLogger(PriceCheckPane.class.getName());

    private enum Source { LIVE, CHECKING, FAILED, CATALOG }
    private record Found(Card card, boolean cached) {}

    private final CardRepository catalog;
    private final ScryfallApiService apiService;
    private final BuyRateService buyRateService;
    private final Executor liveExecutor;
    private final Runnable escape;

    private Card currentCard;
    BiPredicate<Card, String> onAddCallback;
    private final Timer debounceTimer = new Timer(500, e -> searchNow());
    private SwingWorker<?, ?> activeWorker;
    /** Bumped whenever the answer wanted changes; older lookups and live prices compare and drop out. */
    private volatile long generation;
    private String requestedText = "";
    private Source source = Source.LIVE;

    // UI components
    JTextField inputField;
    private JLabel nameLabel;
    private JLabel setInfoLabel;
    JLabel normalPriceLabel;
    JLabel foilPriceLabel;
    private JLabel etchedPriceLabel;
    JLabel creditOfferLabel;
    private JLabel checkOfferLabel;
    private JRadioButton normalRadio;
    JRadioButton foilRadio;
    private JRadioButton surgeRadio;
    private JRadioButton etchedRadio;
    JButton addButton;
    JLabel sourceLabel;
    private JLabel evidenceLabel;
    private JLabel conditionNoteLabel;
    private JButton imageButton;
    JComboBox<String> conditionCombo;
    private final com.cardpricer.service.ConditionPricing conditions =
            com.cardpricer.service.ConditionPricing.standard(new com.cardpricer.service.PricingService());
    JLabel statusLabel;

    PriceCheckPane(CardRepository catalog, ScryfallApiService api, BuyRateService rates,
                   BiPredicate<Card, String> onAddToTrade, Executor liveExecutor, Runnable escape) {
        this.catalog = catalog;
        this.apiService = api;
        this.buyRateService = rates;
        this.onAddCallback = onAddToTrade;
        this.liveExecutor = liveExecutor;
        this.escape = escape;
        debounceTimer.setRepeats(false);
        setBorder(new EmptyBorder(14, 14, 14, 14));
        buildUI();
    }

    /** Back to an empty form, for reopening. */
    void reset() {
        inputField.setText("");
        clearDisplay();
        setStatus(" ", AppTheme.SUCCESS);
    }

    /** Stops the timer and drops anything still in flight. */
    void close() {
        generation++;
        debounceTimer.stop();
        if (activeWorker != null) activeWorker.cancel(true);
    }

    // -----------------------------------------------------------------------
    // UI construction
    // -----------------------------------------------------------------------

    private void buildUI() {
        JPanel content = this;
        content.setLayout(new BorderLayout(10, 8));
        content.setBorder(new EmptyBorder(14, 14, 14, 14));

        // ── Input row ───────────────────────────────────────────────────────
        JPanel inputWrapper = new JPanel(new BorderLayout(4, 4));
        inputField = new JTextField(28);
        inputField.setFont(inputField.getFont().deriveFont(Font.PLAIN, 15f));
        inputField.setToolTipText("Enter set code (TDM 3) or card name");
        inputField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyReleased(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) escape.run();
            }
        });
        // Only real text changes start a lookup; arrow and modifier keys leave the shown card alone.
        inputField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { textChanged(); }
            @Override public void removeUpdate(DocumentEvent e) { textChanged(); }
            @Override public void changedUpdate(DocumentEvent e) { textChanged(); }
        });
        // Enter retries a lookup that found nothing.
        inputField.addActionListener(e -> {
            if (currentCard == null && (activeWorker == null || activeWorker.isDone())) searchNow();
        });
        JLabel hintLabel = new JLabel("Enter set code (TDM 3) or card name");
        hintLabel.setFont(hintLabel.getFont().deriveFont(11f));
        hintLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        inputWrapper.add(inputField, BorderLayout.CENTER);
        inputWrapper.add(hintLabel, BorderLayout.SOUTH);
        content.add(inputWrapper, BorderLayout.NORTH);

        // ── Card info panel ─────────────────────────────────────────────────
        JPanel infoPanel = new JPanel(new GridBagLayout());
        infoPanel.setBorder(AppTheme.sectionBorder("Card Info"));

        nameLabel        = new JLabel("\u2014");
        nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 13f));
        setInfoLabel     = new JLabel("\u2014");
        normalPriceLabel = new JLabel("\u2014");
        foilPriceLabel   = new JLabel("\u2014");
        etchedPriceLabel = new JLabel("\u2014");
        creditOfferLabel = new JLabel("\u2014");
        checkOfferLabel  = new JLabel("\u2014");

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets  = new Insets(3, 5, 3, 5);
        gbc.anchor  = GridBagConstraints.WEST;

        int row = 0;
        addInfoRow(infoPanel, gbc, row++, "Name",         nameLabel);
        addInfoRow(infoPanel, gbc, row++, "Set",          setInfoLabel);
        addInfoRow(infoPanel, gbc, row++, "Normal",       normalPriceLabel);
        addInfoRow(infoPanel, gbc, row++, "Foil",         foilPriceLabel);
        addInfoRow(infoPanel, gbc, row++, "Etched",       etchedPriceLabel);
        sourceLabel = new JLabel(" ");
        addInfoRow(infoPanel, gbc, row++, "Price source", sourceLabel);
        evidenceLabel = new JLabel(" ");
        evidenceLabel.setFont(evidenceLabel.getFont().deriveFont(11f));
        evidenceLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        addInfoRow(infoPanel, gbc, row++, "Confidence", evidenceLabel);
        conditionNoteLabel = new JLabel(" ");
        conditionNoteLabel.setFont(conditionNoteLabel.getFont().deriveFont(11f));
        conditionNoteLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        addInfoRow(infoPanel, gbc, row++, "Condition price", conditionNoteLabel);

        // Separator
        gbc.gridx = 0; gbc.gridy = row++; gbc.gridwidth = 2;
        gbc.fill  = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        infoPanel.add(new JSeparator(), gbc);
        gbc.fill  = GridBagConstraints.NONE; gbc.gridwidth = 1; gbc.weightx = 0;

        addInfoRow(infoPanel, gbc, row++, "Credit Offer", creditOfferLabel);
        addInfoRow(infoPanel, gbc, row,   "Check Offer",  checkOfferLabel);

        content.add(infoPanel, BorderLayout.CENTER);

        // ── Bottom: finish radios + status + add button ─────────────────────
        JPanel bottomPanel = new JPanel(new BorderLayout(4, 6));

        JPanel finishPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        finishPanel.add(new JLabel("Finish:"));
        ButtonGroup group = new ButtonGroup();
        normalRadio = new JRadioButton("Normal");
        foilRadio   = new JRadioButton("Foil");
        surgeRadio  = new JRadioButton("Surge foil");
        etchedRadio = new JRadioButton("Etched");
        normalRadio.setSelected(true);
        group.add(normalRadio);
        group.add(foilRadio);
        group.add(surgeRadio);
        group.add(etchedRadio);
        finishPanel.add(normalRadio);
        finishPanel.add(foilRadio);
        finishPanel.add(surgeRadio);
        finishPanel.add(etchedRadio);

        finishPanel.add(new JLabel("Condition:"));
        conditionCombo = new JComboBox<>(new String[]{"NM", "LP", "MP", "HP", "DMG"});
        conditionCombo.addActionListener(e -> updateOfferDisplay());
        finishPanel.add(conditionCombo);
        imageButton = AppTheme.secondaryButton("View image");
        imageButton.setEnabled(false);
        imageButton.setToolTipText("Enlarge the card image: wheel zooms, drag pans, F flips");
        imageButton.addActionListener(e -> CardLightbox.show(SwingUtilities.getWindowAncestor(this), currentCard));
        finishPanel.add(imageButton);

        java.awt.event.ActionListener radioListener = e -> updateOfferDisplay();
        normalRadio.addActionListener(radioListener);
        foilRadio  .addActionListener(radioListener);
        surgeRadio.addActionListener(radioListener);
        etchedRadio.addActionListener(radioListener);

        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        statusLabel = new JLabel(" ");
        statusLabel.setForeground(AppTheme.SUCCESS);
        addButton = AppTheme.primaryButton("Add to Trade");
        addButton.setEnabled(false);
        addButton.addActionListener(e -> doAddToTrade());
        actionRow.add(statusLabel, BorderLayout.CENTER);
        actionRow.add(addButton,   BorderLayout.EAST);

        bottomPanel.add(finishPanel, BorderLayout.NORTH);
        bottomPanel.add(actionRow,   BorderLayout.SOUTH);

        content.add(bottomPanel, BorderLayout.SOUTH);
    }

    private void addInfoRow(JPanel panel, GridBagConstraints gbc,
                            int row, String labelText, JLabel valueLabel) {
        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0;
        panel.add(new JLabel(labelText + ":"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        panel.add(valueLabel, gbc);
    }

    // -----------------------------------------------------------------------
    // Search logic
    // -----------------------------------------------------------------------

    private void textChanged() {
        String text = inputField.getText().trim();
        if (text.equals(requestedText)) return;
        requestedText = text;
        // Anything still in flight, lookup or live price, now belongs to older text.
        generation++;
        debounceTimer.stop();
        if (activeWorker != null) activeWorker.cancel(true);
        addButton.setEnabled(false); // the card on screen is no longer the one asked for
        if (source == Source.CHECKING) { source = Source.CATALOG; showSource(); }
        setStatus(" ", AppTheme.SUCCESS);
        if (text.isEmpty()) {
            // Typing over a selection empties the field for an instant; clear only if it stays empty.
            SwingUtilities.invokeLater(() -> {
                if (inputField.getText().isBlank()) clearDisplay();
            });
            return;
        }
        debounceTimer.restart();
    }

    /** Skips the typing delay. */
    void searchNow() {
        debounceTimer.stop();
        String input = inputField.getText().trim();
        if (input.isEmpty()) return;
        if (activeWorker != null) activeWorker.cancel(true);
        final long request = ++generation;
        setStatus("Searching\u2026", UIManager.getColor("Label.disabledForeground"));
        addButton.setEnabled(false);

        final ParsedCode parsed = CardCodeParser.parse(input);

        activeWorker = new SwingWorker<Found, Void>() {
            @Override
            protected Found doInBackground() throws Exception {
                if (parsed != null) {
                    long loaded = catalog.generation();
                    Card card = PriceCheckDialog.lookupCode(catalog, apiService, parsed);
                    // After a mid-lookup reload the source can't be told, so check live rather than claim it.
                    return new Found(card, catalog.generation() != loaded || fromCatalog(card));
                } else {
                    String encoded = java.net.URLEncoder.encode(input, "UTF-8");
                    String url = "https://api.scryfall.com/cards/named?fuzzy=" + encoded;
                    JSONObject json = apiService.makeApiCall(url);
                    return new Found(apiService.parseCardFromJson(json), false);
                }
            }

            @Override
            protected void done() {
                if (request != generation || isCancelled()) return;
                try {
                    Found found = get();
                    currentCard = found.card();
                    source = found.cached() ? Source.CHECKING : Source.LIVE;
                    onCardFetched(found.card(), parsed != null ? parsed.finish : "");
                    if (found.cached()) fetchLive(request, found.card().copy());
                } catch (CancellationException ignored) {
                    // Worker was cancelled — keep UI as-is
                } catch (Exception e) {
                    clearDisplay();
                    setStatus("Not found", AppTheme.DANGER);
                }
            }
        };
        activeWorker.execute();
    }

    /** An API answer carries its own fetch time, so it never matches the catalog's record. */
    private boolean fromCatalog(Card card) {
        return catalog.lookup(card.getSetCode().toLowerCase(java.util.Locale.ROOT), card.getCollectorNumber())
                .filter(cached -> cached.getProviderId().equals(card.getProviderId())
                        && cached.getPriceObservedAt().equals(card.getPriceObservedAt()))
                .isPresent();
    }

    /** Fetches today's price for a card shown from the catalog; a late answer for an older request is dropped. */
    private void fetchLive(long request, Card shown) {
        liveExecutor.execute(() -> {
            if (request != generation) return; // superseded while queued: don't spend a request on it
            Card live = null;
            try {
                Card fetched = shown.getProviderId().isBlank()
                        ? apiService.fetchCard(shown.getSetCode().toLowerCase(java.util.Locale.ROOT), shown.getCollectorNumber())
                        : apiService.parseCardFromJson(apiService.makeApiCall("https://api.scryfall.com/cards/"
                                + java.net.URLEncoder.encode(shown.getProviderId(), java.nio.charset.StandardCharsets.UTF_8)));
                if (fetched.getSetCode().equalsIgnoreCase(shown.getSetCode())
                        && fetched.getCollectorNumber().equalsIgnoreCase(shown.getCollectorNumber())) live = fetched;
            } catch (Exception offline) {
                LOG.log(System.Logger.Level.WARNING, "Live price unavailable", offline);
            }
            Card result = live;
            SwingUtilities.invokeLater(() -> applyLive(request, result));
        });
    }

    private void applyLive(long request, Card live) {
        if (request != generation || currentCard == null) return;
        if (live == null) {
            source = Source.FAILED;
            showSource();
            return;
        }
        com.cardpricer.service.CardKingdomPrices.shared().fill(live);
        com.cardpricer.service.TcgConditionPrices.shared().prefetch(live);
        currentCard = live;
        source = Source.LIVE;
        showCard(live);
        // The finish and condition stay as the person left them; only the prices move.
        addButton.setEnabled(live.hasNormalPrice() || live.hasFoilPrice() || live.hasEtchedPrice());
        if (!"Added".equals(statusLabel.getText())) showPriceWarning(live, selectedFinish());
        updateOfferDisplay();
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private void showSource() {
        if (currentCard == null) {
            sourceLabel.setText(" ");
            return;
        }
        String age = age(currentCard.getPriceObservedAt());
        String text = currentCard.isCardKingdomPrice(selectedFinish())
                ? "Card Kingdom retail (Scryfall lists no price)"
                : switch (source) {
                    case LIVE -> "Live price from Scryfall";
                    case CHECKING -> "Catalog price, " + age + " \u2014 checking live price\u2026";
                    case FAILED -> "Live price unavailable; using catalog price, " + age;
                    case CATALOG -> "Catalog price, " + age;
                };
        sourceLabel.setText(text);
        sourceLabel.setForeground(source == Source.FAILED ? AppTheme.DANGER : UIManager.getColor("Label.foreground"));
    }

    private static String age(String observed) {
        try {
            long hours = Math.max(0, java.time.Duration.between(
                    java.time.OffsetDateTime.parse(observed).toInstant(), java.time.Instant.now()).toHours());
            if (hours < 1) return "under an hour old";
            if (hours < 48) return hours + (hours == 1 ? " hour old" : " hours old");
            return hours / 24 + " days old";
        } catch (java.time.format.DateTimeParseException | NullPointerException unknown) {
            return "age unknown";
        }
    }

    // -----------------------------------------------------------------------
    // UI update helpers
    // -----------------------------------------------------------------------

    private void onCardFetched(Card card, String initialFinish) {
        com.cardpricer.service.CardKingdomPrices.shared().fill(card);
        com.cardpricer.service.TcgConditionPrices.shared().prefetch(card);
        showCard(card);
        selectInitialFinish(card, initialFinish);

        addButton.setEnabled(card.hasNormalPrice() || card.hasFoilPrice() || card.hasEtchedPrice());
        showPriceWarning(card, initialFinish == null ? "" : initialFinish);
        updateOfferDisplay();
    }

    private void showCard(Card card) {
        imageButton.setEnabled(card.getImageUrl() != null);
        nameLabel.setText(card.getName());

        String rarity = card.getRarity() != null
                ? card.getRarity().substring(0, 1).toUpperCase() + card.getRarity().substring(1)
                : "";
        setInfoLabel.setText(card.getSetCode() + "  #" + card.getCollectorNumber()
                + (rarity.isEmpty() ? "" : "  \u2022  " + rarity));

        normalPriceLabel.setText(card.hasNormalPrice() ? "$" + card.getPrice()       : "N/A");
        foilPriceLabel  .setText(card.hasFoilPrice()   ? "$" + card.getFoilPrice()   : "N/A");
        etchedPriceLabel.setText(card.hasEtchedPrice() ? "$" + card.getEtchedPrice() : "N/A");

        // Enable/disable radios based on available prices
        normalRadio.setEnabled(card.hasNormalPrice());
        foilRadio  .setEnabled(card.hasFoilPrice());
        surgeRadio.setEnabled(card.hasFoilPrice());
        etchedRadio.setEnabled(card.hasEtchedPrice());
    }

    private void selectInitialFinish(Card card, String initialFinish) {
        // Select radio matching the initial finish from the parsed code
        if ("E".equals(initialFinish) && card.hasEtchedPrice()) {
            etchedRadio.setSelected(true);
        } else if ("S".equals(initialFinish) && card.hasFoilPrice()) {
            surgeRadio.setSelected(true);
        } else if ("F".equals(initialFinish) && card.hasFoilPrice()) {
            foilRadio.setSelected(true);
        } else if (card.hasNormalPrice()) {
            normalRadio.setSelected(true);
        } else if (card.hasFoilPrice()) {
            foilRadio.setSelected(true);
        } else if (card.hasEtchedPrice()) {
            etchedRadio.setSelected(true);
        }
    }

    private void showPriceWarning(Card card, String finish) {
        setStatus(" ", AppTheme.SUCCESS);
        if (!com.cardpricer.gui.panel.trade.TradeEntryPresenter.hasPrice(card, finish)
                || com.cardpricer.util.SecretLair.needsLookUp(card, finish)) {
            statusLabel.setText("<html>No price for this finish. "
                    + com.cardpricer.service.CardKingdomPrices.shared().suggestion(card, finish) + "</html>");
        }
    }

    private String selectedFinish() {
        return etchedRadio.isSelected() ? "E" : surgeRadio.isSelected() ? "S" : foilRadio.isSelected() ? "F" : "";
    }

    private void updateOfferDisplay() {
        if (currentCard == null) return;

        showSource();

        BigDecimal selectedPrice;
        if (etchedRadio.isSelected()) {
            selectedPrice = currentCard.hasEtchedPrice() ? currentCard.getEtchedPriceAsBigDecimal() : null;
        } else if (foilRadio.isSelected() || surgeRadio.isSelected()) {
            selectedPrice = currentCard.hasFoilPrice() ? currentCard.getFoilPriceAsBigDecimal() : null;
        } else {
            selectedPrice = currentCard.hasNormalPrice() ? currentCard.getPriceAsBigDecimal() : null;
        }

        if (selectedPrice == null || selectedPrice.compareTo(BigDecimal.ZERO) <= 0) {
            creditOfferLabel.setText("N/A");
            checkOfferLabel .setText("N/A");
            evidenceLabel.setText(" ");evidenceLabel.setToolTipText(null);
            conditionNoteLabel.setText(" ");conditionNoteLabel.setToolTipText(null);
            return;
        }

        String finishCode = selectedFinish();
        var quote = conditions.quote(currentCard, finishCode, (String) conditionCombo.getSelectedItem(), selectedPrice);
        selectedPrice = quote.value();
        showEvidence(finishCode, quote);
        BuyRateService.PayoutResult payout = buyRateService.computePayout(
                currentCard.getSetCode(),
                currentCard.getCollectorNumber(),
                currentCard.getName(),
                selectedPrice);

        int creditPct = payout.appliedCreditRate().multiply(BigDecimal.valueOf(100)).intValue();
        int checkPct  = payout.appliedCheckRate() .multiply(BigDecimal.valueOf(100)).intValue();

        creditOfferLabel.setText(String.format(java.util.Locale.ROOT, "$%.2f  (%d%%)", payout.creditPayout(), creditPct));
        checkOfferLabel .setText(String.format(java.util.Locale.ROOT, "$%.2f  (%d%%)", payout.checkPayout(),  checkPct));
    }

    private void showEvidence(String finish, com.cardpricer.service.ConditionPricing.Quote quote) {
        var evidence = com.cardpricer.service.PriceEvidence.of(currentCard, finish, false);
        evidenceLabel.setText((evidence.warns() ? "\u26A0 " : "") + evidence.summary());
        evidenceLabel.setToolTipText("<html><div style='width:280px'>" + evidence.html() + "</div></html>");
        boolean nearMint = quote.basis() == com.cardpricer.service.ConditionPricing.Basis.NEAR_MINT;
        conditionNoteLabel.setText(nearMint ? " " : (quote.flagged() ? "\u26A0 " : "") + quote.note());
        conditionNoteLabel.setToolTipText(nearMint ? null : quote.note());
    }

    private void doAddToTrade() {
        if (currentCard == null || onAddCallback == null || !addButton.isEnabled()) return;

        String finish = selectedFinish();

        if (!onAddCallback.test(currentCard, finish)) return;

        inputField.setText("");
        clearDisplay();
        setStatus("Added", AppTheme.SUCCESS);

        // Clear the status message after 2 seconds
        Timer clearTimer = new Timer(2000, e -> {
            if ("Added".equals(statusLabel.getText())) {
                statusLabel.setText(" ");
            }
        });
        clearTimer.setRepeats(false);
        clearTimer.start();

        inputField.requestFocusInWindow();
    }

    private void clearDisplay() {
        currentCard = null;
        sourceLabel.setText(" ");
        nameLabel       .setText("\u2014");
        setInfoLabel    .setText("\u2014");
        normalPriceLabel.setText("\u2014");
        foilPriceLabel  .setText("\u2014");
        etchedPriceLabel.setText("\u2014");
        creditOfferLabel.setText("\u2014");
        checkOfferLabel .setText("\u2014");
        evidenceLabel.setText(" ");evidenceLabel.setToolTipText(null);
        conditionNoteLabel.setText(" ");conditionNoteLabel.setToolTipText(null);
        imageButton.setEnabled(false);
        conditionCombo.setSelectedItem("NM");
        normalRadio.setEnabled(true);
        foilRadio  .setEnabled(true);
        surgeRadio.setEnabled(true);
        etchedRadio.setEnabled(true);
        normalRadio.setSelected(true);
        addButton.setEnabled(false);
    }
}
