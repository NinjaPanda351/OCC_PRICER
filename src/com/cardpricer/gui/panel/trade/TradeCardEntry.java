package com.cardpricer.gui.panel.trade;

import com.cardpricer.model.Card;
import com.cardpricer.model.ParsedCode;
import com.cardpricer.model.TradeItem;
import com.cardpricer.pricing.CardKingdomPrices;
import com.cardpricer.catalog.CardSearchService;
import com.cardpricer.pricing.PricingService;
import com.cardpricer.util.CardCodeParser;
import com.cardpricer.util.SecretLair;
import com.cardpricer.util.VintageUtil;

import javax.swing.*;
import java.awt.*;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * How a card gets from the code field to the trade: parsing what was typed, the preview, submitting it, and asking
 * for whatever price is missing. The editor behind {@link Host} owns the table, undo and the draft.
 * Call from the event thread.
 */
public final class TradeCardEntry {

    /** What entering a card needs from the trade editor. */
    public interface Host {
        // The code field, the "New cards" condition and the preview line
        String codeText();
        void typeCode(String text);
        void focusCodeField();
        void chooseCondition(String condition);
        void showPreview(String text);
        void colorPreview(Color color);

        // The trade being edited
        /** The condition new cards get when none is typed with the code. */
        String workingCondition();
        /** Changes when the trade is cleared or replaced, so earlier entries no longer belong to it. */
        long draftGeneration();
        /** Adds a card entered from the code field or its search, which can then be undone. */
        void enteredCard(TradeItem item, BigDecimal price, String condition);
        /** Adds a near-mint line that was not entered as a card code. */
        void cardLine(TradeItem item, BigDecimal price);

        // Dialogs
        Window window();
        boolean guardDialogs();
        void guardDialogs(boolean guard);
        void showLookupError(String message);
        void openSearch(String text);
        void hideCardImage();
    }

    /** A card the person has entered and not yet seen in the table. */
    private record Entry(String input, String setCode, String finish, String condition, long generation) {
        Entry printedAs(Card card) {
            return new Entry(input, setCode, CardSearchService.printedFinish(card, finish), condition, generation);
        }
    }

    private final Host host;
    /** The editor's current presenter. */
    private final Supplier<TradeEntryPresenter> presenter;
    private final PricingService pricingService = new PricingService();

    /** The code whose condition "New cards" is showing, from a name search or typed after it; another code goes back to NM. */
    private String conditionCode;
    private boolean conditionTyped;

    // Preview card
    private Card previewCard;
    private String lastPreviewCode; // Track what code the preview is showing
    private String previewFinish;
    /** Stores the raw set code from the user's input (e.g. "plst") to distinguish
     *  PLST entries so the table can show "PLST ARB 1" while saving "ARB 1". */
    private String previewOriginalSetCode = "";
    private javax.swing.Timer previewTimer;

    public TradeCardEntry(Host host, Supplier<TradeEntryPresenter> presenter) {
        this.host = host;
        this.presenter = presenter;
    }

    // -------------------------------------------------------------------------
    // Typed code and condition
    // -------------------------------------------------------------------------

    public void followTypedCondition() {
        String[] split = CardCodeParser.splitCondition(host.codeText());
        if (!split[1].isEmpty()) {
            host.chooseCondition(split[1]);
            conditionCode = split[0];
            conditionTyped = true;
        } else if (conditionCode != null && (conditionTyped || !sameCode(conditionCode, split[0]))) {
            conditionCode = null;
            host.chooseCondition("NM");
        }
    }

    /** Goes back to NM, for a new trade. */
    public void resetCondition() {
        conditionCode = null;
        host.chooseCondition("NM");
    }

    private static boolean sameCode(String first, String second) {
        var a = CardCodeParser.parse(first);
        var b = CardCodeParser.parse(second);
        return a == null || b == null ? first.equalsIgnoreCase(second) : CardCodeParser.format(a).equals(CardCodeParser.format(b));
    }

    /** The code in the field without any condition typed after it. */
    private ParsedCode typedCode() {
        return CardCodeParser.parse(CardCodeParser.splitCondition(host.codeText())[0]);
    }

