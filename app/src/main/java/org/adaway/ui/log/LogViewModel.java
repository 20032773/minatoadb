package org.adaway.ui.log;

import android.app.Application;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.adaway.AdAwayApplication;
import org.adaway.db.AppDatabase;
import org.adaway.db.dao.HostEntryDao;
import org.adaway.db.dao.HostListItemDao;
import org.adaway.db.entity.HostListItem;
import org.adaway.db.entity.ListType;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.model.adblocking.AdBlockModel;
import org.adaway.util.AppExecutors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.adaway.db.entity.HostsSource.USER_SOURCE_ID;

/**
 * This class is an {@link AndroidViewModel} for the {@link LogActivity}.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class LogViewModel extends AndroidViewModel {
    private final AdBlockModel adBlockModel;
    private final HostListItemDao hostListItemDao;
    private final HostEntryDao hostEntryDao;
    private final MutableLiveData<List<LogEntry>> logEntries;
    /**
     * All the log entries, before applying the search query.
     */
    private volatile List<LogEntry> allEntries;
    private volatile String query;
    private final MutableLiveData<Boolean> recording;
    private LogEntrySort sort;

    public LogViewModel(@NonNull Application application) {
        super(application);
        this.adBlockModel = ((AdAwayApplication) application).getAdBlockModel();
        this.hostListItemDao = AppDatabase.getInstance(application).hostsListItemDao();
        this.hostEntryDao = AppDatabase.getInstance(application).hostEntryDao();
        this.logEntries = new MutableLiveData<>();
        this.allEntries = Collections.emptyList();
        this.query = "";
        this.recording = new MutableLiveData<>(this.adBlockModel.isRecordingLogs());
        this.sort = LogEntrySort.TOP_LEVEL_DOMAIN;
    }

    public boolean areBlockedRequestsIgnored() {
        return this.adBlockModel.getMethod() == AdBlockMethod.ROOT;
    }

    public LiveData<List<LogEntry>> getLogs() {
        return this.logEntries;
    }

    public void clearLogs() {
        this.adBlockModel.clearLogs();
        publish(Collections.emptyList());
    }

    /**
     * Filter the log entries by hostname.
     *
     * @param query The text the hostnames must contain, an empty string to show all entries.
     */
    public void setQuery(@NonNull String query) {
        this.query = query.trim().toLowerCase(java.util.Locale.ROOT);
        publish(this.allEntries);
    }

    /**
     * Get the log entries matching the search query, as shareable text.
     *
     * @return One "hostname&lt;tab&gt;state" line per entry.
     */
    public String exportLogs() {
        List<LogEntry> entries = this.logEntries.getValue();
        if (entries == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (LogEntry entry : entries) {
            builder.append(entry.getHost());
            builder.append('\t');
            if (entry.getType() != null) {
                builder.append(entry.getType().name().toLowerCase(java.util.Locale.ROOT));
            }
            if (!entry.getApps().isEmpty()) {
                builder.append('\t').append(String.join(",", entry.getApps()));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private void publish(List<LogEntry> entries) {
        this.allEntries = entries;
        String currentQuery = this.query;
        if (currentQuery.isEmpty()) {
            this.logEntries.postValue(entries);
        } else {
            this.logEntries.postValue(entries.stream()
                    .filter(entry -> entry.getHost().contains(currentQuery)
                            || entry.getAppLabels().contains(currentQuery))
                    .collect(Collectors.toList()));
        }
    }

    public void updateLogs() {
        AppExecutors.getInstance().diskIO().execute(
                () -> {
                    // Get tcpdump logs
                    List<LogEntry> logItems = this.adBlockModel.getLogs()
                            .parallelStream()
                            .map(log -> {
                                ListType type = this.hostEntryDao.getTypeOfHost(log);
                                List<String> apps = this.adBlockModel.getLogApps(log);
                                String labels = apps.stream()
                                        .map(app -> org.adaway.model.vpn.AppKeys.getLabel(getApplication(), app))
                                        .collect(Collectors.joining(", "))
                                        .toLowerCase(java.util.Locale.ROOT);
                                return new LogEntry(log, type, apps, labels);
                            })
                            .sorted(this.sort.comparator())
                            .collect(Collectors.toList());
                    // Post result
                    publish(logItems);
                }
        );
    }

    public void toggleSort() {
        this.sortDnsRequests(this.sort == LogEntrySort.ALPHABETICAL ?
                LogEntrySort.TOP_LEVEL_DOMAIN :
                LogEntrySort.ALPHABETICAL
        );
    }

    public LiveData<Boolean> isRecording() {
        return this.recording;
    }

    public void toggleRecording() {
        boolean recording = !this.adBlockModel.isRecordingLogs();
        this.adBlockModel.setRecordingLogs(recording);
        this.recording.postValue(recording);
    }

    public void addListItem(@NonNull String host, @NonNull ListType type, String redirection) {
        // Create new host list item
        HostListItem item = new HostListItem();
        item.setType(type);
        item.setHost(host);
        item.setRedirection(redirection);
        item.setEnabled(true);
        item.setSourceId(USER_SOURCE_ID);
        // Insert host list item
        AppExecutors.getInstance().diskIO().execute(() -> this.hostListItemDao.insert(item));
        // Update log entries
        updateLogEntryType(host, type);
    }

    public void removeListItem(@NonNull String host) {
        // Delete host list item
        AppExecutors.getInstance().diskIO().execute(() -> this.hostListItemDao.deleteUserFromHost(host));
        // Update log entries
        updateLogEntryType(host, null);
    }

    private void updateLogEntryType(@NonNull String host, ListType type) {
        // Update entry type
        List<LogEntry> updatedEntries = this.allEntries.stream()
                .map(entry -> entry.getHost().equals(host) ? entry.withType(type) : entry)
                .collect(Collectors.toList());
        // Post new values
        publish(updatedEntries);
    }

    private void sortDnsRequests(LogEntrySort sort) {
        // Save current sort
        this.sort = sort;
        // Apply sort to values
        List<LogEntry> sortedEntries = new ArrayList<>(this.allEntries);
        sortedEntries.sort(this.sort.comparator());
        publish(sortedEntries);
        // Notify user
        Toast.makeText(
                getApplication(),
                this.sort.getName(),
                Toast.LENGTH_SHORT
        ).show();
    }
}
