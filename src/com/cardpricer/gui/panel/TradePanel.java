package com.cardpricer.gui.panel;

import com.cardpricer.gui.HelpButton;
import com.cardpricer.gui.ShortcutHelpDialog;
import com.cardpricer.gui.dialog.CardSearchDialog;
import com.cardpricer.gui.dialog.PasteImportDialog;
import com.cardpricer.gui.dialog.PriceCheckDialog;
import com.cardpricer.gui.panel.trade.PaymentTypePanel;
import com.cardpricer.gui.panel.trade.PriceInputDialog;
import com.cardpricer.gui.panel.trade.TradeSummaryPanel;
import com.cardpricer.gui.panel.trade.TradeTableView;
import com.cardpricer.model.Card;
import com.cardpricer.model.ParsedCode;
import com.cardpricer.model.TradeItem;
import com.cardpricer.service.BuyRateService;
import com.cardpricer.service.PricingService;
import com.cardpricer.service.ScryfallApiService;
import com.cardpricer.service.ScryfallCatalogService;
import com.cardpricer.service.TradeReceivingExportService;
import com.cardpricer.service.TradeSessionService;
import com.cardpricer.util.AppTheme;
import com.cardpricer.util.CardCodeParser;
import com.cardpricer.util.CardConstants;
import com.cardpricer.util.VintageUtil;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Quick-entry panel for receiving cards from trades and purchases.
 *
 * <p>Cards are entered via a code field using the formats:
 * <ul>
 *   <li>{@code TDM 3} — normal finish</li>
 *   <li>{@code TDM 3f} — foil finish</li>
 *   <li>{@code TDM 3e} — etched finish</li>
 *   <li>{@code PIP 882s} — surge foil finish</li>
 *   <li>{@code PEOE 210sf} — foil of promo collector number 210s</li>
 *   <li>{@code PLST ARB 1} — The List reprint</li>
 *   <li>{@code misc} or {@code MTG misc} — manual entry with custom name and price</li>
 * </ul>
 *
 * <p>Prices are fetched from the Scryfall API, rounded via {@link com.cardpricer.service.PricingService},
 * and can be exported to a POS CSV file or saved as a plain-text trade receipt.
 * Keyboard shortcuts: {@code Ctrl+F}/{@code F2} = search by name, {@code Numpad +} = duplicate row,
 * {@code Ctrl+Z} = undo last add, {@code F1} = shortcut help.
 */
public class TradePanel extends JPanel {

    // Help dialog content
    private static final String   HELP_TITLE = "Trade Panel — Help";
    private static final String[] HELP_COLS  = {"Shortcut / Code", "Description"};
    private static final String[][] HELP_ROWS = {
        {"--- Keyboard Shortcuts", ""},
        {"Enter",          "Add card from the code field"},
        {"+ / Numpad +",   "Duplicate the selected row"},
        {"Ctrl+Z",         "Undo the last added card"},
        {"Ctrl+F / F2",    "Search for a card by name"},
        {"/",              "Jump to card code field"},
        {"Ctrl+Space",              "Quick price check (floats alongside trade)"},
        {"Ctrl+L / [Paste List]",   "Paste a list of card codes to import at once"},
        {"F4 / [Vintage]", "Show vintage set code reference"},
        {"F1 / [?]",       "Show this help dialog"},
        {"Alt+1 ... Alt+5", "Table focused: set selected rows to NM, LP, MP, HP, DMG"},
        {"--- Code Formats", ""},
        {"TDM 3",          "Normal finish (set code + number)"},
        {"TDM 3f",         "Foil finish"},
        {"TDM 3e",         "Etched finish"},
        {"PIP 882s",       "Surge foil — use the surge printing's collector number"},
        {"40K 129s",       "40K surge foil (looks up collector 129★)"},
        {"WAR 13jf",       "Japanese alternate-art foil (WAR 13j for nonfoil)"},
        {"PTHS 180*f",     "Use * for a star collector number; add f for foil"},
        {"PEOE 219sf",     "Promo 219s, foil (also PEOE 219s F)"},
        {"PEOE 219pf",     "Promo 219p, foil"},
        {"PLST ARB 1",     "The List card (PLST + original set + number)"},
        {"misc / MTG misc", "Manual entry — prompts for name & price"},
    };

    private final ScryfallApiService apiService;
    private final PricingService pricingService = new PricingService();
    private final BuyRateService buyRateService = new BuyRateService();
    private int lastKnownBuyRateGen = BuyRateService.getSaveGeneration();

    private java.util.UUID draftId = java.util.UUID.randomUUID();
    private long draftRevision;
    private Long editingRevision;
    private long draftChangeGeneration;
    private final JLabel draftSaveStatus = new JLabel("No active draft");
    private final java.util.Map<java.util.UUID, com.cardpricer.model.TradeLine> savedLines = new java.util.HashMap<>();
    private final JLabel editingLabel = new JLabel();
    private final JButton cancelEditButton = new JButton("Cancel edit");
    private long draftGeneration;
    private long previewGeneration;
    private com.cardpricer.gui.panel.trade.TradeEntryPresenter entryPresenter;
    private boolean batchingCards;
    private JComboBox<String> workingConditionCombo;
    /** The code whose condition "New cards" is showing, from a name search or typed after it; another code goes back to NM. */
    private String conditionCode;
    private boolean conditionTyped;
    private javax.swing.Timer syncTimer;
    private final JLabel syncStatusLabel = new JLabel("Trades saved locally; shared sync starts in the background.");
    private List<TradeItem> receivedCards;
    private List<String> cardConditions; // Track condition for each card
    private boolean isRefreshingSummary = false;

    // Input field
    private JTextField cardCodeField;
    private JLabel cardPreviewLabel;

    // Table
    private TradeTableView tableView;
    private JTable cardTable;
    private com.cardpricer.gui.panel.trade.TradeTableModel tableModel;

