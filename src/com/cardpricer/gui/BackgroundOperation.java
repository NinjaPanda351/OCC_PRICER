package com.cardpricer.gui;

import com.cardpricer.service.TaskCoordinator;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Runs a captured local operation off the EDT while its controls cannot be edited. */
public final class BackgroundOperation {
    private BackgroundOperation() {}
    /** The shape of {@link #run}, so a panel's file work can be driven by tests without a progress window. */
    @FunctionalInterface
    public interface Runner { void run(Component owner, String title, Runnable operation, Runnable completed); }
    public static void run(Component owner, String title, Runnable operation, Runnable completed) {
        Window window=owner instanceof Window w ? w : SwingUtilities.getWindowAncestor(owner);
        JDialog progress=new JDialog(window,title,Dialog.ModalityType.APPLICATION_MODAL);
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        progress.add(new JLabel(title+"…",SwingConstants.CENTER));
        progress.setSize(350,100);progress.setLocationRelativeTo(owner);
        SwingWorker<Void,Void> worker=new SwingWorker<>() {
            protected Void doInBackground(){operation.run();return null;}
            protected void done(){
                progress.dispose();
                try{get();completed.run();}
                catch(Exception failure){
                    Throwable cause=failure.getCause()==null ? failure : failure.getCause();
                    JOptionPane.showMessageDialog(owner,cause.getMessage(),title+" failed",JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        try {TaskCoordinator.execute(worker);progress.setVisible(true);}
        catch(java.util.concurrent.RejectedExecutionException busy){
            progress.dispose();JOptionPane.showMessageDialog(owner,"Background tasks are busy. Try again shortly.");
        }
    }

    /** File work that returns a value for the EDT. */
    @FunctionalInterface
    public interface IoTask<T> { T run() throws IOException; }

    /** Like {@link #run}, handing the result or the I/O failure to the caller so it keeps its own messages. */
    public static <T> void compute(Runner runner, Component owner, String title, IoTask<T> work,
                                   Consumer<T> success, Consumer<IOException> failure) {
        var value=new AtomicReference<T>();
        var error=new AtomicReference<IOException>();
        runner.run(owner,title,()->{
            try{value.set(work.run());}
            catch(IOException e){error.set(e);}
        },()->{
            if(error.get()!=null) failure.accept(error.get());
            else success.accept(value.get());
        });
    }

    /**
     * Runs quick work off the EDT without a progress window; the caller prevents repeat submissions.
     * Returns false, after telling the user, when it could not be started.
     */
    public static <T> boolean start(Component owner, IoTask<T> work, Consumer<T> success, Consumer<Throwable> failure) {
        SwingWorker<T,Void> worker=new SwingWorker<>() {
            protected T doInBackground() throws IOException {return work.run();}
            protected void done(){
                T value;
                try{value=get();}
                catch(Exception error){failure.accept(error.getCause()==null ? error : error.getCause());return;}
                success.accept(value);
            }
        };
        try {TaskCoordinator.execute(worker);return true;}
        catch(java.util.concurrent.RejectedExecutionException busy){
            JOptionPane.showMessageDialog(owner,"Background tasks are busy. Try again shortly.");return false;
        }
    }
}