    /**
     * Rewrites the typed code in its standard form.
     *
     * @return {@code true} if the preview shows exactly this code and finish, so it can be added without another lookup
     */
    public boolean formatTypedCode() {
        String input = host.codeText();
        String[] split = CardCodeParser.splitCondition(input);
        ParsedCode parsed = CardCodeParser.parse(split[0]);
        if (parsed != null) {
            String formatted = CardCodeParser.format(parsed);
            host.typeCode(split[1].isEmpty() ? formatted : formatted + " " + split[1].toLowerCase(Locale.ROOT));
        }
        return previewCard != null && parsed != null && CardCodeParser.format(parsed).equals(lastPreviewCode);
    }

    // -------------------------------------------------------------------------
    // Preview
    // -------------------------------------------------------------------------

    public void schedulePreview() {
        presenter.get().cancel();
        stopPreview();

        previewTimer = new javax.swing.Timer(CardSearchService.TYPING_DELAY_MS, e -> fetchPreview());
        previewTimer.setRepeats(false);
        previewTimer.start();
    }

    /** Stops a preview that is waiting for typing to pause. */
    public void stopPreview() {
        if (previewTimer != null) previewTimer.stop();
    }

    private void fetchPreview() {
        ParsedCode parsed = typedCode();
        if (parsed == null) { presenter.get().cancel(); clearPreview(); return; }
        String request = CardCodeParser.format(parsed);
        presenter.get().lookup(parsed, card -> {
            ParsedCode current = typedCode();
            if (current == null || !CardCodeParser.format(current).equals(request)) return;
            lastPreviewCode = request;
            previewOriginalSetCode = parsed.setCode;
            displayPreview(card, CardSearchService.printedFinish(card, parsed.finish));
        }, failure -> clearPreview());
    }

    private void displayPreview(Card card, String finish) {
        previewCard = card;
        previewFinish = finish;

        StringBuilder text = new StringBuilder();
        text.append(card.getName());

        BigDecimal price;
        String finishName;

        if ("F".equals(finish)) {
            price = card.getFoilPriceAsBigDecimal();
            finishName = "Foil";
        } else if ("E".equals(finish)) {
            price = card.getEtchedPriceAsBigDecimal();
            finishName = "Etched";
        } else if ("S".equals(finish)) {
            price = card.getFoilPriceAsBigDecimal();
            finishName = "Surge Foil";
        } else {
            price = card.getPriceAsBigDecimal();
            finishName = "Normal";
        }

        BigDecimal roundedPrice = pricingService.applyPricingRules(price, card.getRarity());

        text.append(String.format(Locale.ROOT, " (%s) - $%.2f [%s %s]",
                finishName, roundedPrice, card.getSetCode(), CardCodeParser.capitalize(card.getRarity())));

        if (SecretLair.needsLookUp(card, finish)) text.append(" — LOOK UP PRICE");
        else if (card.isCardKingdomPrice(finish)) text.append(" — Card Kingdom price");

        host.showPreview(text.toString());
        host.colorPreview(price.compareTo(BigDecimal.ZERO) > 0 ?
                new Color(0, 120, 0) : Color.RED);
    }

    private void clearPreview() {
        previewCard = null;
        previewFinish = null;
        lastPreviewCode = null;
        previewOriginalSetCode = "";
        host.showPreview("Enter a card code above...");
        host.colorPreview(UIManager.getColor("Label.foreground"));
    }

    /** Puts a searched card in the code field, ready for Enter, with the condition the search showed. */
    public void takeSearchResult(Card selectedCard, String selectedFinish, String condition) {
        if (selectedCard != null) {
            displayPreview(selectedCard, selectedFinish);

            String code = selectedCard.getSetCode() + " " + selectedCard.getCollectorNumber();
            if (selectedFinish != null && !selectedFinish.isEmpty()) {
                code += selectedFinish;
            }
            // Any earlier preview belongs to another code: retyping it must look it up, not add this card
            lastPreviewCode = null;
            host.typeCode(code);
            host.chooseCondition(condition);
            conditionCode = code;
            conditionTyped = false;

            host.focusCodeField();
        }
    }

