package com.cardpricer.gui.panel.files;

import com.cardpricer.gui.BackgroundOperation;
import com.cardpricer.model.TradeRecord;
import com.cardpricer.service.AppSettings;
import com.cardpricer.service.TradeHistoryService;
import com.cardpricer.util.AppTheme;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Trade receipts: search, paging, preview and the actions on the selected trade. */
public final class HistoryTab extends JPanel {

    /** What the history tab needs from the screen that holds it. */
    public interface Host {
        /** Parent of the tab's dialogs. */
        Supplier<Component> owner();
        boolean isHistoryVisible();
        /** A deletion is running anywhere on the screen. */
        boolean isDeletionPending();
        BackgroundOpener opener();
        BackgroundOperation.Runner backgroundRunner();
        Consumer<com.cardpricer.model.TradeDraft> tradeEditor();
        /** Deletes the trade everywhere after confirmation; {@code record} is null without a selection. */
        void requestTradeDeletion(TradeRecord record);
    }

    private final transient Host host;
    private transient ReceiptFindBar findBar;
    private transient ReceiptActions receipts;
    private transient TradeRecordActions trades;

    private JTable historyTable;
    private DefaultTableModel historyTableModel;
    private JTextArea historyPreviewArea;
    private JButton histOpenReceiptBtn;
    private JTextField historySearchField;
    private JComboBox<String> historyPaymentCombo;   // F12
    private JLabel historyStatusLabel;
    private JComboBox<String> historyInventoryFilter;
    private JCheckBox inventoriedCheck;
    private JButton editTradeButton;
    private JButton importNameButton;
    private JButton revisionHistoryButton;
    private JButton histPrintBtn, histPdfBtn, historyLoadMore;
    private JButton deleteTradeButton;
    private boolean inventorySavePending;
    private JLabel inventorySyncLabel;
    private boolean historyRefreshRunning;
    private long inventorySyncGeneration=-1;
    private long lastHistoryScan;
    private boolean historyRefreshRequested, renderingHistory;
    private transient TradeHistoryService.Session historySession;
    private transient TradeHistoryService.Snapshot historySnapshot;
    private String historySharedFolder;
    private int historyLimit=100;
    private long historyMatchCount;
    private transient TradeHistoryService.Page historyPage;
    private String completedHistoryQuery="", previewToken;
    private long searchGeneration, previewGeneration;
    private transient SwingWorker<?,?> searchWorker, previewWorker;
    private final Timer historySearchTimer=new Timer(250,e->searchHistory());
    private final Timer inventoryRefreshTimer;
    private transient List<TradeRecord> allRecords = new ArrayList<>();

