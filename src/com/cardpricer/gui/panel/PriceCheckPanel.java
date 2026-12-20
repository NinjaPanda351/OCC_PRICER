package com.cardpricer.gui.panel;

import com.cardpricer.gui.AppIcon;
import com.cardpricer.gui.ResponsiveGrid;
import com.cardpricer.gui.WrapLayout;
import com.cardpricer.gui.dialog.CardSearchDialog;
import com.cardpricer.gui.panel.trade.TradeEntryPresenter;
import com.cardpricer.model.Card;
import com.cardpricer.model.ParsedCode;
import com.cardpricer.catalog.*;
import com.cardpricer.pricing.*;
import com.cardpricer.util.AppTheme;
import com.cardpricer.util.CardCodeParser;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.*;
import java.math.BigDecimal;
import java.util.function.Function;

/** Standalone lookup using the same printing lookup and pricing rules as trade entry. */
public final class PriceCheckPanel extends JPanel {
    record Selection(Card card, String finish, String condition) {
        Selection(Card card, String finish) { this(card,finish,"NM"); }
    }
    private static final String[] FINISH_CODES={"","F","E","S"};
    private final JTextField inputField=new JTextField();
    private final JLabel nameLabel=new JLabel("Find a card to see its prices");
    private final JLabel printingLabel=AppTheme.mutedLabel("Set, collector number and finish");
    private final JLabel statusLabel=AppTheme.mutedLabel("Enter a code, or press F2 to search by name.");
    private final JLabel evidenceLabel=AppTheme.mutedLabel(" ");
    private final JButton imageButton=AppTheme.secondaryButton("View image");
    private final JLabel marketLabel=new JLabel("—");
    private final JLabel priceLabel=new JLabel("—");
    private final JLabel creditLabel=new JLabel("—");
    private final JLabel checkLabel=new JLabel("—");
    private final JPanel comparisonRow=AppTheme.transparent(new WrapLayout(FlowLayout.LEFT,16,2));
    private final JComboBox<String> finishCombo=new JComboBox<>(new String[]{"Normal","Foil","Etched","Surge foil"});
    private final JComboBox<String> conditionCombo=new JComboBox<>(new String[]{"NM","LP","MP","HP","DMG"});
    private final TradeEntryPresenter lookup;
    private final BuyRateService rates;
    private final PricingService pricing=new PricingService();
    private final com.cardpricer.pricing.ConditionPricing conditions=com.cardpricer.pricing.ConditionPricing.standard(pricing);
    private final Function<String,Selection> nameSearch;
    private final Timer debounce=new Timer(450,e -> lookupCode());
    private Card currentCard;
    private boolean settingInput;
    private boolean submittedLookup;
    private String displayedInput;

    public PriceCheckPanel() { this(ScryfallCatalogService.getInstance(),new ScryfallApiService(),new BuyRateService(),null); }