    // -------------------------------------------------------------------------
    // Submitting
    // -------------------------------------------------------------------------

    /** Takes the code out of the field so the next one can be typed while this one is looked up. */
    private Entry takeEntry(String setCode, String finish) {
        stopPreview();
        String typedCondition = CardCodeParser.splitCondition(host.codeText())[1];
        var entry = new Entry(host.codeText(), setCode, finish,
                typedCondition.isEmpty() ? host.workingCondition() : typedCondition, host.draftGeneration());
        host.chooseCondition("NM"); // a chosen condition is for this card only
        conditionCode = null;
        host.typeCode("");
        clearPreview();
        host.focusCodeField();
        return entry;
    }

    public void submitPreview() {
        Card ready = previewCard;
        Entry entry = takeEntry(previewOriginalSetCode, previewFinish);
        boolean[] immediate = {true};
        presenter.get().submit(ready, card -> deliver(!immediate[0], () -> {
            if (!addCard(card, entry.printedAs(card))) restoreInput(entry);
        }));
        immediate[0] = false;
    }

    public void fetchPreviewAndAdd() {
        stopPreview();
        String input = host.codeText();
        if (input == null || input.isBlank()) return;
        if (input.trim().matches("(?i)(?:misc|mtg\\s+misc)")) { promptForMiscCard(); return; }
        String[] split = CardCodeParser.splitCondition(input);
        ParsedCode parsed = CardCodeParser.parse(split[0]);
        // "tdm ugin mp" is a name search with a condition, not a code.
        if (parsed == null && !split[1].isEmpty()) { host.openSearch(input); return; }
        if (parsed == null) { JOptionPane.showMessageDialog(host.window(), "Use SET NUMBER, with optional F/E/S finish."); return; }
        Entry entry = takeEntry(parsed.setCode, parsed.finish);
        host.showPreview("Loading " + entry.input() + "...");
        presenter.get().submit(parsed, card -> deliver(true, () -> {
            Entry printed = entry.printedAs(card);
            if (!TradeEntryPresenter.hasPrice(card, printed.finish())) promptForManualPriceOnCard(card, printed);
            else if (!addCard(card, printed)) restoreInput(entry);
        }), failure -> deliver(true, () -> {
            if (failure.getMessage() != null && failure.getMessage().contains("not found")) promptForManualPrice(parsed, entry);
            else {
                showGuarded(() -> { host.showLookupError("Card lookup failed for " + entry.input() + ": " + failure.getMessage()); return null; });
                restoreInput(entry);
            }
        }));
    }

    private void deliver(boolean arrivedLater, Runnable handling) {
        boolean previous = host.guardDialogs();
        host.guardDialogs(arrivedLater);
        try { handling.run(); }
        finally { host.guardDialogs(previous); }
    }

    private <T> T showGuarded(Supplier<T> dialog) {
        return QuietKeyGate.during(host.guardDialogs(), dialog);
    }

    /** Puts an entry that was not added back for correction, unless something newer is being typed. */
    private void restoreInput(Entry entry) {
        if (host.codeText().isBlank()) {
            host.typeCode(entry.input());
            host.chooseCondition(entry.condition());
            host.showPreview("Not added: " + entry.input());
        }
    }

    /** The person gave no usable price: the entry goes back for correction, if its trade is still open. */
    private void abandon(Entry entry) {
        if (entry.generation() == host.draftGeneration()) restoreInput(entry);
        else entryDone();
    }

    /** Resets the preview line after an entry, leaving alone whatever is being typed now. */
    public void entryDone() {
        if (host.codeText().isBlank()) clearPreview();
    }

    // -------------------------------------------------------------------------
    // Prices
    // -------------------------------------------------------------------------

    /** Asks for a price by title and message; replaced by tests, which cannot answer a dialog. */
    java.util.function.BiFunction<String, String, BigDecimal> priceDialog = (title, message) ->
            PriceInputDialog.show(host().window(), title, message, host().guardDialogs());
    private Host host() { return host; }

