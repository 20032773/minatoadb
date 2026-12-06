package org.adaway.ui.log;

import static android.graphics.PorterDuff.Mode.MULTIPLY;
import static org.adaway.db.entity.ListType.ALLOWED;
import static org.adaway.db.entity.ListType.BLOCKED;
import static org.adaway.db.entity.ListType.REDIRECTED;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import org.adaway.R;
import org.adaway.databinding.LogEntryBinding;
import org.adaway.db.entity.ListType;

/**
 * This class is a the {@link RecyclerView.Adapter} for the DNS request log view.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class LogAdapter extends ListAdapter<LogEntry, LogAdapter.ViewHolder> {
    /**
     * This callback is use to compare hosts sources.
     */
    private static final DiffUtil.ItemCallback<LogEntry> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<LogEntry>() {
                @Override
                public boolean areItemsTheSame(@NonNull LogEntry oldEntry, @NonNull LogEntry newEntry) {
                    return oldEntry.getHost().equals(newEntry.getHost());
                }

                @Override
                public boolean areContentsTheSame(@NonNull LogEntry oldEntry, @NonNull LogEntry newEntry) {
                    return oldEntry.equals(newEntry);
                }
            };

    /**
     * The activity view callback.
     */
    private final LogViewCallback callback;

    LogAdapter(LogViewCallback callback) {
        super(DIFF_CALLBACK);
        this.callback = callback;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater layoutInflater = LayoutInflater.from(parent.getContext());
        LogEntryBinding binding = LogEntryBinding.inflate(layoutInflater, parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        // Get log entry
        LogEntry entry = getItem(position);
        // Set host name
        holder.binding.hostnameTextView.setText(entry.getHost());
        holder.binding.hostnameTextView.setOnClickListener(v -> this.callback.openHostInBrowser(entry.getHost()));
        holder.binding.hostnameTextView.setOnLongClickListener(v -> {
            this.callback.copyHostToClipboard(entry.getHost());
            return true;
        });
        // Set the applications which requested the host
        bindApps(holder, entry);
        // Set type status
        bindImageView(holder.binding.blockImageView, BLOCKED, entry);
        bindImageView(holder.binding.allowImageView, ALLOWED, entry);
        bindImageView(holder.binding.redirectionImageView, REDIRECTED, entry);
    }

    private void bindApps(ViewHolder holder, LogEntry entry) {
        android.widget.TextView appsTextView = holder.binding.appsTextView;
        java.util.List<String> apps = entry.getApps();
        if (apps.isEmpty()) {
            appsTextView.setVisibility(android.view.View.GONE);
            return;
        }
        android.content.Context context = appsTextView.getContext();
        StringBuilder labels = new StringBuilder();
        for (String app : apps) {
            if (labels.length() > 0) {
                labels.append(", ");
            }
            labels.append(org.adaway.model.vpn.AppKeys.getLabel(context, app));
        }
        appsTextView.setText(labels);
        android.graphics.drawable.Drawable icon = org.adaway.model.vpn.AppKeys.getIcon(context, apps.get(0));
        if (icon != null) {
            int size = (int) (16 * context.getResources().getDisplayMetrics().density);
            icon = icon.mutate();
            icon.setBounds(0, 0, size, size);
        }
        appsTextView.setCompoundDrawablesRelative(icon, null, null, null);
        appsTextView.setVisibility(android.view.View.VISIBLE);
    }

    private void bindImageView(ImageView imageView, ListType type, LogEntry entry) {
        if (type == entry.getType()) {
            int primaryColor = this.callback.getColor(R.color.primary);
            imageView.setColorFilter(primaryColor, MULTIPLY);
            imageView.setOnClickListener(v -> this.callback.removeListItem(entry.getHost()));
        } else {
            imageView.clearColorFilter();
            imageView.setOnClickListener(v -> this.callback.addListItem(entry.getHost(), type));
        }
    }

    /**
     * This class is a the {@link RecyclerView.ViewHolder} for the log entry view.
     *
     * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
     */
    static class ViewHolder extends RecyclerView.ViewHolder {
        final org.adaway.databinding.LogEntryBinding binding;

        /**
         * Constructor.
         *
         * @param binding The log entry view binding.
         */
        ViewHolder(LogEntryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
