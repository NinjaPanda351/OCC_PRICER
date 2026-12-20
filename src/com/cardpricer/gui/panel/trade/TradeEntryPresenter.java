package com.cardpricer.gui.panel.trade;
import com.cardpricer.model.Card;
import com.cardpricer.model.ParsedCode;
import com.cardpricer.catalog.*;
import com.cardpricer.pricing.*;
import javax.swing.SwingUtilities;
import java.util.concurrent.CompletableFuture;
import com.cardpricer.util.CardCodeParser;
import java.util.function.Consumer;

/**
 * Two kinds of lookup. A preview ({@link #lookup}) is disposable: only the newest one updates the editor.
 * A submission ({@link #submit}) is a card the person entered: it is always delivered, in the order entered,
 * unless {@link #cancelAll} drops the trade it belonged to. Call from the event thread.
 */
public final class TradeEntryPresenter implements AutoCloseable {
    private final CardRepository catalog;
    private final CardSearchService search;
    private CompletableFuture<Card> pending;
    private String pendingKey;
    private Consumer<Card> success;
    private Consumer<Throwable> failure;
    private boolean delivered;
    private long generation;
    private record Submission(CompletableFuture<Card> card,Consumer<Card> success,Consumer<Throwable> failure) {}
    private final java.util.ArrayDeque<Submission> submitted=new java.util.ArrayDeque<>();
    private boolean draining;
    /** A delivery may raise a dialog, so it waits while another one is up; replaced in tests. */
    java.util.function.BooleanSupplier modalShowing=()->java.util.Arrays.stream(java.awt.Window.getWindows())
            .anyMatch(window->window instanceof java.awt.Dialog dialog && dialog.isModal() && dialog.isShowing());
    private final javax.swing.Timer retry=new javax.swing.Timer(100,event->drain());
    public TradeEntryPresenter(CardRepository catalog,ScryfallApiService api) {this.catalog=catalog;search=api.interactiveSearch(catalog);}
    public void lookup(ParsedCode code,Consumer<Card> success,Consumer<Throwable> failure) {
        String key=CardCodeParser.format(code)+"@"+catalog.generation();
        if(key.equals(pendingKey) && pending!=null && !pending.isCancelled() && !delivered) {
            this.success=success;this.failure=failure;return;
        }
        cancel();long request=generation;pendingKey=key;delivered=false;
        this.success=success;this.failure=failure;
        pending=search.lookup(code);
        pending.whenComplete((card,error)->SwingUtilities.invokeLater(()-> {
            if(request!=generation) return;
            delivered=true;
            if(error==null) this.success.accept(CardKingdomPrices.shared().fill(card));else this.failure.accept(cause(error));
        }));
    }
    /** Enters a card; a pending preview of the same code is taken over rather than fetched twice. */
    public void submit(ParsedCode code,Consumer<Card> success,Consumer<Throwable> failure) {
        String key=CardCodeParser.format(code)+"@"+catalog.generation();
        CompletableFuture<Card> card=null;
        if(key.equals(pendingKey) && pending!=null && !pending.isCancelled() && !delivered) {card=pending;pending=null;}
        cancel();
        enqueue(new Submission(card!=null ? card : search.lookup(code),success,failure));
    }
    /** Enters a card that is already looked up; it still waits its turn behind earlier entries. */
    public void submit(Card ready,Consumer<Card> success) {
        cancel();
        enqueue(new Submission(CompletableFuture.completedFuture(ready),success,failure->{}));
    }
    public boolean hasPendingSubmissions() {return !submitted.isEmpty();}
    private void enqueue(Submission submission) {
        submitted.add(submission);
        if(submission.card().isDone()) drain();
        else submission.card().whenComplete((card,error)->SwingUtilities.invokeLater(this::drain));
    }
    private void drain() {
        // A callback may open a modal prompt; answers arriving meanwhile wait until it closes.
        if(draining) return;
        draining=true;
        boolean blocked=false;
        try {
            while(!submitted.isEmpty() && submitted.peek().card().isDone()) {
                if(modalShowing.getAsBoolean()) {blocked=true;retry.setRepeats(false);retry.restart();break;}
                var next=submitted.poll();
                Card card;
                try {card=next.card().join();}
                catch(RuntimeException error) {next.failure().accept(cause(error));continue;}
                next.success().accept(CardKingdomPrices.shared().fill(card));
            }
        } finally {
            draining=false;
            if(!blocked && !submitted.isEmpty() && submitted.peek().card().isDone()) SwingUtilities.invokeLater(this::drain);
        }
    }
    public static boolean hasPrice(Card card,String finish) {
        return CardSearchService.hasPrice(card,finish);
    }
    private static Throwable cause(Throwable error) { while(error.getCause()!=null) error=error.getCause();return error; }
    /** Drops the preview only; entered cards still arrive. */
    public void cancel() {generation++;pendingKey=null;if(pending!=null)pending.cancel(false);}
    /** Drops the preview and every entered card still on its way, for clear, reset and close. */
    public void cancelAll() {cancel();submitted.clear();retry.stop();}
    public void close() {cancelAll();}
}