    /** @return the entered price, or {@code null} if the person cancelled */
    private BigDecimal showPriceInputDialog(String title, String message) {
        return priceDialog.apply(title, message);
    }

    /** Asks for the price of an imported or price-checked card, or for a finish chosen in the table. */
    public BigDecimal askForPrice(Card card, String finish) {
        return showPriceInputDialog("Price Needed", PriceInputDialog.neededPriceMessage(card, finish,
                CardKingdomPrices.shared().suggestion(card, finish)));
    }

    private void warnInvalidPrice() {
        showGuarded(() -> {
            JOptionPane.showMessageDialog(host.window(),
                    "Price must be greater than $0.00", "Invalid Price", JOptionPane.WARNING_MESSAGE);
            return null;
        });
    }

    private void promptForManualPrice(ParsedCode parsed, Entry entry) {
        BigDecimal price = showPriceInputDialog("Manual Price Entry",
                PriceInputDialog.notFoundMessage(parsed));

        if (price == null) {
            abandon(entry);
            return;
        }

        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            abandon(entry);
            warnInvalidPrice();
            return;
        }
        if (entry.generation() != host.draftGeneration()) return;

        addMiscLine("Misc Magic Card", price, entry.finish());
        entryDone();
    }

    /**
     * Prompts user for manual price when card exists but has no price
     */
    private void promptForManualPriceOnCard(Card card, Entry entry) {
        boolean isFoil = "F".equals(entry.finish()) || "E".equals(entry.finish()) || "S".equals(entry.finish());
        BigDecimal price = showPriceInputDialog("Manual Price Entry",
                PriceInputDialog.unlistedPriceMessage(card, entry.finish(),
                        CardKingdomPrices.shared().suggestion(card, entry.finish())));

        if (price == null) {
            abandon(entry);
            return;
        }

        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            abandon(entry);
            warnInvalidPrice();
            return;
        }

        // Keep an explicit price for the selected finish.
        if ("E".equals(entry.finish())) { card.setEtchedPrice(price.toString()); }
        else if (isFoil) {
            card.setFoilPrice(price.toString());
        } else {
            card.setPrice(price.toString());
        }

        if (!addCard(card, entry)) restoreInput(entry);
    }

    /**
     * Prompts user to add a misc card with custom name and price
     */
    private void promptForMiscCard() {
        var entered = MiscCardDialog.show(host.window());

        if (entered == null) {
            clearField();
            return;
        }

        String cardName = entered.name();
        BigDecimal price = entered.price();

        if (cardName.isEmpty()) {
            cardName = "Misc Magic Card";
        }

        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            JOptionPane.showMessageDialog(host.window(),
                    "Price must be greater than $0.00",
                    "Invalid Price",
                    JOptionPane.WARNING_MESSAGE);
            clearField();
            return;
        }

        addMiscLine(cardName, price, "");
        clearField();
    }

    private void clearField() {
        host.typeCode("");
        clearPreview();
        host.focusCodeField();
    }

    /** Adds a card known only by the name and price typed for it. */
    private void addMiscLine(String name, BigDecimal price, String finish) {
        Card miscCard = new Card();
        miscCard.setName(name);
        miscCard.setSetCode("MISC");
        miscCard.setCollectorNumber("1");
        miscCard.setRarity("common");
        String type = finish == null ? "" : finish;
        if ("E".equals(type)) miscCard.setEtchedPrice(price.toString());
        else if (!type.isEmpty()) miscCard.setFoilPrice(price.toString());
        else miscCard.setPrice(price.toString());

        host.cardLine(new TradeItem(miscCard, !type.isEmpty(), 1, type), price);
    }

    /** @return {@code false} if a price or confirmation was declined, so nothing was added */
    private boolean addCard(Card chosen, Entry entry) {
        String finish = entry.finish() == null ? "" : entry.finish();
        boolean isFoil = "F".equals(finish) || "E".equals(finish) || "S".equals(finish);

        // Check if price is available, if not prompt for manual entry
        boolean lookUp = SecretLair.needsLookUp(chosen, finish);
        if (("F".equals(finish) || "S".equals(finish)) && (lookUp || !chosen.hasFoilPrice())) {
            String finishLabel = "S".equals(finish) ? "surge foil" : "foil";
            BigDecimal price = showPriceInputDialog("Manual Price Entry",
                    lookUp ? chosen.getName() + "\n" + SecretLair.LOOK_UP + "\nEnter price:"
                            : String.format(Locale.ROOT, "Card '%s' has no %s price available.",
                            chosen.getName(), finishLabel) + "\nEnter manual price:"
                            + "<br>" + CardKingdomPrices.shared().suggestion(chosen, finish));
            if (price == null) return false;
            if (price.compareTo(BigDecimal.ZERO) <= 0) {
                warnInvalidPrice();
                return false;
            }
            chosen.setFoilPrice(price.toString());
        } else if ("E".equals(finish) && (lookUp || !chosen.hasEtchedPrice())) {
            BigDecimal price = showPriceInputDialog("Manual Price Entry",
                    lookUp ? chosen.getName() + "\n" + SecretLair.LOOK_UP + "\nEnter price:"
                            : String.format(Locale.ROOT, "Card '%s' has no etched price available.",
                            chosen.getName()) + "\nEnter manual price:<br>" + CardKingdomPrices.shared().suggestion(chosen, finish));
            if (price == null) return false;
            if (price.compareTo(BigDecimal.ZERO) <= 0) {
                warnInvalidPrice();
                return false;
            }
            chosen.setEtchedPrice(price.toString());
        }

        if (!isFoil && !chosen.hasNormalPrice()) {
            BigDecimal price = showPriceInputDialog("Manual Price Entry",
                    String.format(Locale.ROOT, "Card '%s' has no normal price available.",
                            chosen.getName()) + "\nEnter manual price:<br>" + CardKingdomPrices.shared().suggestion(chosen, finish));
            if (price == null) return false;
            if (price.compareTo(BigDecimal.ZERO) <= 0) {
                warnInvalidPrice();
                return false;
            }
            chosen.setPrice(price.toString());
        }

        TradeItem item = new TradeItem(chosen, isFoil, 1, finish);

        Card card = item.getCard();

        BigDecimal roundedPrice = pricingService.applyPricingRules(item.getUnitPrice(), card.getRarity());

        // Feature 7: high-value confirmation — pause and verify before adding
        if (roundedPrice.compareTo(VintageUtil.HIGH_VALUE_THRESHOLD) >= 0) {
            host.hideCardImage();
            if (!HighValueDialog.confirm(host.window(), card, roundedPrice, finish, host.guardDialogs())) {
                return false;
            }
        }

        if (entry.generation() != host.draftGeneration()) return true; // that trade has been cleared
        host.enteredCard(item, roundedPrice, entry.condition());

        entryDone();
        return true;
    }

    /**
     * Adds a card that was looked up elsewhere, asking for a price when the finish has none.
     *
     * @param finishType finish code: {@code ""} normal, {@code "F"} foil, {@code "E"} etched, {@code "S"} surge foil
     * @param asker      asks the person for a missing price
     * @return {@code false} if no price was entered, so the card was not added
     */
    public boolean addFetched(Card card, String finishType, BiFunction<Card, String, BigDecimal> asker) {
        finishType = CardSearchService.printedFinish(card, finishType);
        boolean isFoil = !finishType.isEmpty();
        CardKingdomPrices.shared().fill(card);

        if (!TradeEntryPresenter.hasPrice(card, finishType) || SecretLair.needsLookUp(card, finishType)) {
            BigDecimal price = asker.apply(card, finishType);
            if (price == null || price.signum() <= 0) return false;
            if ("E".equals(finishType)) card.setEtchedPrice(price.toString());
            else if (isFoil) card.setFoilPrice(price.toString());
            else card.setPrice(price.toString());
        }

        TradeItem item = new TradeItem(card, isFoil, 1, finishType);
        host.cardLine(item, pricingService.applyPricingRules(item.getUnitPrice(), card.getRarity()));
        return true;
    }
}
