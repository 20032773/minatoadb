package org.adaway.util.log;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import timber.log.Timber;

/**
 * This class records an opt-in diagnostic log in the application files, to share it when
 * reporting an issue. Only the informative, warning and error messages are kept, in two files of
 * at most {@link #MAX_FILE_SIZE} bytes. They may contain the requested domain names.
 */
public final class DiagnosticLog {
    private static final String DIRECTORY = "diagnostic";
    private static final String FILE_NAME = "diagnostic.log";
    private static final String OLD_FILE_NAME = "diagnostic.log.1";
    private static final String EXPORT_FILE_NAME = "MinatoADB-diagnostic.txt";
    private static final long MAX_FILE_SIZE = 512 * 1024;
    private static Tree tree;

    private DiagnosticLog() {
    }

    /**
     * Start or stop recording the diagnostic log.
     *
     * @param context The application context.
     * @param enabled {@code true} to record the diagnostic log, {@code false} to stop.
     */
    public static synchronized void setEnabled(Context context, boolean enabled) {
        if (enabled && tree == null) {
            tree = new Tree(getDirectory(context));
            Timber.plant(tree);
            Timber.i("Diagnostic log started: %s %s, Android %s (SDK %d), %s %s.",
                    context.getPackageName(), getVersionName(context), Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
                    Build.MANUFACTURER, Build.MODEL);
        } else if (!enabled && tree != null) {
            Timber.uproot(tree);
            tree = null;
        }
    }

    /**
     * Delete the recorded diagnostic log.
     *
     * @param context The application context.
     */
    public static void clear(Context context) {
        Tree current = tree;
        Runnable delete = () -> {
            File directory = getDirectory(context);
            //noinspection ResultOfMethodCallIgnored
            new File(directory, FILE_NAME).delete();
            //noinspection ResultOfMethodCallIgnored
            new File(directory, OLD_FILE_NAME).delete();
        };
        if (current != null) {
            current.executor.execute(delete);
        } else {
            delete.run();
        }
    }

    /**
     * Get the recorded diagnostic log size.
     *
     * @param context The application context.
     * @return The size in bytes.
     */
    public static long getSize(Context context) {
        File directory = getDirectory(context);
        return new File(directory, FILE_NAME).length() + new File(directory, OLD_FILE_NAME).length();
    }

    /**
     * Create the intent to share the diagnostic log (call it from a background thread).
     *
     * @param context The application context.
     * @return The intent to share the log, {@code null} if there is nothing to share.
     */
    @Nullable
    public static Intent createShareIntent(Context context) throws IOException {
        File directory = getDirectory(context);
        File export = new File(directory, EXPORT_FILE_NAME);
        boolean empty = true;
        try (OutputStream output = new FileOutputStream(export)) {
            output.write(("MinatoADB " + getVersionName(context) + " - Android " + Build.VERSION.RELEASE
                    + " (SDK " + Build.VERSION.SDK_INT + ") - " + Build.MANUFACTURER + " " + Build.MODEL + "\n\n")
                    .getBytes(StandardCharsets.UTF_8));
            for (String name : new String[]{OLD_FILE_NAME, FILE_NAME}) {
                File file = new File(directory, name);
                if (file.isFile() && file.length() > 0) {
                    Files.copy(file.toPath(), output);
                    empty = false;
                }
            }
        }
        if (empty) {
            return null;
        }
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".updates", export);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, EXPORT_FILE_NAME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return Intent.createChooser(send, null);
    }

    private static File getDirectory(Context context) {
        File directory = new File(context.getFilesDir(), DIRECTORY);
        //noinspection ResultOfMethodCallIgnored
        directory.mkdirs();
        return directory;
    }

    private static String getVersionName(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /**
     * The tree writing the log messages to the diagnostic log file, from a background thread.
     */
    private static class Tree extends Timber.DebugTree {
        private final File file;
        private final File oldFile;
        private final ExecutorService executor;
        private final SimpleDateFormat dateFormat;

        Tree(File directory) {
            this.file = new File(directory, FILE_NAME);
            this.oldFile = new File(directory, OLD_FILE_NAME);
            this.executor = Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "DiagnosticLog"));
            this.dateFormat = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT);
        }

        @Override
        protected boolean isLoggable(@Nullable String tag, int priority) {
            return priority >= Log.INFO;
        }

        @Override
        protected void log(int priority, @Nullable String tag, @NonNull String message, @Nullable Throwable t) {
            long time = System.currentTimeMillis();
            String thread = Thread.currentThread().getName();
            this.executor.execute(() -> write(time, priority, tag, thread, message, t));
        }

        private void write(long time, int priority, @Nullable String tag, String thread, String message, @Nullable Throwable t) {
            StringBuilder line = new StringBuilder()
                    .append(this.dateFormat.format(new Date(time)))
                    .append(' ').append(level(priority))
                    .append('/').append(tag == null ? "MinatoADB" : tag)
                    .append(" [").append(thread).append("]: ")
                    .append(message);
            if (t != null && !message.contains(t.getClass().getName())) {
                StringWriter trace = new StringWriter();
                t.printStackTrace(new PrintWriter(trace));
                line.append('\n').append(trace);
            }
            line.append('\n');
            if (this.file.length() > MAX_FILE_SIZE) {
                //noinspection ResultOfMethodCallIgnored
                this.oldFile.delete();
                //noinspection ResultOfMethodCallIgnored
                this.file.renameTo(this.oldFile);
            }
            try (OutputStream output = new FileOutputStream(this.file, true)) {
                output.write(line.toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // Do not log: it would loop
            }
        }

        private static char level(int priority) {
            switch (priority) {
                case Log.INFO:
                    return 'I';
                case Log.WARN:
                    return 'W';
                case Log.ERROR:
                    return 'E';
                case Log.ASSERT:
                    return 'A';
                default:
                    return 'D';
            }
        }
    }
}