    PriceCheckPanel(CardRepository catalog,ScryfallApiService api,BuyRateService rates,Function<String,Selection> nameSearch) {
        super(new BorderLayout(0,12));
        this.lookup=new TradeEntryPresenter(catalog,api);
        this.rates=rates;
        this.nameSearch=nameSearch==null ? text -> {
            CardSearchDialog dialog=new CardSearchDialog(SwingUtilities.getWindowAncestor(this),api);
            dialog.setInitialSearch(text);
            dialog.setVisible(true);
            return new Selection(dialog.getSelectedCard(),dialog.getSelectedFinish(),dialog.getSelectedCondition());
        } : nameSearch;
        setBackground(AppTheme.surface());
        setBorder(AppTheme.cardBorder(18));
        debounce.setRepeats(false);

        JPanel heading=AppTheme.transparent(new BorderLayout(8,0));
        JLabel title=new JLabel("Price check");title.setFont(AppTheme.FONT_HEADING);
        heading.add(title,BorderLayout.WEST);
        heading.add(AppTheme.mutedLabel("Card prices at a glance"),BorderLayout.EAST);
        JPanel entry=AppTheme.transparent(new BorderLayout(8,8));
        inputField.putClientProperty("JTextField.placeholderText","Set + number, e.g. TDM 3 or PLST ARB 1");
        inputField.putClientProperty("JTextField.leadingIcon",new AppIcon(AppIcon.Kind.SEARCH,16));
        inputField.setToolTipText("Add F, E or S for finish. 40K 129s: surge; WAR 13jf: Japanese foil; *: star. Enter checks; F2 searches by name.");
        inputField.getAccessibleContext().setAccessibleName("Price check card code or name");
        inputField.addActionListener(e -> checkInput(true));
        entry.add(inputField,BorderLayout.CENTER);
        JButton check=AppTheme.primaryButton("Check price");check.addActionListener(e -> checkInput(false));
        JButton search=AppTheme.secondaryButton("Search name (F2)");search.addActionListener(e -> openNameSearch());
        JPanel buttons=AppTheme.transparent(new FlowLayout(FlowLayout.RIGHT,6,0));buttons.add(check);buttons.add(search);
        entry.add(buttons,BorderLayout.EAST);
        JPanel top=AppTheme.transparent(new BorderLayout(0,12));top.add(heading,BorderLayout.NORTH);top.add(entry,BorderLayout.CENTER);
        add(top,BorderLayout.NORTH);

        JPanel details=AppTheme.transparent(new BorderLayout(0,8));
        nameLabel.setFont(AppTheme.FONT_HEADING.deriveFont(16f));
        // Card names are plain text even when provider text starts with Swing's HTML marker.
        nameLabel.putClientProperty("html.disable",true);
        JPanel identity=AppTheme.transparent(new BorderLayout(0,3));identity.add(nameLabel,BorderLayout.NORTH);identity.add(printingLabel,BorderLayout.SOUTH);
        details.add(identity,BorderLayout.NORTH);
        JPanel options=AppTheme.transparent(new WrapLayout(FlowLayout.LEFT,8,0));
        options.add(new JLabel("Finish"));options.add(finishCombo);options.add(new JLabel("Condition"));options.add(conditionCombo);
        imageButton.setEnabled(false);imageButton.setToolTipText("Enlarge the card image: wheel zooms, drag pans, F flips");
        imageButton.addActionListener(e -> com.cardpricer.gui.dialog.CardLightbox.show(SwingUtilities.getWindowAncestor(this),currentCard));
        options.add(imageButton);
        finishCombo.getAccessibleContext().setAccessibleName("Price check finish");
        conditionCombo.getAccessibleContext().setAccessibleName("Price check condition");
        finishCombo.addActionListener(e -> updatePrices());conditionCombo.addActionListener(e -> updatePrices());
        details.add(options,BorderLayout.CENTER);
        ResponsiveGrid prices=new ResponsiveGrid(4,125,10);
        prices.add(priceTile("Market (NM)",marketLabel));prices.add(priceTile("Store price",priceLabel));
        prices.add(priceTile("Store credit",creditLabel));prices.add(priceTile("Check offer",checkLabel));
        JPanel priceBlock=AppTheme.transparent(new BorderLayout(0,6));
        priceBlock.add(prices,BorderLayout.CENTER);priceBlock.add(comparisonRow,BorderLayout.SOUTH);
        details.add(priceBlock,BorderLayout.SOUTH);add(details,BorderLayout.CENTER);
        JPanel notes=AppTheme.transparent(new BorderLayout(0,3));notes.add(evidenceLabel,BorderLayout.NORTH);notes.add(statusLabel,BorderLayout.SOUTH);
        add(notes,BorderLayout.SOUTH);
        clearPrices();

        inputField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { inputChanged(); }
            public void removeUpdate(DocumentEvent e) { inputChanged(); }
            public void changedUpdate(DocumentEvent e) { inputChanged(); }
        });
        var bindings=getInputMap(WHEN_IN_FOCUSED_WINDOW);
        bindings.put(KeyStroke.getKeyStroke(KeyEvent.VK_F2,0),"searchPriceCheck");
        bindings.put(KeyStroke.getKeyStroke(KeyEvent.VK_F,InputEvent.CTRL_DOWN_MASK),"searchPriceCheck");
        getActionMap().put("searchPriceCheck",new AbstractAction() {
            public void actionPerformed(ActionEvent e) { openNameSearch(); }
        });
        com.cardpricer.pricing.TcgConditionPrices.shared().onLoaded(() -> SwingUtilities.invokeLater(() -> { if (currentCard!=null && isShowing()) updatePrices(); }));
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED)!=0) {
                if (!isShowing()) cancelLookup();
                else if (currentCard!=null) updatePrices();
            }
        });
    }

    @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE,getPreferredSize().height); }
    @Override public void removeNotify() { cancelLookup();super.removeNotify(); }

    private static JPanel priceTile(String title,JLabel amount) {
        JPanel panel=AppTheme.transparent(new BorderLayout(0,5));
        panel.add(AppTheme.mutedLabel(title),BorderLayout.NORTH);
        amount.setFont(AppTheme.FONT_HEADING.deriveFont(21f));panel.add(amount,BorderLayout.CENTER);
        return panel;
    }

    private void inputChanged() {
        if (settingInput) return;
        debounce.stop();
        if (!submittedLookup) lookup.cancel();
        String text=inputField.getText().trim();
        if (typedCode(text)!=null) { statusLabel.setText("Looking up card...");debounce.restart(); }
        else statusLabel.setText(text.isEmpty() ? "Enter a code, or press F2 to search by name." : "Press Enter or F2 to search by name.");
    }

    private void checkInput(boolean clearLine) {
        debounce.stop();
        if (inputField.getText().isBlank()) {inputField.requestFocusInWindow();return;}
        if (clearLine && currentCard!=null && inputField.getText().equals(displayedInput)) {
            cancelLookup();setInput("");inputField.requestFocusInWindow();return;
        }
        if (typedCode(inputField.getText())==null) openNameSearch(clearLine);else lookupCode(clearLine);
    }

    private static ParsedCode typedCode(String text) {
        return CardCodeParser.parse(CardCodeParser.splitCondition(text)[0]);
    }

    private void lookupCode() { lookupCode(false); }

    private void lookupCode(boolean clearLine) {
        String typed=inputField.getText();
        ParsedCode code=typedCode(typed);
        if (code==null) return;
        String condition=CardCodeParser.splitCondition(typed)[1];
        cancelLookup();submittedLookup=clearLine;statusLabel.setText("Looking up card...");
        lookup.lookup(code,card -> {
            submittedLookup=false;
            if (clearLine) showCard(card,code.finish);
            else {
                displayCard(card,code.finish);
                if (!condition.isEmpty()) { setInput(inputField.getText()+" "+condition.toLowerCase(java.util.Locale.ROOT));displayedInput=inputField.getText(); }
            }
            if (!condition.isEmpty()) conditionCombo.setSelectedItem(condition);
        },failure -> {
            submittedLookup=false;
            if (clearLine && inputField.getText().isEmpty()) setInput(typed); // keep a mistyped code to correct
            if (currentCard==null) {
                clearPrices();nameLabel.setText("Card not found");printingLabel.setText("Check the code or use Search name (F2).");
            }
            statusLabel.setText("Lookup failed for "+CardCodeParser.format(code)+". "
                    +(currentCard==null ? "Check the code and try again." : "Showing the last card's prices."));
        });
        if (clearLine) {setInput("");inputField.requestFocusInWindow();}
    }

    /** F2 and the button behave like Enter: the card stays on screen and the line is empty for the next search. */
    private void openNameSearch() { openNameSearch(true); }

    private void openNameSearch(boolean clearLine) {
        cancelLookup();
        String text=inputField.getText().trim();
        Selection selected=nameSearch.apply(typedCode(text)==null ? text : "");
        if (selected!=null && selected.card()!=null) {
            displayCard(selected.card(),selected.finish()==null ? "" : selected.finish());
            conditionCombo.setSelectedItem(selected.condition());
            if (clearLine) setInput("");
        }
        else if (currentCard==null) statusLabel.setText("Select a card or enter a code to check its price.");
        inputField.requestFocusInWindow();
    }

    void displayCard(Card card,String finish) {
        cancelLookup();
        setInput(CardCodeParser.format(new ParsedCode(card.getSetCode(),card.getCollectorNumber(),finish)));
        showCard(card,finish);
        displayedInput=inputField.getText();
    }

    private void setInput(String text) {
        settingInput=true;
        try {inputField.setText(text);}
        finally {settingInput=false;}
    }

    private void showCard(Card card,String finish) {
        finish=com.cardpricer.catalog.CardSearchService.printedFinish(card,finish);
        displayedInput=null;
        currentCard=card;
        nameLabel.setText(card.getName());nameLabel.setToolTipText(card.getName());
        printingLabel.setText(card.getSetCode().toUpperCase(java.util.Locale.ROOT)+" #"+card.getCollectorNumber()
                +"  •  "+(card.getRarity()==null ? "" : card.getRarity()));
        conditionCombo.setSelectedItem("NM");
        for(int i=0;i<FINISH_CODES.length;i++)if(FINISH_CODES[i].equalsIgnoreCase(finish))finishCombo.setSelectedIndex(i);
        com.cardpricer.pricing.TcgConditionPrices.shared().prefetch(card);
        finishCombo.setEnabled(true);conditionCombo.setEnabled(true);imageButton.setEnabled(card.getImageUrl()!=null);updatePrices();
        scrollRectToVisible(new Rectangle(0,0,getWidth(),getHeight()));
    }

    private void updatePrices() {
        if (currentCard==null) return;
        String finish=FINISH_CODES[finishCombo.getSelectedIndex()];
        if (!TradeEntryPresenter.hasPrice(currentCard,finish)) {
            for(var label:new JLabel[]{marketLabel,priceLabel,creditLabel,checkLabel})label.setText("N/A");
            showEvidence(finish);showComparison(finish,null);
            statusLabel.setText("No price for this finish. " + com.cardpricer.pricing.CardKingdomPrices.shared().suggestion(currentCard,finish));return;
        }
        BigDecimal market=switch(finish) {
            case "E" -> currentCard.getEtchedPriceAsBigDecimal();
            case "F","S" -> currentCard.getFoilPriceAsBigDecimal();
            default -> currentCard.getPriceAsBigDecimal();
        };
        var quote=conditions.quote(currentCard,finish,(String)conditionCombo.getSelectedItem(),market);
        BigDecimal value=quote.value();
        rates.refreshFromPublished();
        var offer=rates.computePayout(currentCard.getSetCode(),currentCard.getCollectorNumber(),currentCard.getName(),value);
        showEvidence(finish);showComparison(finish,market);
        if (quote.basis()!=com.cardpricer.pricing.ConditionPricing.Basis.NEAR_MINT) {
            evidenceLabel.setText((quote.flagged() ? "\u26A0 " : "")+evidenceLabel.getText()+" • "+quote.note());
            evidenceLabel.setToolTipText(evidenceLabel.getToolTipText().replace("</div></html>","<br><br><b>Condition price</b><br>"+quote.note()+"</div></html>"));
        }
        marketLabel.setText(money(market));priceLabel.setText(money(value));creditLabel.setText(money(offer.creditPayout()));checkLabel.setText(money(offer.checkPayout()));
        statusLabel.setText(com.cardpricer.util.SecretLair.needsLookUp(currentCard,finish) ? "Look up price. " + com.cardpricer.pricing.CardKingdomPrices.shared().suggestion(currentCard,finish)
                : (currentCard.isCardKingdomPrice(finish) ? "Card Kingdom price • " : "")+"Per card • "+conditionCombo.getSelectedItem()+" • "+finishCombo.getSelectedItem());
    }

    /** Where the market price comes from and how far to trust it; the full reasons are in the tooltip. */
    private void showEvidence(String finish) {
        var evidence=com.cardpricer.pricing.PriceEvidence.of(currentCard,finish,false);
        evidenceLabel.setText((evidence.warns() ? "\u26A0 " : "")+evidence.summary());
        evidenceLabel.setToolTipText("<html><div style='width:280px'>"+evidence.html()+"</div></html>");
    }
    /** Scryfall, TCGplayer and Card Kingdom prices for the chosen finish and condition, side by side. */
    private void showComparison(String finish,BigDecimal market) {
        comparisonRow.removeAll();
        var entries=PriceComparison.build(currentCard,finish,(String)conditionCombo.getSelectedItem(),market,
                TcgConditionPrices.shared(),CardKingdomPrices.shared());
        for(var entry:entries) {
            JLabel label=new JLabel("<html><span style='color:gray'>"+entry.label()+"</span>&nbsp; <b>"+entry.text()+"</b></html>");
            label.setFont(label.getFont().deriveFont(12f));
            label.setToolTipText(entry.tooltip());
            comparisonRow.add(label);
        }
        comparisonRow.revalidate();comparisonRow.repaint();
    }
    private static String money(BigDecimal value) { return String.format(java.util.Locale.ROOT,"$%.2f",value); }
    private void clearPrices() {
        for(var label:new JLabel[]{marketLabel,priceLabel,creditLabel,checkLabel})label.setText("—");
        finishCombo.setEnabled(false);conditionCombo.setEnabled(false);
        evidenceLabel.setText(" ");evidenceLabel.setToolTipText(null);
        comparisonRow.removeAll();comparisonRow.revalidate();comparisonRow.repaint();
    }
    private void cancelLookup() {debounce.stop();lookup.cancel();submittedLookup=false;}
}