    // Summary and payment sub-panels
    private final TradeSummaryPanel summaryPanel = new TradeSummaryPanel();
    private final JLabel flagsLabel = new JLabel();
    private final JButton nextFlagButton = new JButton("Next");
    private final JPanel flagsRow = AppTheme.transparent(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private java.util.List<com.cardpricer.gui.panel.trade.TradeFlags.Flag> flaggedRows = java.util.List.of();
    private PaymentTypePanel paymentTypePanel;
    private JPanel entryTop;
    private JPanel entryWorkspace;
    private JPanel customerFields;
    private JToggleButton detailsToggle;
    private Boolean detailsExpandedOverride;

    // Trade info fields
    private JTextField traderNameField;
    private JTextField customerNameField;
    private JTextField driversLicenseField;
    private JTextField checkNumberField;

    // Preview card
    private Card previewCard;
    private String lastPreviewCode; // Track what code the preview is showing
    private String previewFinish;
    /** Stores the raw set code from the user's input (e.g. "plst") to distinguish
     *  PLST entries so the table can show "PLST ARB 1" while saving "ARB 1". */
    private String previewOriginalSetCode = "";

    private String lastSavedTxtPath = null;
    private JButton saveExportBtn;

    // ── Feature: Autosave ─────────────────────────────────────────────────────
    private Timer autosaveTimer;

    // ── Feature: Undo ────────────────────────────────────────────────────────
    private TradeItem lastAddedItem = null;
    private int lastAddedRow = -1;
    private JButton undoBtn;

    /**
     * Constructs the Trade Receiving panel, initialises all sub-panels and UI components,
     * and registers global keyboard shortcuts (Numpad+, Ctrl+Z, F1).
     */
    public TradePanel() {
        this.apiService = new ScryfallApiService();
        entryPresenter=new com.cardpricer.gui.panel.trade.TradeEntryPresenter(ScryfallCatalogService.getInstance(),apiService);
        // Rows priced by percentage while TCGplayer's prices were still downloading are re-priced when they arrive.
        com.cardpricer.service.TcgConditionPrices.shared().onLoaded(() -> SwingUtilities.invokeLater(() -> {
            if (tableModel != null && tableModel.requoteFlagged()) refreshSummary();
        }));


        // paymentTypePanel must be initialised before createInputPanel() is called
        paymentTypePanel = new PaymentTypePanel(this::onPaymentSelectionChanged);

        setLayout(new BorderLayout(12, 8));
        setBorder(new EmptyBorder(14, 20, 12, 20));
        JPanel header = AppTheme.transparent(new BorderLayout(12, 0));
        header.add(AppTheme.panelHeader("Trades", "Receive and price trade-ins"), BorderLayout.CENTER);
        detailsToggle = new JToggleButton("Customer details");
        detailsToggle.setToolTipText("Show team member, customer, identification and check fields");
        detailsToggle.addActionListener(e -> {
            detailsExpandedOverride = detailsToggle.isSelected(); revalidate(); repaint();
        });
        JPanel headerActions = AppTheme.transparent(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        headerActions.add(detailsToggle); header.add(headerActions, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel topWrapper = new JPanel(new BorderLayout(0, 10));
        topWrapper.add(createInputPanel(), BorderLayout.CENTER);

        JPanel lowerPanel = new JPanel(new BorderLayout(10, 10));
        lowerPanel.add(createTablePanel(), BorderLayout.CENTER);

        JScrollPane entryScroll = com.cardpricer.gui.ScrollablePage.wrap(topWrapper);
        entryScroll.setBorder(BorderFactory.createEmptyBorder());
        entryScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        entryScroll.getVerticalScrollBar().setUnitIncrement(24);
        entryScroll.setMinimumSize(new Dimension(0, 100));
        entryTop = topWrapper;
        entryWorkspace = new JPanel(new BorderLayout(0, 10)) {
            @Override public void doLayout() {
                int preferred = entryTop.getPreferredSize().height;
                int tableSpace = com.formdev.flatlaf.util.UIScale.scale(160);
                int height = Math.max(60, Math.min(preferred, getHeight() - tableSpace - 10));
                entryScroll.setPreferredSize(new Dimension(getWidth(), height));
                super.doLayout();
            }
        };
        entryWorkspace.add(entryScroll, BorderLayout.NORTH);
        entryWorkspace.add(lowerPanel, BorderLayout.CENTER);
        add(entryWorkspace, BorderLayout.CENTER);
        JButton retryExports = AppTheme.secondaryButton("Retry exports");
        retryExports.setFont(AppTheme.FONT_SMALL);
        retryExports.setMargin(new Insets(4, 10, 4, 10));
        syncStatusLabel.setFont(AppTheme.FONT_SMALL);
        syncStatusLabel.setForeground(AppTheme.muted());
        retryExports.addActionListener(e -> retryPendingExports());
        JPanel bottom = new JPanel(new BorderLayout(8, 4));
        JPanel syncRow = new JPanel(new BorderLayout(8, 0));
        syncRow.add(syncStatusLabel, BorderLayout.CENTER);
        syncRow.add(retryExports, BorderLayout.EAST);
        bottom.add(syncRow, BorderLayout.NORTH);
        bottom.add(createBottomPanel(), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        // Numpad + duplicates the most recently selected row from anywhere in the panel
        InputMap panelIM = getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap panelAM = getActionMap();
        panelIM.put(KeyStroke.getKeyStroke(KeyEvent.VK_ADD, 0), "globalDuplicate");
        panelAM.put("globalDuplicate", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                // keyTyped handles '+' when the code field has focus; skip here to avoid double-fire
                if (!cardCodeField.isFocusOwner()) {
                    duplicateSelectedCard();
                }
            }
        });

        // Ctrl+Z → undo last added card
        panelIM.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), "globalUndo");
        panelAM.put("globalUndo", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                undoLastCard();
            }
        });

        // F1 → shortcut help dialog
        panelIM.put(KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0), "showHelp");
        panelAM.put("showHelp", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                ShortcutHelpDialog.show(SwingUtilities.getWindowAncestor(TradePanel.this),
                        HELP_TITLE, HELP_COLS, HELP_ROWS);
            }
        });

        // F4 → vintage set reference dialog
        panelIM.put(KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0), "showVintage");
        panelAM.put("showVintage", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                com.cardpricer.gui.panel.trade.VintageReferenceDialog.show(getParentWindow());
            }
        });

        // / → jump to card code field
        panelIM.put(KeyStroke.getKeyStroke('/'), "focusCodeField");
        panelAM.put("focusCodeField", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                cardCodeField.requestFocusInWindow();
            }
        });

        // Ctrl+Space → quick price check dialog
        panelIM.put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK), "priceCheck");
        panelAM.put("priceCheck", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                PriceCheckDialog.show(SwingUtilities.getWindowAncestor(TradePanel.this),
                        (card, finish) -> addFetchedCard(card, finish, card.getSetCode()));
            }
        });

        // Ctrl+L → paste import dialog
        panelIM.put(KeyStroke.getKeyStroke(KeyEvent.VK_L, InputEvent.CTRL_DOWN_MASK), "pasteImport");
        panelAM.put("pasteImport", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showPasteImportDialog();
            }
        });

        SwingUtilities.invokeLater(() -> cardCodeField.requestFocusInWindow());

        // F5: offer crash-recovery restore, then start 60-second autosave timer
        SwingUtilities.invokeLater(this::offerSessionRestore);
        autosaveTimer = new Timer(2_000, e -> { try { performAutosave(); } catch(RuntimeException ignored) { /* Visible save status retains the error. */ } });
        autosaveTimer.setRepeats(false);
        autosaveTimer.start();
        syncTimer=new Timer(30_000,e -> {
            com.cardpricer.service.TaskCoordinator.submit(buyRateService::pollSharedFolder);
            TradeReceivingExportService.syncMissingToSharedFolder();
            syncStatusLabel.setText("Rates: "+buyRateService.getSyncStatus()+"; trades: "+TradeReceivingExportService.getSharedSyncStatus());
        });
        syncTimer.start();
        javax.swing.event.DocumentListener draftChanged=new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { markDraftChanged(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { markDraftChanged(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { markDraftChanged(); }
        };
        for (JTextField field: new JTextField[]{traderNameField,customerNameField,driversLicenseField,checkNumberField})
            field.getDocument().addDocumentListener(draftChanged);
        paymentTypePanel.onPaymentEdited(this::markDraftChanged);

        // Reload buy rates when this panel becomes visible (Preferences or shared file may have changed)
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !isShowing()) {
                tableView.hideCardImage();
            }
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                com.cardpricer.service.TaskCoordinator.submit(buyRateService::pollSharedFolder);
                int gen = BuyRateService.getSaveGeneration();
                if (gen != lastKnownBuyRateGen) {
                    lastKnownBuyRateGen = gen;
                    buyRateService.refreshFromPublished();
                    tableModel.invalidatePayouts();
                    refreshSummary();
                }
            }
        });
    }

    // -------------------------------------------------------------------------
    // Payment selection callback
    // -------------------------------------------------------------------------

    /** The driver's license and check number are locked unless the payout includes a check. */
    private void setCheckFieldsEnabled(boolean enabled) {
        checkNumberField.setEnabled(enabled);
        driversLicenseField.setEnabled(enabled);
        driversLicenseField.putClientProperty("JTextField.placeholderText", enabled ? "Required for checks" : "Locked: checks only");
        driversLicenseField.repaint();
    }

    /** Called by PaymentTypePanel whenever the payout selection changes. */
    private void onPaymentSelectionChanged() {
        String type = paymentTypePanel.getPaymentType();
        boolean needsCheck = "check".equals(type) || "partial".equals(type);
        if (needsCheck) detailsExpandedOverride = true;
        setCheckFieldsEnabled(needsCheck);
        if (!needsCheck) {
            checkNumberField.setText("");
            driversLicenseField.setText("");
        }
        if (saveExportBtn != null) {
            saveExportBtn.setText(editingRevision!=null ? "Save changes" : "inventory".equals(type) ? "Confirm trade" : "Save & export");
        }
        resizeEntryArea();
        refreshSummary();
    }

    @Override public void doLayout() {
        if (customerFields != null) {
            boolean compact = getHeight() < 650;
            boolean filled = !traderNameField.getText().isBlank() || !customerNameField.getText().isBlank()
                    || !driversLicenseField.getText().isBlank() || !checkNumberField.getText().isBlank();
            boolean expanded = detailsExpandedOverride != null ? detailsExpandedOverride : !compact || filled;
            customerFields.setVisible(expanded); detailsToggle.setSelected(expanded);
            summaryPanel.setCompact(compact);
        }
        super.doLayout();
    }

    /** Expand for split tender when space permits; compact windows can scroll the form. */
    private void resizeEntryArea() {
        if (entryWorkspace != null) { entryWorkspace.revalidate(); entryWorkspace.repaint(); }
    }

    // -------------------------------------------------------------------------
    // Panel construction
    // -------------------------------------------------------------------------

    private JPanel createInputPanel() {
        JPanel panel = AppTheme.surface(new BorderLayout(0, 10), 12);
        JPanel tradeInfoPanel = AppTheme.transparent(new BorderLayout(0, 10));
        JPanel fields = new com.cardpricer.gui.ResponsiveGrid(4, 190, 12);
        customerFields = fields;
        traderNameField = new JTextField(10);
        customerNameField = new JTextField(10);
        driversLicenseField = new JTextField(10);
        checkNumberField = new JTextField(10);
        fields.add(labeledField("Team member", traderNameField, "Your name"));
        fields.add(labeledField("Customer", customerNameField, "Customer name"));
        fields.add(labeledField("Driver's license", driversLicenseField, ""));
        fields.add(labeledField("Check number", checkNumberField, "Check no."));
        setCheckFieldsEnabled(false);
        tradeInfoPanel.add(fields, BorderLayout.SOUTH);
        JPanel payment = AppTheme.transparent(new BorderLayout(14, 0));
        payment.add(AppTheme.mutedLabel("Payout method"), BorderLayout.WEST);
        payment.add(paymentTypePanel, BorderLayout.CENTER);
        tradeInfoPanel.add(payment, BorderLayout.CENTER);
        panel.add(tradeInfoPanel, BorderLayout.SOUTH);

        // Middle: Input field
        JPanel inputPanel = new JPanel(new BorderLayout(10, 5));

        JLabel instructionLabel = AppTheme.mutedLabel("Enter to add  ·  F foil  ·  E etched  ·  S surge  ·  misc / MTG misc for a custom item");
        instructionLabel.setToolTipText("Examples: TDM 3, TDM 3f, PLST ARB 1. Ctrl+F or F2 searches by name.");
        inputPanel.setOpaque(false);
        cardCodeField = new JTextField();
        cardCodeField.setFont(AppTheme.FONT_BODY.deriveFont(16f));
        // Height follows the font and margins; a fixed 36px clipped descenders with wider fallback fonts.
        cardCodeField.setPreferredSize(new Dimension(260, Math.max(36, cardCodeField.getPreferredSize().height)));
        cardCodeField.putClientProperty("JTextField.placeholderText", "Set + collector number, e.g. TDM 3");
        cardCodeField.setToolTipText("40K 129s: surge foil; WAR 13jf: Japanese alternate-art foil; use * instead of ★.");
        cardCodeField.putClientProperty("JTextField.leadingIcon", new com.cardpricer.gui.AppIcon(com.cardpricer.gui.AppIcon.Kind.SEARCH));
        cardCodeField.setToolTipText(instructionLabel.getToolTipText());
        JButton addCardButton = AppTheme.primaryButton("Add card");
        addCardButton.setIcon(new com.cardpricer.gui.AppIcon(com.cardpricer.gui.AppIcon.Kind.PLUS, 17));
        addCardButton.addActionListener(e -> fetchPreviewAndAdd());
        inputPanel.add(addCardButton, BorderLayout.EAST);
        workingConditionCombo = new JComboBox<>(CardConstants.CONDITIONS);
        workingConditionCombo.setToolTipText("Condition for the next card added from the code field. Goes back to NM after each card.");
        JPanel workingConditionPanel = AppTheme.transparent(new FlowLayout(FlowLayout.LEFT, 4, 0));
        workingConditionPanel.add(AppTheme.mutedLabel("New cards:"));
        workingConditionPanel.add(workingConditionCombo);
        cardCodeField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(TradePanel.this::followTypedCondition); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(TradePanel.this::followTypedCondition); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) {}
        });
        inputPanel.add(workingConditionPanel, BorderLayout.WEST);

        cardCodeField.addKeyListener(new KeyAdapter() {
            /** Ignores the release of an Enter that was pressed in a dialog that has just closed. */
            private boolean enterPressed;

            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) enterPressed = true;
            }

            @Override
            public void keyTyped(KeyEvent e) {
                if (e.getKeyChar() == '+') {
                    e.consume(); // prevent '+' from being inserted into the field
                    duplicateSelectedCard();
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (!enterPressed) return;
                    enterPressed = false;
                    // Format first, then search and add
                    String input = cardCodeField.getText();
                    String[] split = CardCodeParser.splitCondition(input);
                    ParsedCode parsed = CardCodeParser.parse(split[0]);
                    if (parsed != null) {
                        String formatted = CardCodeParser.format(parsed);
                        cardCodeField.setText(split[1].isEmpty() ? formatted : formatted + " " + split[1].toLowerCase(java.util.Locale.ROOT));
                    }

                    // A preview of exactly this code and finish can be added without another lookup
                    if (previewCard != null && parsed != null
                            && CardCodeParser.format(parsed).equals(lastPreviewCode)) {
                        submitPreview();
                    } else {
                        fetchPreviewAndAdd();
                    }
                } else if ((e.getKeyCode() == KeyEvent.VK_F && e.isControlDown()) ||
                        e.getKeyCode() == KeyEvent.VK_F2) {
                    // Ctrl+F or F2 to open search dialog
                    openSearchDialog();
                } else {
                    schedulePreview();
                }
            }
        });

        inputPanel.add(cardCodeField, BorderLayout.CENTER);

        JPanel entrySection = AppTheme.transparent(new BorderLayout(0, 5));
        entrySection.add(inputPanel, BorderLayout.NORTH);
        panel.add(entrySection, BorderLayout.NORTH);

        // Bottom: Preview
        cardPreviewLabel = AppTheme.mutedLabel("Card details appear here as you type.");
        cardPreviewLabel.setFont(AppTheme.FONT_SMALL);
        cardPreviewLabel.setBorder(new EmptyBorder(0, 0, 0, 0));
        entrySection.add(cardPreviewLabel, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel labeledField(String label, JTextField field, String placeholder) {
        JPanel group = AppTheme.transparent(new BorderLayout(0, 6));
        JLabel caption = AppTheme.mutedLabel(label); caption.setLabelFor(field);
        field.putClientProperty("JTextField.placeholderText", placeholder);
        group.add(caption, BorderLayout.NORTH); group.add(field, BorderLayout.CENTER);
        return group;
    }

    private JPanel createTablePanel() {
        tableModel = new com.cardpricer.gui.panel.trade.TradeTableModel();
        workingConditionCombo.setSelectedItem(tableModel.getWorkingCondition());
        workingConditionCombo.addActionListener(e -> {
            String chosen = (String) workingConditionCombo.getSelectedItem();
            if (chosen != null && !chosen.equals(tableModel.getWorkingCondition())) tableModel.setWorkingCondition(chosen);
            cardCodeField.requestFocusInWindow();
        });
        receivedCards = tableModel.items(); cardConditions = tableModel.conditions();

        cardTable = new com.cardpricer.gui.EmptyStateTable(tableModel, "Your next trade starts here", "Add a card code above, search by name, or paste a list.");
        tableView = new TradeTableView(cardTable, tableModel, new TradeTableView.Host() {
            @Override public Window window() { return getParentWindow(); }
            @Override public void focusCodeField() { cardCodeField.requestFocusInWindow(); }
            @Override public void duplicateSelected() { duplicateSelectedCard(); }
            @Override public void openSearch() { openSearchDialog(); }
            @Override public void removeSelected() { removeSelectedCards(); }
            @Override public void changeRate() { showChangeRateDialog(); }
            @Override public void selectAll(boolean selected) { selectAllCards(selected); }
            @Override public boolean ensureFinishPrice(TradeItem item, String finish) {
                return TradePanel.this.ensureFinishPrice(item, finish);
            }
        });

        tableModel.addTableModelListener(e -> {
            if (e.getColumn() == 3 || e.getColumn() == 4 || e.getColumn() == 5 || e.getColumn() == 7 || e.getColumn() == 8) refreshSummary();
            if (!isRefreshingSummary && autosaveTimer != null && e.getColumn()!=0) markDraftChanged();
        });

        return tableView;
    }

    private JPanel createBottomPanel() {
        JPanel panel = AppTheme.transparent(new BorderLayout(0, 8));
        JPanel top = AppTheme.transparent(new BorderLayout(0, 4));
        flagsLabel.setForeground(new Color(214, 140, 0));
        nextFlagButton.addActionListener(e -> selectNextFlagged());
        flagsRow.add(flagsLabel); flagsRow.add(nextFlagButton); flagsRow.setVisible(false);
        top.add(flagsRow, BorderLayout.NORTH); top.add(summaryPanel, BorderLayout.CENTER);
        panel.add(top, BorderLayout.NORTH);
        JPanel actions = AppTheme.transparent(new BorderLayout(8, 0));
        JPanel tools = AppTheme.transparent(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 6, 0));
        JButton search = AppTheme.secondaryButton("Search");
        search.setIcon(new com.cardpricer.gui.AppIcon(com.cardpricer.gui.AppIcon.Kind.SEARCH, 16));
        search.setToolTipText("Search by name (Ctrl+F)"); search.addActionListener(e -> openSearchDialog());
        JButton paste = AppTheme.secondaryButton("Paste list"); paste.setToolTipText("Import cards (Ctrl+L)");
        paste.addActionListener(e -> showPasteImportDialog());
        undoBtn = AppTheme.secondaryButton("Undo"); undoBtn.setEnabled(false); undoBtn.setToolTipText("Undo (Ctrl+Z)");
        undoBtn.addActionListener(e -> undoLastCard());
        JButton vintage = AppTheme.secondaryButton("Vintage codes"); vintage.setToolTipText("Vintage reference (F4)");
        vintage.addActionListener(e -> com.cardpricer.gui.panel.trade.VintageReferenceDialog.show(getParentWindow()));
        JButton help = HelpButton.create();
        help.setToolTipText("Keyboard shortcuts (F1)"); help.getAccessibleContext().setAccessibleName("Keyboard shortcuts");
        help.addActionListener(e -> ShortcutHelpDialog.show(SwingUtilities.getWindowAncestor(this), HELP_TITLE, HELP_COLS, HELP_ROWS));
        JButton drafts=AppTheme.secondaryButton("Drafts");
        drafts.addActionListener(e -> {
            if(refuseWhileLookingUp() || !finishCellEdit()) return;
            com.cardpricer.gui.panel.trade.TradeRecoveryPresenter.choose(this,draftId,this::performAutosave,this::resumeDraft);
        });
        JButton park=AppTheme.secondaryButton("Save for later");
        park.addActionListener(e -> {
            if(refuseWhileLookingUp() || !hasUnsavedCards() || !finishCellEdit()) return;
            com.cardpricer.gui.panel.trade.TradeRecoveryPresenter.park(this,draftId,this::performAutosave,()->resetTradeState(false));
        });
        tools.add(search); tools.add(paste); tools.add(undoBtn); tools.add(vintage); tools.add(help); tools.add(drafts); tools.add(park);
        actions.add(tools, BorderLayout.CENTER);
        JPanel approve = AppTheme.transparent(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton clear = AppTheme.dangerButton("Clear"); clear.setToolTipText("Clear all cards"); clear.addActionListener(e -> clearAll());
        saveExportBtn = AppTheme.primaryButton("Save & export");
        saveExportBtn.setIcon(new com.cardpricer.gui.AppIcon(com.cardpricer.gui.AppIcon.Kind.ARROW, 17));
        saveExportBtn.setHorizontalTextPosition(SwingConstants.LEFT);
        saveExportBtn.addActionListener(e -> saveAndExport());
        cancelEditButton.setVisible(false);
        cancelEditButton.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(getParentWindow(),"Discard these edits? The saved trade will stay as it was.",
                    "Cancel edit",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION) clearTradeState();
        });
        approve.add(cancelEditButton); approve.add(clear); approve.add(saveExportBtn); actions.add(approve, BorderLayout.EAST);
        editingLabel.setVisible(false);
        JPanel recoveryStatus=AppTheme.transparent(new BorderLayout(8,0));
        recoveryStatus.add(editingLabel,BorderLayout.CENTER);recoveryStatus.add(draftSaveStatus,BorderLayout.EAST);
        panel.add(recoveryStatus,BorderLayout.SOUTH);
        panel.add(actions, BorderLayout.CENTER);
        summaryPanel.update(BigDecimal.ZERO, 0, paymentTypePanel.getPaymentType(), BigDecimal.ZERO, BigDecimal.ZERO);
        return panel;
    }

    // -------------------------------------------------------------------------
    // Preview
    // -------------------------------------------------------------------------

    private Timer previewTimer;

    private void schedulePreview() {
        entryPresenter.cancel();
        if (previewTimer != null) {
            previewTimer.stop();
        }

        previewTimer = new Timer(com.cardpricer.service.CardSearchService.TYPING_DELAY_MS, e -> fetchPreview());
        previewTimer.setRepeats(false);
        previewTimer.start();
    }

    /** The code in the field without any condition typed after it. */
    private ParsedCode typedCode() {
        return CardCodeParser.parse(CardCodeParser.splitCondition(cardCodeField.getText())[0]);
    }

    private void fetchPreview() {
        ParsedCode parsed=typedCode();
        if (parsed==null) {entryPresenter.cancel();clearPreview();return;}
        String request=CardCodeParser.format(parsed);
        entryPresenter.lookup(parsed,card -> {
            ParsedCode current=typedCode();
            if (current==null || !CardCodeParser.format(current).equals(request))return;
            lastPreviewCode=request;previewOriginalSetCode=parsed.setCode;displayPreview(card,com.cardpricer.service.CardSearchService.printedFinish(card,parsed.finish));
        },failure -> clearPreview());
    }

    /** A card the person has entered and not yet seen in the table. */
    private record Entry(String input, String setCode, String finish, String condition, long generation) {
        Entry printedAs(Card card) {
            return new Entry(input, setCode, com.cardpricer.service.CardSearchService.printedFinish(card, finish), condition, generation);
        }
    }

    private void followTypedCondition() {
        String[] split = CardCodeParser.splitCondition(cardCodeField.getText());
        if (!split[1].isEmpty()) {
            workingConditionCombo.setSelectedItem(split[1]);
            conditionCode = split[0];
            conditionTyped = true;
        } else if (conditionCode != null && (conditionTyped || !sameCode(conditionCode, split[0]))) {
            conditionCode = null;
            workingConditionCombo.setSelectedItem("NM");
        }
    }

    private static boolean sameCode(String first, String second) {
        var a = CardCodeParser.parse(first);
        var b = CardCodeParser.parse(second);
        return a == null || b == null ? first.equalsIgnoreCase(second) : CardCodeParser.format(a).equals(CardCodeParser.format(b));
    }

    /** Takes the code out of the field so the next one can be typed while this one is looked up. */
    private Entry takeEntry(String setCode, String finish) {
        if (previewTimer != null) previewTimer.stop();
        String typedCondition = CardCodeParser.splitCondition(cardCodeField.getText())[1];
        var entry = new Entry(cardCodeField.getText(), setCode, finish,
                typedCondition.isEmpty() ? tableModel.getWorkingCondition() : typedCondition, draftGeneration);
        workingConditionCombo.setSelectedItem("NM"); // a chosen condition is for this card only
        conditionCode = null;
        cardCodeField.setText("");
        clearPreview();
        cardCodeField.requestFocusInWindow();
        return entry;
    }

    private void submitPreview() {
        Card ready = previewCard;
        Entry entry = takeEntry(previewOriginalSetCode, previewFinish);
        boolean[] immediate = {true};
        entryPresenter.submit(ready, card -> deliver(!immediate[0], () -> {
            if (!addCard(card, entry.printedAs(card))) restoreInput(entry);
        }));
        immediate[0] = false;
    }

    /** True while handling a result the person was not waiting on; its dialogs ignore keys still being typed. */
    private boolean guardDialogs;

    private void deliver(boolean arrivedLater, Runnable handling) {
        boolean previous = guardDialogs;
        guardDialogs = arrivedLater;
        try { handling.run(); }
        finally { guardDialogs = previous; }
    }

    private <T> T showGuarded(java.util.function.Supplier<T> dialog) {
        return com.cardpricer.gui.panel.trade.QuietKeyGate.during(guardDialogs, dialog);
    }

    private void warnInvalidPrice() {
        showGuarded(() -> {
            JOptionPane.showMessageDialog(getParentWindow(),
                    "Price must be greater than $0.00", "Invalid Price", JOptionPane.WARNING_MESSAGE);
            return null;
        });
    }

    private void fetchPreviewAndAdd() {
        if (previewTimer != null) previewTimer.stop();
        String input=cardCodeField.getText();
        if (input==null || input.isBlank())return;
        if (input.trim().matches("(?i)(?:misc|mtg\\s+misc)")) {promptForMiscCard();return;}
        String[] split=CardCodeParser.splitCondition(input);
        ParsedCode parsed=CardCodeParser.parse(split[0]);
        // "tdm ugin mp" is a name search with a condition, not a code.
        if (parsed==null && !split[1].isEmpty()) {openSearchDialog(input);return;}
        if (parsed==null) {JOptionPane.showMessageDialog(getParentWindow(),"Use SET NUMBER, with optional F/E/S finish.");return;}
        Entry entry=takeEntry(parsed.setCode,parsed.finish);
        cardPreviewLabel.setText("Loading "+entry.input()+"...");
        entryPresenter.submit(parsed,card -> deliver(true, () -> {
            Entry printed=entry.printedAs(card);
            if (!com.cardpricer.gui.panel.trade.TradeEntryPresenter.hasPrice(card,printed.finish())) promptForManualPriceOnCard(card,printed);
            else if (!addCard(card,printed)) restoreInput(entry);
        }),failure -> deliver(true, () -> {
            if (failure.getMessage()!=null && failure.getMessage().contains("not found"))promptForManualPrice(parsed,entry);
            else {
                showGuarded(() -> { lookupError.accept("Card lookup failed for "+entry.input()+": "+failure.getMessage()); return null; });
                restoreInput(entry);
            }
        }));
    }

    /** Shows a failed lookup; replaced in tests. */
    java.util.function.Consumer<String> lookupError =
            message -> JOptionPane.showMessageDialog(getParentWindow(), message);

    /** Puts an entry that was not added back for correction, unless something newer is being typed. */
    private void restoreInput(Entry entry) {
        if (cardCodeField.getText().isBlank()) {
            cardCodeField.setText(entry.input());
            workingConditionCombo.setSelectedItem(entry.condition());
            cardPreviewLabel.setText("Not added: " + entry.input());
        }
    }

    /** Resets the preview line after an entry, leaving alone whatever is being typed now. */
    private void entryDone() {
        if (cardCodeField.getText().isBlank()) clearPreview();
    }

    /** @return the entered price, or {@code null} if the person cancelled */
    private BigDecimal showPriceInputDialog(String title, String message) {
        return PriceInputDialog.show(getParentWindow(), title, message, guardDialogs);
    }

    private void promptForManualPrice(ParsedCode parsed, Entry entry) {
        BigDecimal price = showPriceInputDialog("Manual Price Entry",
                PriceInputDialog.notFoundMessage(parsed));

        if (price == null) {
            entryDone();
            return;
        }

        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            warnInvalidPrice();
            entryDone();
            return;
        }
        if (entry.generation() != draftGeneration) return;

        String code = parsed.setCode + " " + parsed.collectorNumber;
        if (!parsed.finish.isEmpty()) {
            code += parsed.finish;
        }

        // Add to table with NM condition by default

        // Create a dummy TradeItem to keep receivedCards in sync
        Card miscCard = new Card();
        miscCard.setName("Misc Magic Card");
        miscCard.setSetCode("MISC");
        miscCard.setCollectorNumber("1");
        miscCard.setRarity("common");
        miscCard.setPrice(price.toString());

        TradeItem item = new TradeItem(miscCard, false, 1);
        tableModel.addTrade(item, "NM", price);

        refreshSummary();

        // Auto-highlight and scroll to the newly added row
        int viewRow = cardTable.convertRowIndexToView(tableModel.getRowCount() - 1);
        cardTable.setRowSelectionInterval(viewRow, viewRow);
        cardTable.scrollRectToVisible(cardTable.getCellRect(viewRow, 0, true));

        entryDone();
    }

    /**
     * Prompts user for manual price when card exists but has no price
     */
    private void promptForManualPriceOnCard(Card card, Entry entry) {
        boolean isFoil = "F".equals(entry.finish()) || "E".equals(entry.finish()) || "S".equals(entry.finish());
        BigDecimal price = showPriceInputDialog("Manual Price Entry",
                PriceInputDialog.unlistedPriceMessage(card, entry.finish(),
                        com.cardpricer.service.CardKingdomPrices.shared().suggestion(card, entry.finish())));

        if (price == null) {
            entryDone();
            return;
        }

        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            warnInvalidPrice();
            entryDone();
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
        var entered = com.cardpricer.gui.panel.trade.MiscCardDialog.show(getParentWindow());

        if (entered == null) {
            cardCodeField.setText("");
            clearPreview();
            cardCodeField.requestFocusInWindow();
            return;
        }

        String cardName = entered.name();
        BigDecimal price = entered.price();

        if (cardName.isEmpty()) {
            cardName = "Misc Magic Card";
        }

        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            JOptionPane.showMessageDialog(getParentWindow(),
                    "Price must be greater than $0.00",
                    "Invalid Price",
                    JOptionPane.WARNING_MESSAGE);
            cardCodeField.setText("");
            clearPreview();
            cardCodeField.requestFocusInWindow();
            return;
        }

        // Add to table with NM condition by default

        // Create a dummy TradeItem to keep receivedCards in sync
        Card miscCard = new Card();
        miscCard.setName(cardName);
        miscCard.setSetCode("MISC");
        miscCard.setCollectorNumber("1");
        miscCard.setRarity("common");
        miscCard.setPrice(price.toString());

        TradeItem item = new TradeItem(miscCard, false, 1);
        tableModel.addTrade(item, "NM", price);

        refreshSummary();

        // Auto-highlight and scroll to the newly added row
        int viewRow = cardTable.convertRowIndexToView(tableModel.getRowCount() - 1);
        cardTable.setRowSelectionInterval(viewRow, viewRow);
        cardTable.scrollRectToVisible(cardTable.getCellRect(viewRow, 0, true));

        cardCodeField.setText("");
        clearPreview();
        cardCodeField.requestFocusInWindow();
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

        text.append(String.format(java.util.Locale.ROOT, " (%s) - $%.2f [%s %s]",
                finishName, roundedPrice, card.getSetCode(), CardCodeParser.capitalize(card.getRarity())));

        if (com.cardpricer.util.SecretLair.needsLookUp(card, finish)) text.append(" — LOOK UP PRICE");
        else if (card.isCardKingdomPrice(finish)) text.append(" — Card Kingdom price");

        cardPreviewLabel.setText(text.toString());
        cardPreviewLabel.setForeground(price.compareTo(BigDecimal.ZERO) > 0 ?
                new Color(0, 120, 0) : Color.RED);
    }

    private void clearPreview() {
        previewCard = null;
        previewFinish = null;
        lastPreviewCode = null;
        previewOriginalSetCode = "";
        cardPreviewLabel.setText("Enter a card code above...");
        cardPreviewLabel.setForeground(UIManager.getColor("Label.foreground"));
    }

    // -------------------------------------------------------------------------
    // Card management
    // -------------------------------------------------------------------------

    /** @return {@code false} if a price or confirmation was declined, so nothing was added */
    private boolean addCard(Card chosen, Entry entry) {
        String finish = entry.finish() == null ? "" : entry.finish();
        boolean isFoil = "F".equals(finish) || "E".equals(finish) || "S".equals(finish);

        // Check if price is available, if not prompt for manual entry
        boolean lookUp = com.cardpricer.util.SecretLair.needsLookUp(chosen, finish);
        if (("F".equals(finish) || "S".equals(finish)) && (lookUp || !chosen.hasFoilPrice())) {
            String finishLabel = "S".equals(finish) ? "surge foil" : "foil";
            BigDecimal price = showPriceInputDialog("Manual Price Entry",
                    lookUp ? chosen.getName() + "\n" + com.cardpricer.util.SecretLair.LOOK_UP + "\nEnter price:"
                            : String.format(java.util.Locale.ROOT, "Card '%s' has no %s price available.\nEnter manual price:",
                            chosen.getName(), finishLabel)
                            + "<br>" + com.cardpricer.service.CardKingdomPrices.shared().suggestion(chosen, finish));
            if (price == null) return false;
            if (price.compareTo(BigDecimal.ZERO) <= 0) {
                warnInvalidPrice();
                return false;
            }
            chosen.setFoilPrice(price.toString());
        } else if ("E".equals(finish) && (lookUp || !chosen.hasEtchedPrice())) {
            BigDecimal price = showPriceInputDialog("Manual Price Entry",
                    lookUp ? chosen.getName() + "\n" + com.cardpricer.util.SecretLair.LOOK_UP + "\nEnter price:"
                            : String.format(java.util.Locale.ROOT, "Card '%s' has no etched price available.\nEnter manual price:",
                            chosen.getName()) + "<br>" + com.cardpricer.service.CardKingdomPrices.shared().suggestion(chosen, finish));
            if (price == null) return false;
            if (price.compareTo(BigDecimal.ZERO) <= 0) {
                warnInvalidPrice();
                return false;
            }
            chosen.setEtchedPrice(price.toString());
        }

        if (!isFoil && !chosen.hasNormalPrice()) {
            BigDecimal price = showPriceInputDialog("Manual Price Entry",
                    String.format(java.util.Locale.ROOT, "Card '%s' has no normal price available.\nEnter manual price:",
                            chosen.getName()) + "<br>" + com.cardpricer.service.CardKingdomPrices.shared().suggestion(chosen, finish));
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
            tableView.hideCardImage();
            if (!com.cardpricer.gui.panel.trade.HighValueDialog.confirm(getParentWindow(), card, roundedPrice, finish, guardDialogs)) {
                return false;
            }
        }


        if (entry.generation() != draftGeneration) return true; // that trade has been cleared
        tableModel.addTradeAtCondition(item, roundedPrice, entry.condition());
        refreshSummary();

        // Track undo state for the card just added
        lastAddedItem = item;
        lastAddedRow  = tableModel.getRowCount() - 1;
        if (undoBtn != null) undoBtn.setEnabled(true);

        // Auto-highlight and scroll to the newly added row
        int viewRow = cardTable.convertRowIndexToView(tableModel.getRowCount() - 1);
        cardTable.setRowSelectionInterval(viewRow, viewRow);
        cardTable.scrollRectToVisible(cardTable.getCellRect(viewRow, 0, true));

        entryDone();
        return true;
    }

    // -------------------------------------------------------------------------
    // Programmatic card additions (PriceCheckDialog / PasteImportDialog)
    // -------------------------------------------------------------------------

    /**
     * Adds a pre-fetched card to the trade table.
     * Used by {@link PriceCheckDialog} and {@link PasteImportDialog}; skips
     * high-value prompts, undo tracking, and code-field clearing since those
     * belong to the manual-entry flow.
     *
     * <p>Asks for a price when the chosen finish has none.
     *
     * @param card            fetched card data
     * @param finishType      finish code: {@code ""} normal, {@code "F"} foil,
     *                        {@code "E"} etched, {@code "S"} surge foil
     * @param originalSetCode original set code as entered (e.g. {@code "plst"} for
     *                        PLST display, or {@code card.getSetCode()} otherwise)
     * @return {@code false} if no price was entered, so the card was not added
     */
    public boolean addFetchedCard(Card card, String finishType, String originalSetCode) {
        finishType = com.cardpricer.service.CardSearchService.printedFinish(card, finishType);
        boolean isFoil = !finishType.isEmpty();
        com.cardpricer.service.CardKingdomPrices.shared().fill(card);

        if (!com.cardpricer.gui.panel.trade.TradeEntryPresenter.hasPrice(card, finishType)
                || com.cardpricer.util.SecretLair.needsLookUp(card, finishType)) {
            BigDecimal price = priceAsker.apply(card, finishType);
            if (price == null || price.signum() <= 0) return false;
            if ("E".equals(finishType)) card.setEtchedPrice(price.toString());
            else if (isFoil) card.setFoilPrice(price.toString());
            else card.setPrice(price.toString());
        }

        TradeItem item = new TradeItem(card, isFoil, 1, finishType);

        String baseCode = "plst".equalsIgnoreCase(originalSetCode)
                ? "PLST " + card.getSetCode() + " " + card.getCollectorNumber()
                : card.getSetCode() + " " + card.getCollectorNumber();

        String code = baseCode;
        if (isFoil) {
            if ("E".equals(finishType)) {
                code += "e";
            } else if ("S".equals(finishType)) {
                code += "s";
            } else {
                code += "f";
            }
        }

        StringBuilder name = new StringBuilder(card.getName());
        if (isFoil) {
            String finishLabel = "E".equals(finishType) ? "Etched"
                    : "S".equals(finishType) ? "Surge Foil" : "Foil";
            name.append(" (").append(finishLabel).append(")");
        }

        BigDecimal roundedPrice = pricingService.applyPricingRules(item.getUnitPrice(), card.getRarity());

        tableModel.addTrade(item, "NM", roundedPrice);

        refreshSummary();

        // Scroll to and select the newly added row
        int viewRow = cardTable.convertRowIndexToView(tableModel.getRowCount() - 1);
        cardTable.setRowSelectionInterval(viewRow, viewRow);
        cardTable.scrollRectToVisible(cardTable.getCellRect(viewRow, 0, true));
        return true;
    }

    /** Returns false if the card has no price in {@code finish} and none was entered. */
    private boolean ensureFinishPrice(TradeItem item, String finish) {
        Card card = item.getCard();
        boolean lookUp = com.cardpricer.util.SecretLair.needsLookUp(card, finish);
        boolean missing = switch (finish) {
            case "E" -> !card.hasEtchedPrice();
            case "F", "S" -> !card.hasFoilPrice();
            default -> !card.hasNormalPrice();
        };
        if (!missing && !lookUp) return true;
        BigDecimal price = priceAsker.apply(card, finish);
        if (price == null) return false;
        if (price.signum() <= 0) {
            JOptionPane.showMessageDialog(getParentWindow(), "Price must be greater than $0.00", "Invalid Price", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        switch (finish) {
            case "E" -> card.setEtchedPrice(price.toString());
            case "F", "S" -> card.setFoilPrice(price.toString());
            default -> card.setPrice(price.toString());
        }
        return true;
    }

    /** Asks for the price of an imported or price-checked card; replaced in tests. */
    java.util.function.BiFunction<Card, String, BigDecimal> priceAsker = this::askForPrice;

    private BigDecimal askForPrice(Card card, String finish) {
        return showPriceInputDialog("Price Needed", PriceInputDialog.neededPriceMessage(card, finish,
                com.cardpricer.service.CardKingdomPrices.shared().suggestion(card, finish)));
    }

    private void showPasteImportDialog() {
        final long generation=draftGeneration;
        PasteImportDialog dlg=new PasteImportDialog(SwingUtilities.getWindowAncestor(this),apiService,results -> {
            if (generation!=draftGeneration) return;
            batchingCards=true;
            List<String> leftOut=new ArrayList<>();
            try { for (var result:results) if (result.ok() && !addFetchedCard(result.card(),result.parsed().finish,result.parsed().setCode))
                leftOut.add(result.card().getName()); }
            finally { batchingCards=false; refreshSummary(); }
            if (!leftOut.isEmpty()) JOptionPane.showMessageDialog(getParentWindow(),
                    "Not added, no price entered:\n\n" + String.join("\n", leftOut), "Cards Left Out", JOptionPane.WARNING_MESSAGE);
        });
        dlg.setVisible(true);
    }

    // -------------------------------------------------------------------------

    /** Removes the most recently added card. Single-level undo. */
    private void undoLastCard() {
        if (lastAddedItem == null) {
            JOptionPane.showMessageDialog(getParentWindow(),
                    "Nothing to undo.", "Undo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int row = tableModel.indexOf(lastAddedItem.getLineId());
        if (row >= 0 && row < tableModel.getRowCount()) {
            tableModel.removeRow(row);
        }
        clearUndoState();
        refreshSummary();
    }

    private void clearUndoState() {
        lastAddedItem = null;
        lastAddedRow  = -1;
        if (undoBtn != null) undoBtn.setEnabled(false);
    }

    /**
     * Duplicates the selected card (adds another copy with same attributes)
     */
    private void duplicateSelectedCard() {
        int row = cardTable.getSelectedRow();
        if (row < 0) {
            return; // No selection
        }

        // Convert view row to model row since table might be sorted
        int modelRow = cardTable.convertRowIndexToModel(row);

        // Get existing card data
        TradeItem existingItem = receivedCards.get(modelRow);
        String condition = (String) tableModel.getValueAt(modelRow, 3);
        Object qtyObj = tableModel.getValueAt(modelRow, 4);
        int qty = (qtyObj instanceof Integer) ? (Integer) qtyObj : Integer.parseInt(qtyObj.toString());
        String unitPrice = (String) tableModel.getValueAt(modelRow, 5);
        String code = (String) tableModel.getValueAt(modelRow, 1);
        String name = (String) tableModel.getValueAt(modelRow, 2);

        // Calculate total
        BigDecimal price = tableModel.priceAt(modelRow);
        BigDecimal total = price.multiply(BigDecimal.valueOf(qty));

        if (qty > TradeItem.MAX_QUANTITY) {
            lookupError.accept("This line is over the " + TradeItem.MAX_QUANTITY + " per line limit. Reduce it before copying.");
            return;
        }

        // Create new TradeItem copy
        TradeItem newItem = new TradeItem(existingItem.getCard(), existingItem.isFoil(), qty, existingItem.getFinishType());
        newItem.setQuantity(qty);
        newItem.setUnitPrice(existingItem.getUnitPrice());
        newItem.setManualOverride(existingItem.getManualCondition(),existingItem.getManualPrice());
        if (existingItem.hasRateOverride()) newItem.setRateOverride(existingItem.getCreditRateOverride(),existingItem.getCheckRateOverride());
        else if (existingItem.isRateReset()) newItem.resetRate();

        // Add to lists

        // Add to table
        tableModel.addTrade(newItem, condition, price);

        refreshSummary();

        // Select the newly added duplicate
        int viewRow = cardTable.convertRowIndexToView(tableModel.getRowCount() - 1);
        cardTable.setRowSelectionInterval(viewRow, viewRow);
        cardTable.scrollRectToVisible(cardTable.getCellRect(viewRow, 0, true));
    }

    /**
     * Selects or deselects all checkboxes
     */
    private void selectAllCards(boolean selected) {
        if (cardTable.isEditing()) cardTable.getCellEditor().cancelCellEditing();
        if (selected) cardTable.selectAll();else cardTable.clearSelection();
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            tableModel.setValueAt(selected, i, 0); // Column 0 is checkbox
        }
    }

    /**
     * Removes all highlighted or checked cards, using model indices even when sorted.
     */
    /** Sets the credit and check percentage for every highlighted or checked card, or returns them to the buy-rate rules. */
    private void showChangeRateDialog() {
        if (cardTable.isEditing() && !cardTable.getCellEditor().stopCellEditing()) return;
        List<Integer> rows = selectedCardRows();
        if (rows.isEmpty()) {
            JOptionPane.showMessageDialog(getParentWindow(), "Highlight or check the cards to change first.",
                    "No Cards Selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String[] current = tableModel.editableRate(rows.get(0)).split("/");
        JTextField creditField = new JTextField(current.length == 2 ? current[0] : "75", 6);
        JTextField checkField = new JTextField(current.length == 2 ? current[1] : "50", 6);
        String subject = rows.size() == 1 ? tableModel.items().get(rows.get(0)).getCard().getName() : rows.size() + " selected cards";

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4); gbc.anchor = GridBagConstraints.WEST; gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 2;
        JLabel heading = new JLabel(subject);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        form.add(heading, gbc);
        gbc.gridwidth = 1; gbc.gridy = 1; gbc.weightx = 0; form.add(new JLabel("Credit %:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1; form.add(creditField, gbc);
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0; form.add(new JLabel("Check %:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1; form.add(checkField, gbc);
        creditField.addAncestorListener(new javax.swing.event.AncestorListener() {
            public void ancestorAdded(javax.swing.event.AncestorEvent e) { creditField.requestFocusInWindow(); creditField.selectAll(); }
            public void ancestorRemoved(javax.swing.event.AncestorEvent e) {}
            public void ancestorMoved(javax.swing.event.AncestorEvent e) {}
        });

        Object[] options = {"Apply", "Use buy-rate rules", "Cancel"};
        while (true) {
            int choice = JOptionPane.showOptionDialog(getParentWindow(), form, "Change Rate", JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (choice != 0 && choice != 1) return;
            String text = choice == 1 ? "auto" : creditField.getText().trim() + "/" + checkField.getText().trim();
            if (com.cardpricer.gui.panel.trade.TradeTableModel.parseRates(text) == null || (choice == 0 && text.startsWith("/"))) {
                JOptionPane.showMessageDialog(getParentWindow(), "Credit and check must each be a percentage from 1 to 100.",
                        "Invalid Input", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            for (int row : rows) tableModel.setValueAt(text, row, 7);
            return;
        }
    }

    private void removeSelectedCards() {
        if (cardTable.isEditing() && !cardTable.getCellEditor().stopCellEditing()) return;
        List<Integer> rowsToDelete = selectedCardRows();

        if (rowsToDelete.isEmpty()) {
            JOptionPane.showMessageDialog(getParentWindow(),
                    "No cards selected for deletion",
                    "Nothing to Delete",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        int confirm = JOptionPane.showConfirmDialog(getParentWindow(),
                String.format(java.util.Locale.ROOT, "Delete %d selected card(s)?", rowsToDelete.size()),
                "Confirm Delete",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE);

        if (confirm == JOptionPane.YES_OPTION) removeCardRows(rowsToDelete);
    }

    private List<Integer> selectedCardRows() {
        java.util.SortedSet<Integer> rows = new java.util.TreeSet<>();
        for (int viewRow : cardTable.getSelectedRows()) rows.add(cardTable.convertRowIndexToModel(viewRow));
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            if (Boolean.TRUE.equals(tableModel.getValueAt(i, 0))) rows.add(i);
        }
        return new ArrayList<>(rows);
    }

    private void removeCardRows(List<Integer> rowsToDelete) {
        for (int i = rowsToDelete.size() - 1; i >= 0; i--) {
            tableModel.removeRow(rowsToDelete.get(i));
        }
        clearUndoState();
        refreshSummary();
    }

    // -------------------------------------------------------------------------
    // Summary
    // -------------------------------------------------------------------------

    /** Recomputes totals from the table and pushes updates to sub-panels. */
    private void refreshSummary() {
        if (isRefreshingSummary || batchingCards) return;
        isRefreshingSummary = true;
        try {
            refreshSummaryImpl();
        } finally {
            isRefreshingSummary = false;
        }
    }

    private void refreshSummaryImpl() {
        int gen=BuyRateService.getSaveGeneration();
        if(gen!=lastKnownBuyRateGen) {
            lastKnownBuyRateGen=gen;
            buyRateService.refreshFromPublished();
            tableModel.invalidatePayouts();
        }
        var totals=tableModel.summary(this::payoutFor);
        paymentTypePanel.setTotal(totals.market(),totals.credit(),totals.check());
        summaryPanel.update(totals.market(),totals.quantity(),paymentTypePanel.getPaymentType(),totals.credit(),totals.check());
        updateFlagged();
        if(cardTable!=null) cardTable.repaint();
    }

    private java.util.List<com.cardpricer.gui.panel.trade.TradeFlags.Flag> scanFlagged() {
        return com.cardpricer.gui.panel.trade.TradeFlags.scan(tableModel, com.cardpricer.service.CardKingdomPrices.shared()::retail);
    }

    private void updateFlagged() {
        flaggedRows = scanFlagged();
        flagsLabel.setText(com.cardpricer.gui.panel.trade.TradeFlags.summary(flaggedRows.size()));
        flagsRow.setVisible(!flaggedRows.isEmpty());
        flagsRow.revalidate();
    }

    private void selectNextFlagged() {
        int current = cardTable.getSelectedRow() < 0 ? -1 : cardTable.convertRowIndexToModel(cardTable.getSelectedRow());
        selectModelRow(com.cardpricer.gui.panel.trade.TradeFlags.next(flaggedRows, current));
    }

    private void selectModelRow(int modelRow) {
        if (modelRow < 0) return;
        int view = cardTable.convertRowIndexToView(modelRow);
        if (view < 0) return;
        cardTable.setRowSelectionInterval(view, view);
        cardTable.scrollRectToVisible(cardTable.getCellRect(view, 0, true));
    }

    /** True to continue saving. Only asks when the preference is on and something is flagged. */
    private boolean confirmFlagged() {
        if (!PreferencesPanel.askBeforeSavingFlagged()) return true;
        refreshSummary();
        var flags = scanFlagged();
        if (flags.isEmpty()) return true;
        var text = new StringBuilder("<html><div style='width:420px'><b>These cards have prices worth a second look:</b><ul>");
        for (var f : flags) text.append("<li>").append(escapeHtml(f.cardName())).append(": ").append(escapeHtml(f.reason())).append("</li>");
        text.append("</ul></div></html>");
        int choice = JOptionPane.showOptionDialog(getParentWindow(), new JLabel(text.toString()), "Flagged prices",
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, new Object[]{"Save anyway", "Review"}, "Review");
        if (choice == 0) return true;
        selectModelRow(flags.get(0).row());
        return false;
    }

    private static String escapeHtml(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    // -------------------------------------------------------------------------
    // Actions
    // -------------------------------------------------------------------------

    private void clearAll() {
        if (receivedCards.isEmpty()) {
            if (entryPresenter.hasPendingSubmissions()) { entryPresenter.cancelAll(); entryDone(); }
            return;
        }

        int result = JOptionPane.showConfirmDialog(getParentWindow(),
                "Clear all " + receivedCards.size() + " cards?",
                "Confirm Clear",
                JOptionPane.YES_NO_OPTION);

        if (result == JOptionPane.YES_OPTION) {
            draftGeneration++; entryPresenter.cancelAll();
            if (editingRevision==null) { TradeSessionService.discard(draftId); draftId=java.util.UUID.randomUUID(); }
            tableModel.setRowCount(0);
            clearUndoState();
            refreshSummary();
            cardCodeField.requestFocusInWindow();
        }
    }

    /** Clears all trade state without prompting. Called after a successful save/export. */
    private void clearTradeState() { resetTradeState(true); }

    private void resetTradeState(boolean discard) {
        if(discard) TradeSessionService.discard(draftId);
        draftGeneration++; entryPresenter.cancelAll();
        draftId = java.util.UUID.randomUUID();
        draftRevision = 0;
        editingRevision = null;
        savedLines.clear();
        editingLabel.setVisible(false);
        cancelEditButton.setVisible(false);
        paymentTypePanel.restore("credit",BigDecimal.ZERO,BigDecimal.ZERO);
        setCheckFieldsEnabled(false);
        saveExportBtn.setText("Save & export");
        resizeEntryArea();
        tableModel.setRowCount(0);
        conditionCode = null;
        workingConditionCombo.setSelectedItem("NM");
        clearUndoState();
        traderNameField.setText("");
        customerNameField.setText("");
        driversLicenseField.setText("");
        checkNumberField.setText("");
        draftSaveStatus.setText("No active draft");
        refreshSummary();
        cardCodeField.requestFocusInWindow();
    }

    /** True while a card the person entered has not reached the table yet. */
    public boolean hasPendingSubmissions() { return entryPresenter.hasPendingSubmissions(); }

    /** Switching trades now would drop an entered card, so say so and leave it pending. */
    private boolean refuseWhileLookingUp() {
        if (!hasPendingSubmissions()) return false;
        lookupError.accept("Still looking up cards you entered. Try again in a moment.");
        return true;
    }

    /**
     * Combined action for all payment types:
     * <ol>
     *   <li>Shows a trade-summary confirmation dialog.</li>
     *   <li>Inventory — exports a single CSV via {@link #addToInventory()} then clears.</li>
     *   <li>Other — saves TXT receipt via {@link #saveList()}, exports POS CSV via
     *       {@link #exportToPOS()}, then clears if both succeed.</li>
     * </ol>
     */
    private void saveAndExport() {
        if (entryPresenter.hasPendingSubmissions()) {
            // Approving now would leave an entered card off the receipt.
            lookupError.accept("Still looking up cards you entered. Try again in a moment.");
            return;
        }
        if (receivedCards.isEmpty()) return;
        final com.cardpricer.model.TradeDraft draft;
        try {
            if (cardTable.isEditing() && !cardTable.getCellEditor().stopCellEditing()) return;
            draft = snapshotDraft();
            draft.validateForApproval();
        } catch (RuntimeException e) {
            JOptionPane.showMessageDialog(getParentWindow(), e.getMessage(), "Invalid trade", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (!requireTradeDetails(draft)) return;
        if (!confirmFlagged()) return;
        boolean correction=editingRevision!=null;
        autosaveTimer.stop();
        try {
        new com.cardpricer.gui.panel.trade.TradeFinalizationPresenter().approve(getParentWindow(),draft,ledgerPath(),
                com.cardpricer.util.AppDataDirectory.trades().toPath(),editingRevision,pending -> {
            lastSavedTxtPath=com.cardpricer.util.AppDataDirectory.trades().toPath().resolve(
                    com.cardpricer.service.TradeApplicationService.outputPrefix(draft,correction)+".txt").toString();
            clearTradeState();TradeReceivingExportService.syncMissingToSharedFolder();
            String message=pending==0 ? "Trade saved. Output files are ready."
                    : "Trade saved; export pending. Use Retry exports without another payment.";
            // A normal save needs no confirmation (the import name is copied from History). Corrections and
            // pending exports still say so, because the person has something to act on.
            if (correction || pending>0) JOptionPane.showMessageDialog(getParentWindow(),message);
        });
        } finally { if(hasUnsavedCards()) autosaveTimer.restart(); }
    }

    private java.nio.file.Path ledgerPath() {
        return com.cardpricer.util.AppDataDirectory.root().toPath().resolve("ledger/trades.sqlite");
    }

    private java.util.function.Supplier<com.cardpricer.model.TradeDraft> captureDraft() {
        refreshSummary();
        return new com.cardpricer.gui.panel.trade.TradeCustomerPresenter(traderNameField,customerNameField,
                driversLicenseField,checkNumberField,paymentTypePanel).captureDeferred(draftId,++draftRevision,
                tableModel.captureLines(savedLines),buyRateService.getRevision());
    }

    private com.cardpricer.model.TradeDraft snapshotDraft() { return captureDraft().get(); }

    private BuyRateService.PayoutResult payoutFor(TradeItem item, BigDecimal value) {
        if (item.hasRateOverride()) {
            // A rate typed for this card wins over both the saved line and the buy-rate rules.
            BigDecimal credit=item.getCreditRateOverride(),check=item.getCheckRateOverride();
            return new BuyRateService.PayoutResult(value.multiply(credit).setScale(2,RoundingMode.HALF_UP),
                    value.multiply(check).setScale(2,RoundingMode.HALF_UP),credit,check,false);
        }
        var saved=item.isRateReset() ? null : savedLines.get(item.getLineId());
        if (saved!=null) return new BuyRateService.PayoutResult(
                value.multiply(saved.creditRate()).setScale(2,RoundingMode.HALF_UP),
                value.multiply(saved.checkRate()).setScale(2,RoundingMode.HALF_UP),saved.creditRate(),saved.checkRate(),false);
        Card card=item.getCard();
        return buyRateService.computePayout(card.getSetCode(),card.getCollectorNumber(),card.getName(),value);
    }

    /** Reuse the complete trade editor, including card lookup, condition, quantity and payment controls. */
    public boolean editSavedTrade(com.cardpricer.model.TradeDraft draft) {
        if(!finishCellEdit()) return false;
        if(hasUnsavedCards() && draft.id().equals(draftId)) return true;
        if(refuseWhileLookingUp()) return false;
        if(hasUnsavedCards()) { performAutosave(); TradeSessionService.flush(draftId); }
        var recovery=TradeSessionService.find(draft.id());
        if(recovery!=null) { resumeDraft(recovery);return true; }
        resetTradeState(false);
        editingRevision=draft.revision();
        restoreDraft(draft);
        showEditingState();
        performAutosave();
        return true;
    }

    private void showEditingState() {
        editingLabel.setText("Editing saved trade for " + customerNameField.getText()
                + " | Revision " + editingRevision + " | Review POS inventory after saving");
        editingLabel.setToolTipText("Earlier revisions are retained. Shared saves check for changes from other workstations before accepting your correction.");
        editingLabel.setVisible(true);
        cancelEditButton.setVisible(true);
        saveExportBtn.setText("Save changes");
    }

    private void retryPendingExports() {
        new SwingWorker<Integer, Void>() {
            @Override protected Integer doInBackground() throws Exception {
                return new com.cardpricer.service.TradeRepository(ledgerPath())
                        .retryOutputs(com.cardpricer.util.AppDataDirectory.trades().toPath());
            }
            @Override protected void done() {
                try {
                    int pending = get();
                    TradeReceivingExportService.syncMissingToSharedFolder(true);
                    syncStatusLabel.setText("Rates: "+buyRateService.getSyncStatus()+"; trades: "+TradeReceivingExportService.getSharedSyncStatus());
                    JOptionPane.showMessageDialog(getParentWindow(), pending == 0 ? "Local exports are up to date. Shared copies retry in the background; see sync status." : "Some local exports are still pending. Check the destination and retry.");
                }
                catch (Exception e) { JOptionPane.showMessageDialog(getParentWindow(), "Export retry failed: " + e.getMessage()); }
            }
        }.execute();
    }

    private void openSearchDialog() { openSearchDialog(""); }

    private void openSearchDialog(String initialSearch) {
        CardSearchDialog dialog = new CardSearchDialog(
                SwingUtilities.getWindowAncestor(this),
                apiService
        );
        if (!initialSearch.isEmpty()) dialog.setInitialSearch(initialSearch);
        dialog.setVisible(true);
        takeSearchResult(dialog.getSelectedCard(), dialog.getSelectedFinish(), dialog.getSelectedCondition());
    }

    /** Puts a searched card in the code field, ready for Enter, with the condition the search showed. */
    void takeSearchResult(Card selectedCard, String selectedFinish, String condition) {
        if (selectedCard != null) {
            previewCard = selectedCard;
            previewFinish = selectedFinish;
            displayPreview(selectedCard, selectedFinish);

            String code = selectedCard.getSetCode() + " " + selectedCard.getCollectorNumber();
            if (selectedFinish != null && !selectedFinish.isEmpty()) {
                code += selectedFinish;
            }
            cardCodeField.setText(code);
            workingConditionCombo.setSelectedItem(condition);
            conditionCode = code;
            conditionTyped = false;

            cardCodeField.requestFocusInWindow();
        }
    }

    /**
     * Gets the parent window for centering dialogs
     */
    private Window getParentWindow() {
        return SwingUtilities.getWindowAncestor(this);
    }

    // -------------------------------------------------------------------------
    // Required trade information
    // -------------------------------------------------------------------------

    /**
     * Blocks saving until the required details are filled in, and highlights what is missing.
     *
     * @return {@code true} if the trade may be saved
     */
    private boolean requireTradeDetails(com.cardpricer.model.TradeDraft draft) {
        List<String> missing = missingDetails(draft);
        if (missing.isEmpty()) return true;

        detailsExpandedOverride = true;
        revalidate();
        for (var required : java.util.Map.of("Team member", traderNameField, "Customer", customerNameField,
                "Driver's license", driversLicenseField, "Check number", checkNumberField).entrySet())
            if (missing.contains(required.getKey())) highlightEmptyField(required.getValue());

        JOptionPane.showMessageDialog(getParentWindow(),
                "Fill in before saving:\n\n" + String.join("\n", missing),
                "Missing Information", JOptionPane.WARNING_MESSAGE);
        return false;
    }

    /** Inventory has no customer; a driver's license and check number are needed only when a check is paid. */
    static List<String> missingDetails(com.cardpricer.model.TradeDraft draft) {
        boolean paysCheck = "check".equals(draft.payment())
                || "partial".equals(draft.payment()) && draft.check().signum() > 0;
        List<String> missing = new ArrayList<>();
        if (draft.trader().isBlank()) missing.add("Team member");
        if (!"inventory".equals(draft.payment()) && draft.customer().isBlank()) missing.add("Customer");
        if (paysCheck && draft.identification().isBlank()) missing.add("Driver's license");
        if (paysCheck && draft.checkNumber().isBlank()) missing.add("Check number");
        return missing;
    }

    /** Draws an orange border on {@code field} and auto-removes it when the user types. */
    private void highlightEmptyField(JTextField field) {
        javax.swing.border.Border original = field.getBorder();
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(255, 140, 0), 2),
                new EmptyBorder(2, 4, 2, 4)));
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e)  { field.setBorder(original); }
            @Override public void removeUpdate(DocumentEvent e)  { field.setBorder(original); }
            @Override public void changedUpdate(DocumentEvent e) {}
        });
    }

    // -------------------------------------------------------------------------
    // F10: Unsaved-trade check for window-close confirmation
    // -------------------------------------------------------------------------

    /** Returns {@code true} if there are cards in the table that have not been saved. */
    public void flushDraftOnClose() {
        if(!finishCellEdit()) throw new IllegalStateException("Finish editing the current cell before closing.");
        performAutosave(); TradeSessionService.flush();
    }
    public void disposeResources() { if (previewTimer!=null) previewTimer.stop(); autosaveTimer.stop(); syncTimer.stop(); draftGeneration++; entryPresenter.cancelAll(); previewGeneration++; tableView.dispose(); }

    public boolean hasUnsavedCards() {
        return editingRevision!=null || !receivedCards.isEmpty();
    }

    // -------------------------------------------------------------------------
    // F5: Autosave / crash recovery
    // -------------------------------------------------------------------------

    /** Offers to restore a previously crashed session (called on first EDT tick). */
    private void offerSessionRestore() {
        com.cardpricer.gui.panel.trade.TradeRecoveryPresenter.offer(this,this::resumeDraft,()->!hasUnsavedCards() && !hasPendingSubmissions());
        if (!TradeSessionService.hasAutosave()) return;
        int choice = JOptionPane.showConfirmDialog(getParentWindow(),
                "An unsaved trade session was found.\nWould you like to restore it?",
                "Restore Session",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE);
        if (choice == JOptionPane.YES_OPTION) {
            TradeSessionService.SavedSession session = TradeSessionService.load();
            if (session != null) restoreSession(session);
        } else {
            TradeSessionService.clearLegacyAutosave();
        }
    }

    private void restoreDraft(com.cardpricer.model.TradeDraft draft) {
        draftId = draft.id(); draftRevision = draft.revision();
        savedLines.clear();
        if (editingRevision!=null) for (var line:draft.lines()) savedLines.put(line.id(),line);
        traderNameField.setText(draft.trader()); customerNameField.setText(draft.customer());
        driversLicenseField.setText(draft.identification()); checkNumberField.setText(draft.checkNumber());
        paymentTypePanel.restore(draft.payment(), draft.credit(), draft.check());
        setCheckFieldsEnabled("check".equals(draft.payment()) || "partial".equals(draft.payment()));
        resizeEntryArea();
        boolean sameRates = editingRevision == null && java.util.Objects.equals(draft.rateRevision(), buyRateService.getRevision());
        for (var line : draft.lines()) {
            var item = line.item();
            if (sameRates) {
                // Rates that differ from the current rules under the same rate revision were typed for this card.
                var rules = buyRateService.computePayout(line.printing().set(), line.printing().collectorNumber(), line.card().getName(), line.valuation());
                if (rules.appliedCreditRate().compareTo(line.creditRate()) != 0 || rules.appliedCheckRate().compareTo(line.checkRate()) != 0)
                    item.setRateOverride(line.creditRate(), line.checkRate());
            }
            tableModel.addTrade(item, line.condition().name(), line.valuation());
        }
        refreshSummary();
    }

    /** Restores a previously saved session into the trade table. */
    private void restoreSession(TradeSessionService.SavedSession session) {
        if (session == null) return;
        JOptionPane.showMessageDialog(getParentWindow(),"Legacy recovery does not contain original printing and NM base values. Re-enter these lines before finalizing. The original recovery file is retained.");
        if (session.traderName() != null) traderNameField.setText(session.traderName());
        if (session.customerName() != null) customerNameField.setText(session.customerName());

        for (TradeSessionService.SessionRow row : session.rows()) {
            String[] codeParts = row.code().split(" ", 2);
            String setCode = codeParts.length > 0 ? codeParts[0] : "MISC";
            String collNum = codeParts.length > 1 ? codeParts[1] : "1";

            Card stub = new Card();
            stub.setName(row.cardName());
            stub.setSetCode(setCode);
            stub.setCollectorNumber(collNum);
            stub.setRarity("unknown");
            stub.setProviderId("legacy-unverified");
            stub.setPrice(row.unitPrice().toPlainString());

            TradeItem item = new TradeItem(stub, false, row.qty());
            item.setUnitPrice(row.unitPrice());
            item.setQuantity(row.qty());


            BigDecimal total = row.unitPrice().multiply(BigDecimal.valueOf(row.qty()));
            tableModel.addTrade(item, row.condition(), row.unitPrice());
        }
        refreshSummary();

        // Fetch image URLs for restored cards in the background so the hover
        // popup works on the restored rows (stubs have no imageUrl yet).
        List<Card> stubs = new ArrayList<>();
        for (TradeItem item : receivedCards) stubs.add(item.getCard());
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                ScryfallCatalogService catalog = ScryfallCatalogService.getInstance();
                for (Card stub : stubs) {
                    if ("MISC".equalsIgnoreCase(stub.getSetCode())) continue;
                    // Try catalog first — no network call, no sleep needed
                    java.util.Optional<Card> hit = catalog.lookup(
                            stub.getSetCode(), stub.getCollectorNumber());
                    if (hit.isPresent() && hit.get().getImageUrl() != null) {
                        stub.setImageUrl(hit.get().getImageUrl());
                        continue;
                    }
                    try {
                        Card fetched = apiService.fetchCard(stub.getSetCode(), stub.getCollectorNumber());
                        stub.setImageUrl(fetched.getImageUrl());
                    } catch (com.cardpricer.exception.ScryfallApiException | RuntimeException ignored) {
                        // The row keeps working without a picture.
                    }
                    try { Thread.sleep(110); } catch (InterruptedException ignored) { break; }
                }
                return null;
            }
        }.execute();
    }

    private boolean finishCellEdit() {
        return !cardTable.isEditing() || cardTable.getCellEditor().stopCellEditing();
    }

    private void resumeDraft(com.cardpricer.service.TradeRepository.RecoveryDraft recovery) {
        resetTradeState(false);
        editingRevision=recovery.editingRevision();
        restoreDraft(recovery.draft());
        if(editingRevision!=null) showEditingState();
        draftSaveStatus.setText("Draft restored");
    }

    private void markDraftChanged() {
        draftChangeGeneration++;
        draftSaveStatus.setText("Unsaved changes");
        autosaveTimer.restart();
    }

    /** Capture Swing state now; encode, validate and persist on the bounded save worker. */
    private void performAutosave() {
        if(tableModel.getRowCount()==0 && editingRevision==null) return;
        var id=draftId;long generation=draftChangeGeneration;
        try {
            var capture=captureDraft();
            draftSaveStatus.setText("Saving draft…");
            TradeSessionService.queueDraft(id,capture,editingRevision,failure -> SwingUtilities.invokeLater(()-> {
                if(!id.equals(draftId) || generation!=draftChangeGeneration) return;
                draftSaveStatus.setText(failure==null ? "Draft saved locally" : "Draft not saved — retry using Save for later");
                draftSaveStatus.setToolTipText(failure==null ? null : failure.getMessage());
            }));
        } catch(RuntimeException failure) {
            draftSaveStatus.setText("Draft not saved");draftSaveStatus.setToolTipText(failure.getMessage());
            throw failure;
        }
    }
}