    // Only recently selected previews live in memory; full-text search uses the persistent index.
    private final Map<String, String> contentCache = new java.util.LinkedHashMap<>(32,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,String> entry) { return size()>32; }
    };

    // F13: Stats bar labels
    private JLabel historyStatsTotalTrades;
    private JLabel historyStatsTotalCards;
    private JLabel historyStatsTotalValue;
    private JLabel historyStatsAvgValue;

    private static final DateTimeFormatter HISTORY_DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public HistoryTab(Host host) {
        this.host = host;
        inventoryRefreshTimer=new Timer(2_000,e -> {
            if (!host.isHistoryVisible()) return;
            inventorySyncLabel.setText(com.cardpricer.service.InventoryStatusSyncService.status());
            if (inventorySyncGeneration!=com.cardpricer.service.InventoryStatusSyncService.generation()
                    || System.currentTimeMillis()-lastHistoryScan>=15_000) refresh(false);
        });
        historySearchTimer.setRepeats(false);
        build();
    }

    private Component owner() { return host.owner().get(); }

    public boolean isInventorySavePending() { return inventorySavePending; }

    /** Called when the screen is shown again; restores what {@link #deactivate} stopped. */
    public void activate() {
        inventoryRefreshTimer.start();
        if(historySnapshot!=null) { filterHistory(false);loadHistoryPreview(); }
    }

    /** Stops timers and workers and drops their results. */
    public void deactivate() {
        inventoryRefreshTimer.stop();historySearchTimer.stop();
        historyGeneration++;historyRefreshRequested=false;
        searchGeneration++;previewGeneration++;
        if(searchWorker!=null) searchWorker.cancel(true);
        if(previewWorker!=null) previewWorker.cancel(true);
    }

    /** Disables the trade actions and drops pending results while a deletion runs. */
    public void suspendForDeletion() {
        historyGeneration++;previewGeneration++;searchGeneration++;
        historySearchTimer.stop();
        if(previewWorker!=null) previewWorker.cancel(true);
        if(searchWorker!=null) searchWorker.cancel(true);
        updateReceiptActions(selectedRecord(),false);
        historyStatusLabel.setText("Deleting...");
    }

    /** Forgets cached results so the next refresh reads them again. */
    public void forgetResults() {
        historyTable.clearSelection();contentCache.clear();historySnapshot=null;
        completedHistoryQuery=null;
    }

    private void discardRefresh() { historyGeneration++; }

    private void build() {
        setLayout(new BorderLayout(8, 8));
        setBorder(new EmptyBorder(6, 0, 0, 0));

        // ── Top: filter row ──────────────────────────────────────────────────
        JPanel filterRow = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 10, 4));
        filterRow.add(new JLabel("Search:"));
        historySearchField = new JTextField(26);
        historySearchField.setToolTipText("<html>Every word must appear in the receipt, customer, team member or date.<br>"
                + "\"exact phrase\"  -exclude  customer:smith  trader:ana  payment:check<br>"
                + "date:2026-12  after:2026-12-01  before:2026-12-31  total&gt;100  cards&lt;=20<br>"
                + "price:fallback (a worn-condition price used the percentage fallback)  price:tcgplayer<br>"
                + "Use Advanced for a form.</html>");
        historySearchField.putClientProperty("JTextField.placeholderText", "Search trades and receipts");
        historySearchField.putClientProperty("JTextField.showClearButton", true);
        historySearchField.getDocument().addDocumentListener(
                new javax.swing.event.DocumentListener() {
                    public void insertUpdate(javax.swing.event.DocumentEvent e) { applyHistoryFilter(); }
                    public void removeUpdate(javax.swing.event.DocumentEvent e) { applyHistoryFilter(); }
                    public void changedUpdate(javax.swing.event.DocumentEvent e) {}
                });
        filterRow.add(historySearchField);
        JButton advancedSearch = new JButton("Advanced…");
        advancedSearch.setToolTipText("Search by customer, team member, date range, total, number of cards and more");
        advancedSearch.addActionListener(e -> {
            String query = com.cardpricer.gui.dialog.HistoryAdvancedSearchDialog.show(owner(), historySearchField.getText().trim());
            if (query != null) { historySearchField.setText(query); historySearchField.requestFocusInWindow(); }
        });
        filterRow.add(advancedSearch);

        // F12: Payment type filter
        filterRow.add(new JLabel("  Payment:"));
        historyPaymentCombo = new JComboBox<>(new String[]{"All", "Credit", "Check", "Partial", "Inventory"});
        historyPaymentCombo.addActionListener(e -> applyHistoryFilter());
        filterRow.add(historyPaymentCombo);
        historyInventoryFilter=new JComboBox<>(new String[]{"All POS statuses", "Needs inventory", "Inventoried"});
        historyInventoryFilter.addActionListener(e -> applyHistoryFilter());
        filterRow.add(historyInventoryFilter);

        JButton refreshBtn = new JButton("Refresh");

        refreshBtn.addActionListener(e -> refresh());
        filterRow.add(refreshBtn);

        historyStatusLabel = new JLabel("Loading…");
        historyStatusLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        filterRow.add(historyStatusLabel);

        add(filterRow, BorderLayout.NORTH);

        // ── Left pane: trade list ────────────────────────────────────────────
        String[] cols = {"Date", "Customer", "Payment Type", "Total Value", "# Cards", "In POS"};
        historyTableModel = new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int c) { return c==5 ? Boolean.class : super.getColumnClass(c); }
        };
        historyTable = new JTable(historyTableModel);
        historyTable.setFont(historyTable.getFont().deriveFont(13f));
        historyTable.setRowHeight(26);
        historyTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        TableRowSorter<DefaultTableModel> historySorter = new TableRowSorter<>(historyTableModel);
        historySorter.setComparator(3, (a, b) -> {   // Total Value — numeric
            try {
                double va = Double.parseDouble(a.toString().replace("$", "").replace(",", "").trim());
                double vb = Double.parseDouble(b.toString().replace("$", "").replace(",", "").trim());
                return Double.compare(va, vb);
            } catch (Exception ignored) { return a.toString().compareTo(b.toString()); }
        });
        historySorter.setComparator(4, (a, b) -> {   // # Cards — numeric
            try { return Integer.compare(Integer.parseInt(a.toString()), Integer.parseInt(b.toString())); }
            catch (Exception ignored) { return a.toString().compareTo(b.toString()); }
        });
        historySorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.DESCENDING))); // newest first
        historyTable.setRowSorter(historySorter);
        historyTable.getColumnModel().getColumn(0).setPreferredWidth(130);
        historyTable.getColumnModel().getColumn(1).setPreferredWidth(140);
        historyTable.getColumnModel().getColumn(2).setPreferredWidth(170);
        historyTable.getColumnModel().getColumn(3).setPreferredWidth(90);
        historyTable.getColumnModel().getColumn(4).setPreferredWidth(60);

        // When a row is selected, load the file into the preview pane
        historyTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) loadHistoryPreview();
        });

        JScrollPane listScroll = new com.cardpricer.gui.ResponsiveTableScroll(historyTable, 130, 140, 130, 100, 70, 65);
        listScroll.setColumnHeaderView(historyTable.getTableHeader()); listScroll.setBorder(AppTheme.cardBorder(0));

        // ── Right pane: preview ──────────────────────────────────────────────
        historyPreviewArea = new JTextArea();
        historyPreviewArea.setEditable(false);
        historyPreviewArea.setFont(new Font("Monospaced", Font.PLAIN, 13));
        historyPreviewArea.setLineWrap(false);
        JScrollPane previewScroll = new JScrollPane(historyPreviewArea);
        JPanel previewPanel = new JPanel(new BorderLayout(0, 6));
        previewPanel.setBorder(AppTheme.sectionBorder("Receipt preview"));
        findBar = new ReceiptFindBar(historyPreviewArea);
        previewPanel.add(findBar.component(), BorderLayout.NORTH);
        previewPanel.add(previewScroll, BorderLayout.CENTER);
        previewScroll.setBorder(BorderFactory.createEmptyBorder());

        // Action buttons below preview
        histPrintBtn = new JButton("Print");
        histPrintBtn.setEnabled(false);


        histPrintBtn.addActionListener(e -> receipts.print(selectedRecord(), cachedReceipt(selectedRecord())));

        histPdfBtn = new JButton("Save as PDF");
        histPdfBtn.setEnabled(false);


        histPdfBtn.addActionListener(e -> receipts.saveAsPdf(selectedRecord(), cachedReceipt(selectedRecord())));

        histOpenReceiptBtn = AppTheme.primaryButton("Open receipt");
        histOpenReceiptBtn.setEnabled(false);
        histOpenReceiptBtn.setToolTipText("Open the receipt .txt file in your text editor");
        histOpenReceiptBtn.addActionListener(e -> receipts.openReceipt(selectedRecord(), cachedReceipt(selectedRecord())));
        JButton histOpenBtn = new JButton("Show folder");
        histOpenBtn.setToolTipText("Reveal the receipt's folder");
        histOpenBtn.addActionListener(e -> receipts.showFolder(selectedRecord()));

        JPanel previewBtns = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.RIGHT, 8, 4));
        editTradeButton=new JButton("Edit trade");
        editTradeButton.setEnabled(false);
        editTradeButton.addActionListener(e -> trades.edit(selectedRecord(), cachedReceipt(selectedRecord())));
        previewBtns.add(editTradeButton);
        importNameButton=AppTheme.primaryButton("Copy import name");
        importNameButton.setEnabled(false);
        importNameButton.setToolTipText("Copies date, MTG, team member initials and customer initials");
        importNameButton.addActionListener(e -> copyImportName());
        previewBtns.add(importNameButton);
        revisionHistoryButton=new JButton("Revision history");
        revisionHistoryButton.setEnabled(false);
        revisionHistoryButton.addActionListener(e -> trades.showRevisionHistory(selectedRecord()));
        previewBtns.add(revisionHistoryButton);
        deleteTradeButton=AppTheme.dangerButton("Delete trade");
        deleteTradeButton.setEnabled(false);
        deleteTradeButton.addActionListener(e->host.requestTradeDeletion(selectedRecord()));
        previewBtns.add(deleteTradeButton);
        previewBtns.add(histPrintBtn);
        previewBtns.add(histPdfBtn);
        previewBtns.add(histOpenReceiptBtn);
        previewBtns.add(histOpenBtn);
        receipts = new ReceiptActions(owner(), host.opener(), host::backgroundRunner, historyStatusLabel);
        trades = new TradeRecordActions(owner(), host::tradeEditor, editTradeButton, revisionHistoryButton,
                this::loadHistoryPreview, this::refresh);
        previewBtns.add(CopyPathButton.create(owner(), historyTable,
                row -> TradeHistoryService.csvPath(visibleRecords.get(row)).toString(), historyStatusLabel));

        JPanel rightPanel = new JPanel(new BorderLayout());
        inventoriedCheck=new JCheckBox("Inventoried into POS");
        inventoriedCheck.setEnabled(false);
        inventoriedCheck.setToolTipText("Shared across computers using the same shared trades folder. Corrections need POS review again.");
        inventoriedCheck.addActionListener(e -> saveInventoryStatus());
        JPanel inventoryStatus=new JPanel(new BorderLayout(0,4));
        inventoryStatus.add(inventoriedCheck,BorderLayout.NORTH);
        inventorySyncLabel=AppTheme.mutedLabel(com.cardpricer.service.InventoryStatusSyncService.status());
        inventoryStatus.add(inventorySyncLabel,BorderLayout.SOUTH);
        rightPanel.add(inventoryStatus,BorderLayout.NORTH);
        rightPanel.add(previewPanel, BorderLayout.CENTER);
        rightPanel.add(previewBtns,  BorderLayout.SOUTH);

        // ── Split pane ───────────────────────────────────────────────────────
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, rightPanel);
        split.setDividerLocation(420);
        split.setResizeWeight(0.45);
        add(split, BorderLayout.CENTER);

        // ── F13: Stats bar ────────────────────────────────────────────────────
        historyStatsTotalTrades = new JLabel("Trades: 0");
        historyStatsTotalCards  = new JLabel("  Cards: 0");
        historyStatsTotalValue  = new JLabel("  Total: $0.00");
        historyStatsAvgValue    = new JLabel("  Avg: $0.00");

        Font statsFont = historyStatsTotalTrades.getFont().deriveFont(12f);
        Color statsFg  = UIManager.getColor("Label.disabledForeground");
        for (JLabel lbl : new JLabel[]{
                historyStatsTotalTrades, historyStatsTotalCards,
                historyStatsTotalValue, historyStatsAvgValue}) {
            lbl.setFont(statsFont);
            lbl.setForeground(statsFg);
        }

        JPanel statsBar = new JPanel(new com.cardpricer.gui.WrapLayout(FlowLayout.LEFT, 4, 4));
        statsBar.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0,
                UIManager.getColor("Separator.foreground")));
        statsBar.add(historyStatsTotalTrades);
        statsBar.add(historyStatsTotalCards);
        statsBar.add(historyStatsTotalValue);
        statsBar.add(historyStatsAvgValue);
        historyLoadMore=new JButton("Load 100 more");
        historyLoadMore.setVisible(false);
        historyLoadMore.addActionListener(e->loadHistoryPage(true));
        statsBar.add(historyLoadMore);
        add(statsBar, BorderLayout.SOUTH);

    }

    private long historyGeneration;

    public void refresh() { refresh(true); }

    private void refresh(boolean requestSync) {
        if(historyRefreshRunning || inventorySavePending || host.isDeletionPending()) {
            if(requestSync) historyRefreshRequested=true;
            return;
        }
        historyRefreshRunning=true;historyRefreshRequested=false;
        if(requestSync) com.cardpricer.service.InventoryStatusSyncService.requestSync();
        long syncGeneration=com.cardpricer.service.InventoryStatusSyncService.generation();
        long generation=++historyGeneration,filterGeneration=searchGeneration;
        String shared=AppSettings.sharedTradesFolder();
        var existing=java.util.Objects.equals(shared,historySharedFolder) ? historySession : null;
        var filter=currentHistoryFilter();int limit=historyLimit;
        if(historySnapshot==null) historyStatusLabel.setText("Loading history...");
        new SwingWorker<TradeHistoryService.Page,TradeHistoryService.Page>() {
            private TradeHistoryService.Session session;
            protected TradeHistoryService.Page doInBackground() throws Exception {
                session=existing==null ? new TradeHistoryService.Session(com.cardpricer.util.AppDataDirectory.tradesPath(),shared) : existing;
                publish(session.page(filter,limit,null,""));
                String notice=session.refreshIndex();
                return session.page(filter,limit,null,notice);
            }
            protected void process(List<TradeHistoryService.Page> pages) {
                if(generation!=historyGeneration) return;
                historySession=session;historySharedFolder=shared;
                if(filterGeneration==searchGeneration) acceptHistoryPage(pages.getLast(),false,filter.query());
            }
            protected void done() {
                try {
                    if(generation!=historyGeneration) return;
                    var page=get();historySession=session;historySharedFolder=shared;
                    if(filterGeneration==searchGeneration) acceptHistoryPage(page,false,filter.query());
                    else searchHistory();
                    inventorySyncGeneration=syncGeneration;
                } catch(Exception failure) { historyStatusLabel.setText("Could not refresh history: "+FileSupport.errorMessage(failure)); }
                finally {
                    historyRefreshRunning=false;lastHistoryScan=System.currentTimeMillis();
                    if(historyRefreshRequested) refresh();
                }
            }
        }.execute();
    }

    private TradeHistoryService.Filter currentHistoryFilter() {
        return new TradeHistoryService.Filter(historyQuery(),(String)historyPaymentCombo.getSelectedItem(),historyInventoryFilter.getSelectedIndex());
    }

    private void acceptHistoryPage(TradeHistoryService.Page page,boolean append,String query) {
        if(append && historySnapshot!=null) {
            var records=new ArrayList<>(historySnapshot.records());records.addAll(page.snapshot().records());
            var sources=new java.util.HashMap<>(historySnapshot.sources());sources.putAll(page.snapshot().sources());
            var tokens=new java.util.HashMap<>(historySnapshot.tokens());tokens.putAll(page.snapshot().tokens());
            page=new TradeHistoryService.Page(new TradeHistoryService.Snapshot(records,sources,tokens,page.snapshot().notice()),
                    page.count(),page.cards(),page.total(),page.next());
        }
        var snapshot=page.snapshot();
        boolean same=historySnapshot!=null && historySnapshot.tokens().equals(snapshot.tokens()) && visibleRecords.size()==snapshot.records().size();
        // Compare with the rows on screen: allRecords may already hold a change the table has not shown.
        if(same) for(int i=0;i<visibleRecords.size();i++) {
            var old=visibleRecords.get(i);var next=snapshot.records().get(i);
            if(!old.historyKey().equals(next.historyKey()) || old.inventoried!=next.inventoried) { same=false;break; }
        }
        historyPage=page;historySnapshot=snapshot;completedHistoryQuery=query;
        historyMatchCount=page.count();
        historyLimit=Math.max(100,snapshot.records().size());
        allRecords=new ArrayList<>(snapshot.records());
        contentCache.keySet().retainAll(snapshot.tokens().values());
        if(!same) renderHistory();
        updateHistoryStats();updateHistoryCount();
    }

    private final transient java.util.List<TradeRecord> visibleRecords = new java.util.ArrayList<>();

    private String historyQuery() { return historySearchField.getText().trim().toLowerCase(java.util.Locale.ROOT); }

    private void applyHistoryFilter() { filterHistory(true); }

    private void filterHistory(boolean resetPage) {
        if(resetPage) historyLimit=100;
        historySearchTimer.stop();searchGeneration++;
        if(searchWorker!=null) searchWorker.cancel(true);
        historyStatusLabel.setText("Searching history...");
        historySearchTimer.restart();
    }

    private void searchHistory() { loadHistoryPage(false); }

    private void loadHistoryPage(boolean append) {
        if(historySession==null) return;
        if(append && (historyPage==null || historyPage.next()==null)) return;
        long generation=++searchGeneration;
        if(searchWorker!=null) searchWorker.cancel(true);
        var session=historySession;var filter=currentHistoryFilter();
        var cursor=append ? historyPage.next() : null;
        int limit=append ? 100 : historyLimit;
        String notice=historySnapshot==null ? "" : historySnapshot.notice();
        historyLoadMore.setEnabled(false);
        searchWorker=new SwingWorker<TradeHistoryService.Page,Void>() {
            protected TradeHistoryService.Page doInBackground() throws Exception { return session.page(filter,limit,cursor,notice); }
            protected void done() {
                if(generation!=searchGeneration) return;
                try { acceptHistoryPage(get(),append,filter.query()); }
                catch(Exception failure) { historyStatusLabel.setText("Could not load history: "+FileSupport.errorMessage(failure)); }
                finally { historyLoadMore.setEnabled(true); }
            }
        };
        searchWorker.execute();
    }

    private void renderHistory() {
        TradeRecord selected=selectedRecord();
        String filter=historyQuery();
        if(!filter.equals(completedHistoryQuery)) return;
        var rows=new java.util.Vector<java.util.Vector<Object>>();
        renderingHistory=true;
        try {
            visibleRecords.clear();
            for(TradeRecord r:allRecords) {
                visibleRecords.add(r);
                rows.add(new java.util.Vector<>(List.of(r.date.format(HISTORY_DATE_FMT),r.customerName,r.paymentMethod,
                        String.format(java.util.Locale.ROOT,"$%.2f",r.totalValue),r.totalCards,r.inventoried)));
            }
            // One table event avoids sorting once per inserted receipt and preserves column widths.
            historyTableModel.getDataVector().clear();historyTableModel.getDataVector().addAll(rows);
            historyTableModel.fireTableDataChanged();
            historyTable.clearSelection();
            if(selected!=null) selectHistoryRecord(selected.historyKey());
        } finally { renderingHistory=false; }
        loadHistoryPreview();
        updateHistoryCount();
        updateHistoryStats();
    }

    private void updateHistoryStats() {
        if(historyPage==null) return;
        historyLoadMore.setVisible(historyMatchCount>visibleRecords.size() && historyPage.next()!=null);
        BigDecimal totalValue=historyPage.total();
        BigDecimal average=historyMatchCount==0 ? BigDecimal.ZERO : totalValue.divide(BigDecimal.valueOf(historyMatchCount),2,java.math.RoundingMode.HALF_UP);
        historyStatsTotalTrades.setText("Trades: "+historyMatchCount);
        historyStatsTotalCards.setText("  Cards: "+historyPage.cards());
        historyStatsTotalValue.setText(String.format(java.util.Locale.ROOT,"  Total: $%.2f",totalValue));
        historyStatsAvgValue.setText(String.format(java.util.Locale.ROOT,"  Avg: $%.2f",average));
    }

    private void updateHistoryCount() {
        if(!historyQuery().equals(completedHistoryQuery)) return;
        String notice=historySnapshot==null ? "" : historySnapshot.notice();
        historyStatusLabel.setText("Showing "+visibleRecords.size()+" of "+historyMatchCount+" trades"+(notice.isEmpty() ? "" : " | "+notice));
    }

    private String cachedReceipt(TradeRecord record) {
        return record==null || historySnapshot==null ? null : contentCache.get(historySnapshot.token(record));
    }

    /** Returns the TradeRecord for the currently selected history row, or null. */
    private TradeRecord selectedRecord() {
        int viewRow = historyTable.getSelectedRow();
        if (viewRow < 0) return null;
        int modelRow = historyTable.convertRowIndexToModel(viewRow);
        return modelRow < visibleRecords.size() ? visibleRecords.get(modelRow) : null;
    }

    private void loadHistoryPreview() {
        if(renderingHistory) return;
        TradeRecord record=selectedRecord();
        String token=record==null || historySnapshot==null ? null : historySnapshot.token(record);
        String content=cachedReceipt(record);
        updateReceiptActions(record,content!=null);
        if(token!=null && token.equals(previewToken) && content!=null) return;
        previewToken=token;
        long generation=++previewGeneration;
        if(previewWorker!=null) previewWorker.cancel(true);
        showReceiptText(content!=null ? content : record==null ? "" : "Loading receipt...");
        if(record==null || content!=null || historySession==null) return;
        var session=historySession;var snapshot=historySnapshot;
        previewWorker=new SwingWorker<String,Void>() {
            protected String doInBackground() throws Exception { return session.receipt(snapshot,record); }
            protected void done() {
                if(generation!=previewGeneration) return;
                try {
                    String body=get();contentCache.put(token,body);
                    showReceiptText(body);
                    updateReceiptActions(selectedRecord(),true);
                } catch(Exception failure) { showReceiptText("Could not load receipt: "+FileSupport.errorMessage(failure)); }
            }
        };
        previewWorker.execute();
    }

    private void updateReceiptActions(TradeRecord record,boolean ready) {
        boolean busy=inventorySavePending || host.isDeletionPending();
        inventoriedCheck.setSelected(record!=null && record.inventoried);
        inventoriedCheck.setEnabled(record!=null && !busy);
        editTradeButton.setEnabled(record!=null && !busy && (record.tradeId!=null || ready));
        revisionHistoryButton.setEnabled(record!=null && record.tradeId!=null && !busy);
        deleteTradeButton.setEnabled(record!=null && !busy);
        importNameButton.setEnabled(record!=null);
        histPrintBtn.setEnabled(record!=null && ready && !busy);histPdfBtn.setEnabled(record!=null && ready && !busy);
        histOpenReceiptBtn.setEnabled(record!=null && ready);
    }

    private void copyImportName() {
        TradeRecord record=selectedRecord();
        if (record==null) return;
        String name=com.cardpricer.util.ImportName.of(record.date.toLocalDate(),record.traderName,record.customerName);
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new java.awt.datatransfer.StringSelection(name), null);
        historyStatusLabel.setText("Copied " + name);
    }

    private void saveInventoryStatus() {
        TradeRecord record=selectedRecord();
        if (record==null || inventorySavePending) return;
        boolean value=inventoriedCheck.isSelected();
        inventorySavePending=true;
        inventoriedCheck.setEnabled(false);
        editTradeButton.setEnabled(false);
        new SwingWorker<Void,Void>() {
            protected Void doInBackground() throws Exception {
                TradeHistoryService.repository(com.cardpricer.util.AppDataDirectory.tradesPath()).setInventoried(record,value);
                return null;
            }
            protected void done() {
                inventorySavePending=false;
                try {
                    get();
                    discardRefresh();
                    allRecords.replaceAll(r -> r.historyKey().equals(record.historyKey()) && r.revision==record.revision ? r.withInventoried(value) : r);
                    filterHistory(false);
                    selectHistoryRecord(record.historyKey());
                    historyStatusLabel.setText(value ? "Marked inventoried into POS" : "Marked as needing POS inventory");
                    inventorySyncLabel.setText("POS status: saved locally; syncing...");
                    com.cardpricer.service.InventoryStatusSyncService.requestSync();
                } catch (Exception failure) {
                    loadHistoryPreview();
                    JOptionPane.showMessageDialog(owner(),"Could not save POS status: " + FileSupport.errorMessage(failure),"Save failed",JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void selectHistoryRecord(String key) {
        for (int i=0;i<visibleRecords.size();i++) if (visibleRecords.get(i).historyKey().equals(key)) {
            int view=historyTable.convertRowIndexToView(i);
            if (view>=0) historyTable.setRowSelectionInterval(view,view);
            return;
        }
        loadHistoryPreview();
    }

    private void showReceiptText(String text) {
        historyPreviewArea.setText(text);
        historyPreviewArea.setCaretPosition(0);
        findBar.refresh(true);
    }
}
